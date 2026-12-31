package com.scarletia.folio.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.scarletia.folio.domain.model.BookFormat
import com.scarletia.folio.domain.model.DownloadStatus
import com.scarletia.folio.domain.model.LibraryStatus
import com.scarletia.folio.domain.model.MangaEditionMode
import com.scarletia.folio.domain.model.SourceType
import com.scarletia.folio.domain.model.WorkType

@Entity(tableName = "works", indices = [Index("title"), Index(value = ["type", "isFavorite"])])
data class WorkEntity(
    @PrimaryKey val id: String,
    val type: WorkType,
    val title: String,
    val originalTitle: String?,
    val author: String?,
    val illustrator: String?,
    val summary: String,
    val coverUrl: String?,
    val localCoverPath: String?,
    val tagsJson: String,
    val sourceId: String?,
    val remoteUrl: String?,
    val preferredMode: MangaEditionMode,
    val isFavorite: Boolean,
    val libraryStatus: LibraryStatus,
    val publisher: String?,
    val volumeCount: Int,
    val updatedAt: Long,
    val createdAt: Long,
)

@Entity(
    tableName = "volumes",
    foreignKeys = [ForeignKey(entity = WorkEntity::class, parentColumns = ["id"], childColumns = ["workId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["workId", "sortOrder"])],
)
data class VolumeEntity(
    @PrimaryKey val id: String,
    val workId: String,
    val volumeNumber: Float,
    val sortOrder: Int,
    val title: String,
    val coverUrl: String?,
    val format: BookFormat,
    val downloadUrl: String,
    val sourceId: String?,
    val fileSizeBytes: Long?,
    val localFilePath: String?,
    val publishedAt: Long?,
    val isbn: String?,
    val publisher: String?,
    val remoteId: String?,
)

@Entity(
    tableName = "manga_chapters",
    foreignKeys = [ForeignKey(entity = WorkEntity::class, parentColumns = ["id"], childColumns = ["workId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["workId", "sortOrder"])],
)
data class MangaChapterEntity(
    @PrimaryKey val id: String,
    val workId: String,
    val chapterNumber: Float?,
    val volumeNumber: Float?,
    val sortOrder: Int,
    val title: String,
    val scanGroup: String?,
    val language: String?,
    val format: BookFormat,
    val pageCount: Int?,
    val downloadUrl: String,
    val sourceId: String?,
    val localFilePath: String?,
    val externalUrl: String?,
    val unavailable: Boolean,
    val updatedAt: Long,
)

@Entity(tableName = "book_sources")
data class BookSourceEntity(
    @PrimaryKey val id: String,
    val name: String,
    val sourceType: SourceType,
    val baseUrl: String,
    val authHeaderJson: String?,
    val ruleJson: String?,
    val supportsLightNovel: Boolean,
    val supportsManga: Boolean,
    val enabled: Boolean,
    val priority: Int,
    val lastSyncAt: Long?,
    val allowLan: Boolean,
)

@Entity(
    tableName = "download_tasks",
    indices = [Index(value = ["status", "updatedAt"]), Index(value = ["targetType", "targetId"]), Index(value = ["taskKey"], unique = true)],
)
data class DownloadTaskEntity(
    @PrimaryKey val id: String,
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
)

@Entity(tableName = "translation_cache")
data class TranslationCacheEntity(
    @PrimaryKey val key: String,
    val sourceText: String,
    val translatedText: String,
    val targetLang: String,
    val engine: String,
    val createdAt: Long,
)

@Entity(tableName = "reading_progress")
data class ReadingProgressEntity(
    @PrimaryKey val id: String,
    val workId: String,
    val targetId: String,
    val position: Int,
    val page: Int,
    val updatedAt: Long,
)
