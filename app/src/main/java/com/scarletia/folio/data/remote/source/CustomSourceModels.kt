package com.scarletia.folio.data.remote.source

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class CustomSourceConfig(
    val schemaVersion: Int = 1,
    val id: String,
    val name: String,
    val kind: String = "mixed",
    val parser: String,
    val baseUrl: String,
    val charset: String = "UTF-8",
    val testQuery: String = "",
    val allowedHosts: List<String> = emptyList(),
    val credentialRef: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val search: StageRule? = null,
    val volumes: StageRule? = null,
    val chapters: StageRule? = null,
    val download: DownloadRule? = null,
    val kindMap: Map<String, String> = emptyMap(),
)

@Serializable
data class StageRule(
    val urlTemplate: String,
    val method: String = "GET",
    val pageStart: Int = 1,
    val listPath: String = "",
    val fields: Map<String, JsonElement> = emptyMap(),
    val nextPage: JsonElement? = null,
    val pagination: String? = null,
    val bodyType: String? = null,
    val bodyTemplate: JsonElement? = null,
    val headers: Map<String, String> = emptyMap(),
    val charset: String? = null,
    val responseCharset: String? = null,
)

@Serializable
data class DownloadRule(
    val urlTemplate: String = "{detailUrl}",
    val method: String = "GET",
    val files: Map<String, JsonElement> = emptyMap(),
    val imageList: ImageListRule? = null,
    val direct: Boolean = false,
    val format: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val charset: String? = null,
)

@Serializable
data class ImageListRule(
    val listPath: String,
    val url: JsonElement,
    val nextPage: JsonElement? = null,
)

@Serializable
data class ExtractorRule(
    val select: String = "",
    val attr: String? = null,
    val regex: String? = null,
    val group: Int = 1,
    val raw: Boolean = false,
)

data class SourceSearchHit(
    val id: String,
    val title: String,
    val detailUrl: String,
    val cover: String? = null,
    val author: String? = null,
    val kind: String? = null,
)

data class SourceListItem(
    val id: String,
    val title: String,
    val detailUrl: String,
    val cover: String? = null,
    val index: String? = null,
)

data class SourceDownloadPlan(
    val files: Map<String, String> = emptyMap(),
    val imageUrls: List<String> = emptyList(),
)

data class SourceTestStage(
    val stage: String,
    val status: String,
    val httpStatus: Int? = null,
    val charset: String? = null,
    val count: Int? = null,
    val durationMs: Long? = null,
    val errorCode: String? = null,
    val message: String? = null,
)

data class SourceTestReport(
    val ok: Boolean,
    val sourceId: String,
    val stages: List<SourceTestStage>,
    val samples: Map<String, Any?>,
)
