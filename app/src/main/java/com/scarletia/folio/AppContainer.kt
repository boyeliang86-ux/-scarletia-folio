package com.scarletia.folio

import android.app.Application
import android.os.Build
import com.scarletia.folio.data.download.DownloadEngine
import com.scarletia.folio.data.download.DownloadTaskRecord
import com.scarletia.folio.data.download.PathSanitizer
import com.scarletia.folio.data.download.RoomDownloadStore
import com.scarletia.folio.data.download.StorageManager
import com.scarletia.folio.data.local.AppDatabase
import com.scarletia.folio.data.log.UsageLogStore
import com.scarletia.folio.data.log.UsageLogger
import com.scarletia.folio.data.ocr.ComicOcr
import com.scarletia.folio.data.prefs.FolioPreferences
import com.scarletia.folio.data.prefs.FolioSettings
import com.scarletia.folio.data.remote.bangumi.BangumiClient
import com.scarletia.folio.data.remote.mangadex.ChapterUnavailableException
import com.scarletia.folio.data.remote.mangadex.MangaDexClient
import com.scarletia.folio.data.remote.opds.OpdsClient
import com.scarletia.folio.data.remote.source.CustomSourceEngine
import com.scarletia.folio.data.repository.LibraryRepository
import com.scarletia.folio.data.security.HostPolicy
import com.scarletia.folio.data.security.SafeHttp
import com.scarletia.folio.data.translate.LlmTranslator
import com.scarletia.folio.data.translate.MlKitTranslator
import com.scarletia.folio.data.translate.PublicTranslator
import com.scarletia.folio.data.translate.RoomTranslationCache
import com.scarletia.folio.data.translate.TranslationService
import com.scarletia.folio.domain.model.BookFormat
import com.scarletia.folio.domain.model.DownloadStatus
import com.scarletia.folio.domain.model.SourceType
import com.scarletia.folio.domain.model.WorkType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

class AppContainer(val app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val db = AppDatabase.create(app)
    val prefs = FolioPreferences(app)
    val settings = MutableStateFlow(FolioSettings())
    val http = SafeHttp()
    val storage = StorageManager(app)
    val library = LibraryRepository(db)
    val logStore = UsageLogStore(File(app.filesDir, "usage_logs"))
    val logger = UsageLogger(
        logStore,
        header = "Scarletia Folio 1.0.0 | ${Build.MANUFACTURER} ${Build.MODEL} | SDK ${Build.VERSION.SDK_INT}",
    )
    val bangumi = BangumiClient(http, logger)
    val mangadex = MangaDexClient(http, logger)
    val opds = OpdsClient(http, logger)
    val sources = CustomSourceEngine(http)
    val downloadStore = RoomDownloadStore(db.downloadDao())
    val downloads = DownloadEngine(
        http = http,
        store = downloadStore,
        policy = HostPolicy(restrictToAllowedHosts = false),
        maxConcurrent = { settings.value.concurrentDownloads },
    )
    private val mlkit = MlKitTranslator()
    private val publicTranslator = PublicTranslator(http)
    private val llm = LlmTranslator(
        http,
        baseUrl = { settings.value.llmBaseUrl },
        apiKey = { settings.value.llmApiKey },
        model = { settings.value.llmModel },
    )
    val translator = TranslationService(
        cache = RoomTranslationCache(db.translationDao()),
        mlkit = { text, src, dst -> mlkit.translate(text, src, dst) },
        publicApi = { text, src, dst -> publicTranslator.translate(text, src, dst) },
        llm = { text, src, dst -> llm.translate(text, src, dst) },
        engine = { settings.value.translationEngine },
    )
    val ocr = ComicOcr()

    init {
        scope.launch {
            prefs.settings.collect { settings.value = it }
        }
        downloads.restoreAfterColdStart()
        scope.launch {
            downloads.tasks.collect { list ->
                list.filter { it.status == DownloadStatus.COMPLETED && it.finalPath != null }.forEach { task ->
                    when (task.targetType) {
                        "VOLUME" -> library.markVolumeDownloaded(task.targetId, task.finalPath!!, task.format)
                        "CHAPTER" -> library.markChapterDownloaded(task.targetId, task.finalPath!!)
                    }
                }
            }
        }
    }

    suspend fun enqueueFileDownload(
        workId: String,
        workTitle: String,
        workType: WorkType,
        serial: Boolean,
        targetType: String,
        targetId: String,
        displayName: String,
        url: String,
        format: BookFormat,
        sourceId: String?,
    ): DownloadTaskRecord {
        val dest = storage.targetFile(workType, serial, workTitle, displayName, format)
        val now = System.currentTimeMillis()
        val record = DownloadTaskRecord(
            id = UUID.randomUUID().toString(),
            taskKey = DownloadEngine.taskKey(url, dest.absolutePath),
            workId = workId,
            targetType = targetType,
            targetId = targetId,
            displayName = displayName,
            url = url,
            sourceId = sourceId,
            format = format,
            category = PathSanitizer.categoryDir(workType, serial),
            status = DownloadStatus.QUEUED,
            downloadedBytes = 0,
            totalBytes = -1,
            tempPath = dest.absolutePath + ".part",
            finalPath = dest.absolutePath,
            etag = null,
            lastModified = null,
            expectedSha256 = null,
            retryCount = 0,
            errorCode = null,
            errorMessage = null,
            createdAt = now,
            updatedAt = now,
        )
        logger.logDownloadEvent(record.id, record.category, format.name, "START", 0, -1, false, 0, null, null)
        return downloads.enqueue(record)
    }

    suspend fun downloadMangaDexChapter(
        workId: String,
        workTitle: String,
        chapterId: String,
        chapterRemoteId: String,
        title: String,
        serial: Boolean,
    ) {
        val dest = storage.targetFile(WorkType.MANGA, serial, workTitle, title, BookFormat.CBZ)
        try {
            mangadex.downloadChapterCbz(chapterRemoteId, dest, settings.value.dataSaver)
            if (serial) library.markChapterDownloaded(chapterId, dest.absolutePath)
            else library.markVolumeDownloaded(chapterId, dest.absolutePath, BookFormat.CBZ)
            logger.logDownloadEvent(chapterId, if (serial) "manga/serial" else "manga/volumes", "CBZ", "COMPLETE", dest.length(), dest.length(), false, 0, null, null)
        } catch (e: ChapterUnavailableException) {
            logger.logDownloadEvent(chapterId, "manga/serial", "CBZ", "FAIL", 0, -1, false, 0, "HTTP_${e.code}", e.message)
            throw e
        }
    }
}
