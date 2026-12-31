package com.scarletia.folio.domain.model

enum class WorkType { LIGHT_NOVEL, NOVEL, MANGA, OTHER }

enum class MangaEditionMode { TANKOBON, SERIALIZED }

enum class BookFormat { EPUB, CBZ, PDF, TXT, UNKNOWN }

enum class SourceType { BANGUMI, MANGADEX, OPDS_V1, CUSTOM_RULE, DIRECT_LINK }

enum class DownloadStatus { QUEUED, RUNNING, PAUSED, COMPLETED, FAILED, CANCELED }

enum class LibraryStatus { WANT, READING, FINISHED }

enum class ThemePreference { SYSTEM, LIGHT, DARK }

enum class TranslationEngine { MLKIT, PUBLIC, LLM }

enum class OverlayMode { ORIGINAL, TRANSLATED, BILINGUAL }

enum class ReaderKind { NOVEL, MANGA }

data class CatalogHit(
    val id: String,
    val source: SourceType,
    val remoteId: String,
    val title: String,
    val originalTitle: String? = null,
    val author: String? = null,
    val coverUrl: String? = null,
    val summary: String = "",
    val workType: WorkType,
    val series: Boolean = true,
    val platform: String? = null,
    val tags: List<String> = emptyList(),
    val detailUrl: String? = null,
    val extra: Map<String, String> = emptyMap(),
)

data class VolumeInfo(
    val id: String,
    val workId: String,
    val volumeNumber: Float,
    val sortOrder: Int,
    val title: String,
    val coverUrl: String? = null,
    val format: BookFormat = BookFormat.UNKNOWN,
    val downloadUrl: String = "",
    val publishedAt: String? = null,
    val isbn: String? = null,
    val publisher: String? = null,
    val remoteId: String? = null,
)

data class ChapterInfo(
    val id: String,
    val workId: String,
    val chapterNumber: Float?,
    val volumeNumber: Float?,
    val sortOrder: Int,
    val title: String,
    val scanGroup: String? = null,
    val language: String? = null,
    val pageCount: Int? = null,
    val downloadUrl: String = "",
    val externalUrl: String? = null,
    val unavailable: Boolean = false,
    val remoteId: String? = null,
)

data class WorkDetail(
    val hit: CatalogHit,
    val illustrator: String? = null,
    val publisher: String? = null,
    val volumeCount: Int = 0,
    val volumes: List<VolumeInfo> = emptyList(),
    val chapters: List<ChapterInfo> = emptyList(),
)

data class OcrBox(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

data class TranslatedBubble(
    val original: String,
    val translated: String,
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    val fontSp: Float,
)
