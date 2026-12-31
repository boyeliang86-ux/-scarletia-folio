package com.scarletia.folio.data.download

import com.scarletia.folio.data.security.HostPolicy
import com.scarletia.folio.data.security.SafeHttp
import com.scarletia.folio.domain.model.BookFormat
import com.scarletia.folio.domain.model.DownloadStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class DownloadTaskRecord(
    val id: String,
    val taskKey: String,
    val workId: String,
    val targetType: String,
    val targetId: String,
    val displayName: String,
    val url: String,
    val sourceId: String?,
    val format: BookFormat,
    val category: String,
    val status: DownloadStatus,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val tempPath: String?,
    val finalPath: String?,
    val etag: String?,
    val lastModified: String?,
    val expectedSha256: String?,
    val retryCount: Int,
    val errorCode: String?,
    val errorMessage: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val speedBytesPerSec: Long = 0,
    val etaSec: Long = -1,
)

interface DownloadTaskStore {
    fun upsert(task: DownloadTaskRecord)
    fun get(id: String): DownloadTaskRecord?
    fun getByKey(taskKey: String): DownloadTaskRecord?
    fun all(): List<DownloadTaskRecord>
    fun delete(id: String)
}

class MemoryDownloadStore : DownloadTaskStore {
    private val map = ConcurrentHashMap<String, DownloadTaskRecord>()
    override fun upsert(task: DownloadTaskRecord) { map[task.id] = task }
    override fun get(id: String) = map[id]
    override fun getByKey(taskKey: String) = map.values.firstOrNull { it.taskKey == taskKey }
    override fun all() = map.values.sortedBy { it.createdAt }
    override fun delete(id: String) { map.remove(id) }
}

