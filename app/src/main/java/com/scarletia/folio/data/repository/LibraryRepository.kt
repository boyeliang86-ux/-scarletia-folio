package com.scarletia.folio.data.repository

import com.scarletia.folio.data.local.AppDatabase
import com.scarletia.folio.data.local.entity.BookSourceEntity
import com.scarletia.folio.data.local.entity.MangaChapterEntity
import com.scarletia.folio.data.local.entity.VolumeEntity
import com.scarletia.folio.data.local.entity.WorkEntity
import com.scarletia.folio.domain.model.BookFormat
import com.scarletia.folio.domain.model.CatalogHit
import com.scarletia.folio.domain.model.ChapterInfo
import com.scarletia.folio.domain.model.LibraryStatus
import com.scarletia.folio.domain.model.MangaEditionMode
import com.scarletia.folio.domain.model.SourceType
import com.scarletia.folio.domain.model.VolumeInfo
import com.scarletia.folio.domain.model.WorkDetail
import com.scarletia.folio.domain.model.WorkType
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class LibraryRepository(private val db: AppDatabase) {
    fun favorites(): Flow<List<WorkEntity>> = db.workDao().observeFavorites()
    fun observeWork(id: String) = db.workDao().observe(id)
    fun observeVolumes(workId: String) = db.volumeDao().observe(workId)
    fun observeChapters(workId: String) = db.chapterDao().observe(workId)
    fun sources() = db.sourceDao().observe()

    suspend fun getWork(id: String) = db.workDao().get(id)
    suspend fun listSources() = db.sourceDao().list()
    suspend fun getSource(id: String) = db.sourceDao().get(id)

    suspend fun saveCatalog(detail: WorkDetail, favorite: Boolean) {
        val now = System.currentTimeMillis()
        val existing = db.workDao().get(detail.hit.id)
        db.workDao().upsert(
            WorkEntity(
                id = detail.hit.id,
                type = detail.hit.workType,
                title = detail.hit.title,
                originalTitle = detail.hit.originalTitle,
                author = detail.hit.author,
                illustrator = detail.illustrator,
                summary = detail.hit.summary,
                coverUrl = detail.hit.coverUrl,
                localCoverPath = existing?.localCoverPath,
                tagsJson = Json.encodeToString(detail.hit.tags),
                sourceId = detail.hit.source.name.lowercase(),
                remoteUrl = detail.hit.detailUrl,
                preferredMode = existing?.preferredMode ?: MangaEditionMode.TANKOBON,
                isFavorite = favorite || existing?.isFavorite == true,
                libraryStatus = existing?.libraryStatus ?: LibraryStatus.WANT,
                publisher = detail.publisher,
                volumeCount = detail.volumeCount,
                updatedAt = now,
                createdAt = existing?.createdAt ?: now,
            ),
        )
        if (detail.volumes.isNotEmpty()) {
            db.volumeDao().upsertAll(detail.volumes.map { it.toEntity() })
        }
        if (detail.chapters.isNotEmpty()) {
            db.chapterDao().upsertAll(detail.chapters.map { it.toEntity() })
        }
    }

    suspend fun setFavorite(id: String, favorite: Boolean) {
        val work = db.workDao().get(id) ?: return
        db.workDao().upsert(work.copy(isFavorite = favorite, updatedAt = System.currentTimeMillis()))
    }

    suspend fun setPreferredMode(id: String, mode: MangaEditionMode) {
        val work = db.workDao().get(id) ?: return
        db.workDao().upsert(work.copy(preferredMode = mode, updatedAt = System.currentTimeMillis()))
    }

    suspend fun markVolumeDownloaded(id: String, path: String, format: BookFormat) {
        val vol = db.volumeDao().get(id) ?: return
        db.volumeDao().update(vol.copy(localFilePath = path, format = format))
    }

    suspend fun markChapterDownloaded(id: String, path: String) {
        val ch = db.chapterDao().get(id) ?: return
        db.chapterDao().update(ch.copy(localFilePath = path))
    }

    suspend fun upsertSource(entity: BookSourceEntity) = db.sourceDao().upsert(entity)
    suspend fun deleteSource(id: String) = db.sourceDao().delete(id)

    suspend fun importLocalWork(
        title: String,
        type: WorkType,
        path: String,
        format: BookFormat,
        serial: Boolean,
    ) {
        val now = System.currentTimeMillis()
        val id = "local:${DownloadSafe(path)}"
        db.workDao().upsert(
            WorkEntity(
                id = id,
                type = type,
                title = title,
                originalTitle = title,
                author = null,
                illustrator = null,
                summary = "本地导入",
                coverUrl = null,
                localCoverPath = null,
                tagsJson = "[]",
                sourceId = "local",
                remoteUrl = path,
                preferredMode = if (serial) MangaEditionMode.SERIALIZED else MangaEditionMode.TANKOBON,
                isFavorite = true,
                libraryStatus = LibraryStatus.READING,
                publisher = null,
                volumeCount = 1,
                updatedAt = now,
                createdAt = now,
            ),
        )
        if (serial) {
            db.chapterDao().upsertAll(
                listOf(
                    MangaChapterEntity(
                        id = "$id-ch",
                        workId = id,
                        chapterNumber = 1f,
                        volumeNumber = null,
                        sortOrder = 0,
                        title = title,
                        scanGroup = null,
                        language = null,
                        format = format,
                        pageCount = null,
                        downloadUrl = path,
                        sourceId = "local",
                        localFilePath = path,
                        externalUrl = null,
                        unavailable = false,
                        updatedAt = now,
                    ),
                ),
            )
        } else {
            db.volumeDao().upsertAll(
                listOf(
                    VolumeEntity(
                        id = "$id-vol",
                        workId = id,
                        volumeNumber = 1f,
                        sortOrder = 0,
                        title = title,
                        coverUrl = null,
                        format = format,
                        downloadUrl = path,
                        sourceId = "local",
                        fileSizeBytes = java.io.File(path).length(),
                        localFilePath = path,
                        publishedAt = now,
                        isbn = null,
                        publisher = null,
                        remoteId = null,
                    ),
                ),
            )
        }
    }

    private fun DownloadSafe(path: String) = path.hashCode().toUInt().toString(16)
}

private fun VolumeInfo.toEntity() = VolumeEntity(
    id = id,
    workId = workId,
    volumeNumber = volumeNumber,
    sortOrder = sortOrder,
    title = title,
    coverUrl = coverUrl,
    format = format,
    downloadUrl = downloadUrl,
    sourceId = null,
    fileSizeBytes = null,
    localFilePath = null,
    publishedAt = null,
    isbn = isbn,
    publisher = publisher,
    remoteId = remoteId,
)

private fun ChapterInfo.toEntity() = MangaChapterEntity(
    id = id,
    workId = workId,
    chapterNumber = chapterNumber,
    volumeNumber = volumeNumber,
    sortOrder = sortOrder,
    title = title,
    scanGroup = scanGroup,
    language = language,
    format = BookFormat.CBZ,
    pageCount = pageCount,
    downloadUrl = downloadUrl,
    sourceId = "mangadex",
    localFilePath = null,
    externalUrl = externalUrl,
    unavailable = unavailable,
    updatedAt = System.currentTimeMillis(),
)
