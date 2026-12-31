package com.scarletia.folio.download

import com.scarletia.folio.data.download.DownloadEngine
import com.scarletia.folio.data.download.DownloadTaskRecord
import com.scarletia.folio.data.download.FileMagic
import com.scarletia.folio.data.download.MemoryDownloadStore
import com.scarletia.folio.data.download.PathSanitizer
import com.scarletia.folio.data.security.HostPolicy
import com.scarletia.folio.data.security.SafeHttp
import com.scarletia.folio.domain.model.BookFormat
import com.scarletia.folio.domain.model.DownloadStatus
import com.scarletia.folio.domain.model.WorkType
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DownloadEngineTest {
    private lateinit var server: MockWebServer
    private lateinit var dir: File

    @Before
    fun setup() {
        server = MockWebServer()
        server.start()
        dir = createTempDir(prefix = "folio-dl")
    }

    @After
    fun tearDown() {
        server.shutdown()
        dir.deleteRecursively()
    }

    @Test
    fun range206AppendsAndMatchesOriginal() = runBlocking {
        val payload = epubBytes("hello-range")
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val range = request.getHeader("Range")
                return if (range != null) {
                    val start = range.removePrefix("bytes=").removeSuffix("-").toInt()
                    val slice = payload.copyOfRange(start, payload.size)
                    MockResponse().setResponseCode(206)
                        .setHeader("Content-Range", "bytes $start-${payload.size - 1}/${payload.size}")
                        .setHeader("ETag", "\"v1\"")
                        .setBody(Buffer().write(slice))
                } else {
                    MockResponse().setBody(Buffer().write(payload)).setHeader("ETag", "\"v1\"")
                }
            }
        }
        val part = File(dir, "book.epub.part")
        part.writeBytes(payload.copyOfRange(0, 20))
        val engine = engine()
        val task = task(url("/book.epub"), File(dir, "book.epub"), part, BookFormat.EPUB, payload.size.toLong())
        engine.enqueue(task)
        waitUntil(engine, task.id, DownloadStatus.COMPLETED)
        val out = File(dir, "book.epub").readBytes()
        assertArrayEquals(payload, out)
        assertFalse(part.exists())
    }

    @Test
    fun http200RestartsFromZero() = runBlocking {
        val payload = epubBytes("full-body")
        server.enqueue(MockResponse().setBody(Buffer().write(payload)))
        val part = File(dir, "restart.epub.part")
        part.writeBytes(byteArrayOf(1, 2, 3, 4, 5))
        val engine = engine()
        val dest = File(dir, "restart.epub")
        val task = task(url("/restart.epub"), dest, part, BookFormat.EPUB, payload.size.toLong())
        engine.enqueue(task)
        waitUntil(engine, task.id, DownloadStatus.COMPLETED)
        assertArrayEquals(payload, dest.readBytes())
    }

    @Test
    fun http416DeletesPartAndRetries() = runBlocking {
        val payload = epubBytes("after-416")
        val hits = AtomicInteger()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val n = hits.incrementAndGet()
                return if (n == 1) MockResponse().setResponseCode(416)
                else MockResponse().setBody(Buffer().write(payload))
            }
        }
        val part = File(dir, "r416.epub.part")
        part.writeBytes(ByteArray(50) { 7 })
        val engine = engine()
        val dest = File(dir, "r416.epub")
        engine.enqueue(task(url("/r416.epub"), dest, part, BookFormat.EPUB, payload.size.toLong()))
        waitUntil(engine, engine.tasks.value.first().id, DownloadStatus.COMPLETED, 8000)
        assertArrayEquals(payload, dest.readBytes())
    }

    @Test
    fun htmlDisguisedAsEpubFailsMagicCheck() = runBlocking {
        server.enqueue(MockResponse().setBody("<html>nope</html>"))
        val engine = engine()
        val dest = File(dir, "fake.epub")
        val t = task(url("/fake.epub"), dest, File(dir, "fake.epub.part"), BookFormat.EPUB, -1)
        engine.enqueue(t)
        waitUntil(engine, t.id, DownloadStatus.FAILED)
        assertEquals("ERR_MAGIC", engine.tasks.value.first { it.id == t.id }.errorCode)
        assertFalse(dest.exists())
    }

    @Test
    fun concurrencyNeverExceedsThree() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                Thread.sleep(250)
                return MockResponse().setBody(Buffer().write(epubBytes(request.path ?: "x")))
            }
        }
        val engine = engine()
        repeat(10) { i ->
            val dest = File(dir, "c$i.epub")
            engine.enqueue(task(url("/c$i.epub"), dest, File(dir, "c$i.epub.part"), BookFormat.EPUB, -1, name = "c$i"))
        }
        val deadline = System.currentTimeMillis() + 15000
        while (System.currentTimeMillis() < deadline) {
            if (engine.tasks.value.count { it.status == DownloadStatus.COMPLETED } == 10) break
            delay(50)
        }
        assertTrue(engine.peakConcurrency() <= 3)
        assertEquals(10, engine.tasks.value.count { it.status == DownloadStatus.COMPLETED })
    }

    @Test
    fun duplicateTaskKeyReusesExisting() = runBlocking {
        server.enqueue(MockResponse().setBody(Buffer().write(epubBytes("dup"))).setBodyDelay(400, java.util.concurrent.TimeUnit.MILLISECONDS))
        val engine = engine()
        val dest = File(dir, "dup.epub")
        val a = task(url("/dup.epub"), dest, File(dir, "dup.epub.part"), BookFormat.EPUB, -1)
        val first = engine.enqueue(a)
        val second = engine.enqueue(a.copy(id = UUID.randomUUID().toString()))
        assertEquals(first.taskKey, second.taskKey)
        assertEquals(1, engine.tasks.value.size)
    }

    @Test
    fun pathSanitizerAndMime() {
        assertEquals("light_novel/volumes", PathSanitizer.categoryDir(WorkType.LIGHT_NOVEL, false))
        assertEquals("manga/volumes", PathSanitizer.categoryDir(WorkType.MANGA, false))
        assertEquals("manga/serial", PathSanitizer.categoryDir(WorkType.MANGA, true))
        val cleaned = PathSanitizer.sanitizeSegment("a/b:c*?\"<>|")
        assertFalse(cleaned.contains("/"))
        val dir2 = File(dir, "names").apply { mkdirs() }
        val f1 = PathSanitizer.uniqueFile(dir2, "vol", "epub")
        f1.writeText("x")
        val f2 = PathSanitizer.uniqueFile(dir2, "vol", "epub")
        assertTrue(f2.name.contains("(2)"))
        assertEquals("application/epub+zip", PathSanitizer.mimeFor(BookFormat.EPUB))
        assertEquals("application/pdf", PathSanitizer.mimeFor(BookFormat.PDF))
        assertEquals("application/vnd.comicbook+zip", PathSanitizer.mimeFor(BookFormat.CBZ))
        assertEquals("text/plain", PathSanitizer.mimeFor(BookFormat.TXT))
    }

    @Test
    fun magicDetectsPdfAndZip() {
        assertEquals(BookFormat.PDF, FileMagic.detect("%PDF-1.4xxxx".toByteArray()))
        assertEquals(BookFormat.EPUB, FileMagic.detect(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0, 0)))
        assertTrue(FileMagic.looksLikeHtml("<html>".toByteArray()))
    }

    private fun engine(): DownloadEngine {
        val http = SafeHttp(HostPolicy(allowLoopback = true, allowHttpPublic = true))
        return DownloadEngine(
            http = http,
            store = MemoryDownloadStore(),
            policy = HostPolicy(allowLoopback = true, allowHttpPublic = true),
            maxConcurrent = { 3 },
            retryDelaysMs = longArrayOf(20, 20, 20),
        )
    }

    private fun url(path: String) = server.url(path).toString()

    private fun task(
        url: String,
        dest: File,
        part: File,
        format: BookFormat,
        total: Long,
        name: String = dest.name,
    ) = DownloadTaskRecord(
        id = UUID.randomUUID().toString(),
        taskKey = DownloadEngine.taskKey(url, dest.absolutePath),
        workId = "w",
        targetType = "VOLUME",
        targetId = name,
        displayName = name,
        url = url,
        sourceId = null,
        format = format,
        category = "light_novel/volumes",
        status = DownloadStatus.QUEUED,
        downloadedBytes = if (part.exists()) part.length() else 0,
        totalBytes = total,
        tempPath = part.absolutePath,
        finalPath = dest.absolutePath,
        etag = "\"v1\"",
        lastModified = null,
        expectedSha256 = null,
        retryCount = 0,
        errorCode = null,
        errorMessage = null,
        createdAt = System.currentTimeMillis(),
        updatedAt = System.currentTimeMillis(),
    )

    private suspend fun waitUntil(engine: DownloadEngine, id: String, status: DownloadStatus, timeout: Long = 8000) {
        val deadline = System.currentTimeMillis() + timeout
        while (System.currentTimeMillis() < deadline) {
            val t = engine.tasks.value.firstOrNull { it.id == id }
            if (t?.status == status) return
            delay(40)
        }
        val t = engine.tasks.value.firstOrNull { it.id == id }
        throw AssertionError("timeout waiting $status, actual=${t?.status} err=${t?.errorCode} ${t?.errorMessage}")
    }

    private fun epubBytes(marker: String): ByteArray {
        val bos = java.io.ByteArrayOutputStream()
        ZipOutputStream(bos).use { zip ->
            zip.putNextEntry(ZipEntry("mimetype"))
            zip.write("application/epub+zip".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("META-INF/container.xml"))
            zip.write("""<container><rootfiles><rootfile full-path="content.opf"/></rootfiles></container>""".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("content.opf"))
            zip.write("<package>$marker</package>".toByteArray())
            zip.closeEntry()
        }
        return bos.toByteArray()
    }
}