class DownloadEngine(
    private val http: SafeHttp,
    private val store: DownloadTaskStore,
    private val policy: HostPolicy = HostPolicy(),
    private val maxConcurrent: () -> Int = { 3 },
    private val retryDelaysMs: LongArray = longArrayOf(1000, 3000, 8000),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val diskFree: (File) -> Long = { it.usableSpace },
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val jobs = ConcurrentHashMap<String, Job>()
    private val active = AtomicInteger(0)
    private val peakActive = AtomicInteger(0)
    private val _tasks = MutableStateFlow<List<DownloadTaskRecord>>(emptyList())
    val tasks: StateFlow<List<DownloadTaskRecord>> = _tasks

    fun peakConcurrency() = peakActive.get()
    fun activeCount() = active.get()

    fun restoreAfterColdStart() {
        store.all().forEach { task ->
            if (task.status == DownloadStatus.RUNNING) {
                store.upsert(task.copy(status = DownloadStatus.PAUSED, updatedAt = clock()))
            }
        }
        publish()
    }

    suspend fun enqueue(task: DownloadTaskRecord): DownloadTaskRecord {
        mutex.withLock {
            val existing = store.getByKey(task.taskKey)
            if (existing != null) {
                when (existing.status) {
                    DownloadStatus.QUEUED, DownloadStatus.RUNNING -> return existing
                    DownloadStatus.PAUSED, DownloadStatus.FAILED -> {
                        val resumed = existing.copy(status = DownloadStatus.QUEUED, errorCode = null, errorMessage = null, updatedAt = clock())
                        store.upsert(resumed)
                        publish()
                        pump()
                        return resumed
                    }
                    else -> {}
                }
            }
            store.upsert(task.copy(status = DownloadStatus.QUEUED))
            publish()
            pump()
            return task
        }
    }

    fun pause(id: String) {
        jobs[id]?.cancel()
        store.get(id)?.let {
            store.upsert(it.copy(status = DownloadStatus.PAUSED, updatedAt = clock()))
        }
        publish()
    }

    fun pauseAll() {
        store.all().filter { it.status == DownloadStatus.RUNNING || it.status == DownloadStatus.QUEUED }
            .forEach { pause(it.id) }
    }

    fun resume(id: String) {
        store.get(id)?.let {
            store.upsert(it.copy(status = DownloadStatus.QUEUED, updatedAt = clock()))
        }
        publish()
        pump()
    }

    fun resumeAll() {
        store.all().filter { it.status == DownloadStatus.PAUSED || it.status == DownloadStatus.FAILED }
            .forEach { resume(it.id) }
    }

    fun cancel(id: String) {
        jobs[id]?.cancel()
        store.get(id)?.let { task ->
            task.tempPath?.let { File(it).delete() }
            store.upsert(task.copy(status = DownloadStatus.CANCELED, updatedAt = clock()))
        }
        publish()
    }

    fun retryFailed() {
        store.all().filter { it.status == DownloadStatus.FAILED }.forEach { resume(it.id) }
    }

    fun clearCompleted() {
        store.all().filter { it.status == DownloadStatus.COMPLETED }.forEach { store.delete(it.id) }
        publish()
    }

    private fun pump() {
        scope.launch {
            mutex.withLock {
                store.all().filter { it.status == DownloadStatus.QUEUED }.forEach { start(it) }
            }
        }
    }

    private fun start(task: DownloadTaskRecord) {
        if (jobs.containsKey(task.id)) return
        val job = scope.launch {
            var acquired = false
            try {
                acquireSlot()
                acquired = true
                val current = store.get(task.id) ?: return@launch
                if (current.status != DownloadStatus.QUEUED) return@launch
                store.upsert(current.copy(status = DownloadStatus.RUNNING, updatedAt = clock()))
                publish()
                runTask(task.id)
            } finally {
                if (acquired) active.decrementAndGet()
                jobs.remove(task.id)
                pump()
            }
        }
        jobs[task.id] = job
    }

    private suspend fun acquireSlot() {
        while (true) {
            val limit = maxConcurrent().coerceIn(1, 5)
            val now = active.get()
            if (now < limit && active.compareAndSet(now, now + 1)) {
                peakActive.updateAndGet { maxOf(it, now + 1) }
                return
            }
            delay(15)
        }
    }

    private suspend fun runTask(id: String) {
        var task = store.get(id) ?: return
        var attempt = 0
        while (true) {
            try {
                downloadOnce(task)
                return
            } catch (e: kotlinx.coroutines.CancellationException) {
                val current = store.get(id) ?: return
                if (current.status != DownloadStatus.CANCELED) {
                    store.upsert(current.copy(status = DownloadStatus.PAUSED, updatedAt = clock()))
                    publish()
                }
                throw e
            } catch (e: FatalDownloadException) {
                fail(id, e.code, e.message ?: e.code)
                return
            } catch (e: Exception) {
                val retryable = e is SocketTimeoutException || e is IOException ||
                    (e is HttpStatusException && (e.code == 429 || e.code in 500..599))
                if (!retryable || attempt >= retryDelaysMs.size) {
                    val code = if (e is HttpStatusException) "HTTP_${e.code}" else "IO_ERROR"
                    fail(id, code, e.message ?: code)
                    return
                }
                delay(retryDelaysMs[attempt])
                attempt++
                task = store.get(id) ?: return
                store.upsert(task.copy(retryCount = attempt, updatedAt = clock()))
            }
        }
    }

    private fun downloadOnce(initial: DownloadTaskRecord) {
        var task = store.get(initial.id) ?: return
        val finalFile = File(task.finalPath ?: error("missing final path"))
        finalFile.parentFile?.mkdirs()
        val part = File(task.tempPath ?: (finalFile.absolutePath + ".part"))
        var offset = if (part.exists()) part.length() else 0L
        if (task.totalBytes > 0) {
            val need = (task.totalBytes - offset).coerceAtLeast(0) + 50L * 1024 * 1024
            if (diskFree(finalFile.parentFile ?: finalFile) < need) {
                throw FatalDownloadException("ERR_DISK_FULL", "存储空间不足")
            }
        }
        var reset = false
        val started = clock()
        var lastUi = 0L
        var lastDb = offset
        var downloaded = offset
        var total = task.totalBytes
        var etag = task.etag
        var lastModified = task.lastModified
        val code = http.downloadTo(
            url = task.url,
            headers = mapOf("User-Agent" to USER_AGENT, "Accept" to "*/*"),
            policy = policy,
            rangeStart = offset,
            ifRange = etag ?: lastModified,
            sink = { buf, n ->
                FileOutputStream(part, true).use { it.write(buf, 0, n) }
                downloaded += n
                val now = clock()
                if (now - lastUi >= 200 || downloaded - lastDb >= 64 * 1024) {
                    lastUi = now
                    val elapsed = (now - started).coerceAtLeast(1)
                    val speed = ((downloaded - offset) * 1000 / elapsed)
                    val eta = if (total > 0 && speed > 0) (total - downloaded) / speed else -1
                    val snapshot = store.get(task.id) ?: return@downloadTo
                    store.upsert(
                        snapshot.copy(
                            downloadedBytes = downloaded,
                            totalBytes = total,
                            tempPath = part.absolutePath,
                            etag = etag,
                            lastModified = lastModified,
                            updatedAt = now,
                            speedBytesPerSec = speed,
                            etaSec = eta,
                        ),
                    )
                    if (downloaded - lastDb >= 512 * 1024) lastDb = downloaded
                    publish()
                }
            },
            onMeta = { status, contentRange, contentLength, newEtag, newLm ->
                when (status) {
                    206 -> {
                        val start = parseRangeStart(contentRange)
                        if (start != null && start != offset) {
                            throw FatalDownloadException("ERR_RANGE", "Content-Range 起始不匹配")
                        }
                        total = parseRangeTotal(contentRange) ?: if (contentLength > 0) offset + contentLength else total
                        etag = newEtag ?: etag
                        lastModified = newLm ?: lastModified
                        true
                    }
                    200 -> {
                        if (offset > 0) {
                            part.delete()
                            FileOutputStream(part, false).use { }
                            downloaded = 0
                            offset = 0
                            reset = true
                        }
                        total = if (contentLength > 0) contentLength else total
                        etag = newEtag
                        lastModified = newLm
                        true
                    }
                    416 -> {
                        part.delete()
                        throw RetryFromZero()
                    }
                    401, 403, 404, 410 -> throw FatalDownloadException("HTTP_$status", "HTTP $status")
                    429 -> throw HttpStatusException(429)
                    in 500..599 -> throw HttpStatusException(status)
                    else -> throw FatalDownloadException("HTTP_$status", "HTTP $status")
                }
            },
        )
        if (code == 416) {
            downloadOnce(task.copy(downloadedBytes = 0, tempPath = part.absolutePath))
            return
        }
        task = store.get(task.id) ?: return
        if (total > 0 && part.length() != total) {
            part.delete()
            throw FatalDownloadException("ERR_SIZE", "文件大小不符")
        }
        if (!task.expectedSha256.isNullOrBlank()) {
            val actual = sha256(part)
            if (!actual.equals(task.expectedSha256, true)) {
                part.delete()
                throw FatalDownloadException("ERR_CHECKSUM_MISMATCH", "SHA-256 不匹配")
            }
        }
        if (!FileMagic.verify(part, task.format) && task.format != BookFormat.UNKNOWN) {
            // zip-based epub/cbz share magic; verify() already distinguishes
            if (!(task.format == BookFormat.EPUB && FileMagic.detect(part.inputStream().use { it.readNBytes(8) }) == BookFormat.EPUB && FileMagic.isEpub(part)) &&
                !(task.format == BookFormat.CBZ && FileMagic.isCbz(part))
            ) {
                part.delete()
                throw FatalDownloadException("ERR_MAGIC", "文件格式校验失败")
            }
        }
        atomicMove(part, finalFile)
        store.upsert(
            task.copy(
                status = DownloadStatus.COMPLETED,
                downloadedBytes = finalFile.length(),
                totalBytes = finalFile.length(),
                tempPath = part.absolutePath,
                finalPath = finalFile.absolutePath,
                etag = etag,
                lastModified = lastModified,
                errorCode = null,
                errorMessage = null,
                updatedAt = clock(),
            ),
        )
        publish()
        @Suppress("UNUSED_VARIABLE")
        val ignored = reset
    }

    private fun fail(id: String, code: String, message: String) {
        store.get(id)?.let {
            store.upsert(it.copy(status = DownloadStatus.FAILED, errorCode = code, errorMessage = message, updatedAt = clock()))
        }
        publish()
    }

    private fun publish() {
        _tasks.value = store.all()
    }

    companion object {
        const val USER_AGENT = "ScarletiaFolio/1.0 (Android; com.scarletia.folio)"

        fun taskKey(url: String, path: String): String = sha256("$url|$path".toByteArray())

        fun sha256(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }

        fun sha256(bytes: ByteArray): String {
            val md = MessageDigest.getInstance("SHA-256")
            return md.digest(bytes).joinToString("") { "%02x".format(it) }
        }

        fun sha256(text: String): String = sha256(text.toByteArray())

        fun parseRangeStart(header: String?): Long? {
            if (header.isNullOrBlank()) return null
            val m = Regex("""bytes\s+(\d+)-""").find(header) ?: return null
            return m.groupValues[1].toLongOrNull()
        }

        fun parseRangeTotal(header: String?): Long? {
            if (header.isNullOrBlank()) return null
            val m = Regex("""/(\d+)\s*$""").find(header) ?: return null
            return m.groupValues[1].toLongOrNull()
        }

        fun atomicMove(from: File, to: File) {
            to.parentFile?.mkdirs()
            try {
                java.nio.file.Files.move(
                    from.toPath(),
                    to.toPath(),
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: Exception) {
                if (!from.renameTo(to)) {
                    from.copyTo(to, overwrite = true)
                    from.delete()
                }
            }
        }
    }
}

class FatalDownloadException(val code: String, message: String) : RuntimeException(message)
class HttpStatusException(val code: Int) : IOException("HTTP $code")
class RetryFromZero : IOException("416")
