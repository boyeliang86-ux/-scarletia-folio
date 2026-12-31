package com.scarletia.folio.data.remote.bangumi

import com.scarletia.folio.domain.model.CatalogHit
import com.scarletia.folio.domain.model.SourceType
import com.scarletia.folio.domain.model.VolumeInfo
import com.scarletia.folio.domain.model.WorkType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class BangumiSearchPage(
    val items: List<CatalogHit>,
    val total: Int,
    val limit: Int,
    val offset: Int,
)

data class BangumiVolumeDetail(
    val id: Int,
    val title: String,
    val date: String?,
    val isbn: String?,
    val publisher: String?,
    val coverUrl: String?,
    val editions: List<String>,
)

object BangumiParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun lightNovelSearchBody(keyword: String): String =
        """{"keyword":${jsonString(keyword)},"sort":"match","filter":{"type":[1],"nsfw":false,"tag":["轻小说"]}}"""

    fun novelSearchBody(keyword: String): String =
        """{"keyword":${jsonString(keyword)},"sort":"match","filter":{"type":[1],"nsfw":false,"meta_tags":["小说"]}}"""

    fun mangaSearchBody(keyword: String): String =
        """{"keyword":${jsonString(keyword)},"sort":"match","filter":{"type":[1],"nsfw":false,"meta_tags":["漫画"]}}"""

    fun mangaTagSearchBody(keyword: String): String =
        """{"keyword":${jsonString(keyword)},"sort":"match","filter":{"type":[1],"nsfw":false,"tag":["漫画"]}}"""

    fun parseSearch(body: String): BangumiSearchPage {
        val root = json.parseToJsonElement(body).jsonObject
        val data = root["data"] as? JsonArray ?: JsonArray(emptyList())
        val items = data.mapNotNull { parseSubjectHit(it.jsonObject) }
            .distinctBy { it.remoteId }
            .sortedWith(compareByDescending<CatalogHit> { it.series }.thenBy { it.title })
        return BangumiSearchPage(
            items = items,
            total = root["total"]?.jsonPrimitive?.intOrNull ?: items.size,
            limit = root["limit"]?.jsonPrimitive?.intOrNull ?: 20,
            offset = root["offset"]?.jsonPrimitive?.intOrNull ?: 0,
        )
    }

    fun parseSubjectHit(obj: JsonObject): CatalogHit? {
        val type = obj["type"]?.jsonPrimitive?.intOrNull ?: return null
        val nsfw = obj["nsfw"]?.jsonPrimitive?.booleanOrNull ?: false
        if (type != 1 || nsfw) return null
        val id = obj["id"]?.jsonPrimitive?.intOrNull ?: return null
        val name = obj.str("name").orEmpty()
        val nameCn = obj.str("name_cn")
        val title = if (!nameCn.isNullOrBlank()) nameCn else name
        val platform = obj.str("platform")
        val metaTags = stringList(obj["meta_tags"])
        val tags = tagNames(obj["tags"])
        val workType = classify(platform, metaTags, tags)
        val images = obj["images"] as? JsonObject
        val cover = images?.str("large") ?: images?.str("common") ?: images?.str("medium")
        return CatalogHit(
            id = "bangumi:$id",
            source = SourceType.BANGUMI,
            remoteId = id.toString(),
            title = title.ifBlank { name },
            originalTitle = name,
            coverUrl = cover,
            summary = obj.str("summary").orEmpty(),
            workType = workType,
            series = obj["series"]?.jsonPrimitive?.booleanOrNull ?: false,
            platform = platform,
            tags = (metaTags + tags).distinct(),
            extra = mapOf(
                "volumesHint" to (obj["volumes"]?.jsonPrimitive?.intOrNull ?: 0).toString(),
            ),
        )
    }

    fun classify(platform: String?, metaTags: List<String>, tags: List<String>): WorkType {
        val p = platform?.trim().orEmpty()
        if (p == "漫画") return WorkType.MANGA
        if (p == "小说") {
            return if (hasExactLightNovel(metaTags, tags)) WorkType.LIGHT_NOVEL else WorkType.NOVEL
        }
        if (p == "画集") return WorkType.OTHER
        if (p.isEmpty()) {
            val metaManga = metaTags.any { it == "漫画" }
            val metaNovel = metaTags.any { it == "小说" }
            val tagManga = tags.any { it == "漫画" }
            val tagLn = hasExactLightNovel(emptyList(), tags)
            if (metaManga && !metaNovel) return WorkType.MANGA
            if (metaNovel || tagLn) return if (tagLn || metaTags.any { it == "轻小说" }) WorkType.LIGHT_NOVEL else WorkType.NOVEL
            if (tagManga) return WorkType.MANGA
        }
        return WorkType.OTHER
    }

    fun hasExactLightNovel(metaTags: List<String>, tags: List<String>): Boolean {
        return metaTags.any { it == "轻小说" } || tags.any { it == "轻小说" }
    }

    fun parseRelatedTankobon(body: String, workId: String): List<VolumeInfo> {
        val arr = json.parseToJsonElement(body).let {
            if (it is JsonArray) it else JsonArray(emptyList())
        }
        val volumes = arr.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val type = obj["type"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            val relation = obj.str("relation")
            if (type != 1 || relation != "单行本") return@mapNotNull null
            val id = obj["id"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            val name = obj.str("name").orEmpty()
            val nameCn = obj.str("name_cn")
            val title = if (!nameCn.isNullOrBlank()) nameCn else name
            val images = obj["images"] as? JsonObject
            val cover = images?.str("common") ?: images?.str("large")
            VolumeInfo(
                id = "bangumi-vol:$id",
                workId = workId,
                volumeNumber = extractVolumeNumber(title.ifBlank { name }),
                sortOrder = 0,
                title = title.ifBlank { name },
                coverUrl = cover,
                remoteId = id.toString(),
            )
        }.distinctBy { it.remoteId }
        return sortVolumes(volumes)
    }

    fun parseVolumeDetail(body: String): BangumiVolumeDetail {
        val obj = json.parseToJsonElement(body).jsonObject
        val id = obj["id"]?.jsonPrimitive?.intOrNull ?: 0
        val name = obj.str("name").orEmpty()
        val nameCn = obj.str("name_cn")
        val title = if (!nameCn.isNullOrBlank()) nameCn else name
        val date = obj.str("date")?.takeIf { it.matches(Regex("""\d{4}-\d{2}-\d{2}""")) }
        val infobox = obj["infobox"] as? JsonArray
        val isbn = normalizeIsbn(infoboxValue(infobox, "ISBN") ?: infoboxValue(infobox, "ISBN-10"))
        val publisher = infoboxValue(infobox, "出版社")
        val saleDate = date ?: infoboxValue(infobox, "发售日")
        val images = obj["images"] as? JsonObject
        val cover = images?.str("large") ?: images?.str("common")
        val editions = infoboxEditions(infobox)
        return BangumiVolumeDetail(id, title, saleDate, isbn, publisher, cover, editions)
    }

    fun sortVolumes(volumes: List<VolumeInfo>): List<VolumeInfo> {
        return volumes.sortedWith(
            compareBy<VolumeInfo> { if (it.volumeNumber > 0f) it.volumeNumber else Float.MAX_VALUE }
                .thenBy { it.publishedAt ?: "9999-99-99" }
                .thenBy { it.title },
        ).mapIndexed { index, v -> v.copy(sortOrder = index) }
    }

    fun extractVolumeNumber(title: String): Float {
        val patterns = listOf(
            Regex("""[（(]\s*(\d+(?:\.\d+)?)\s*[)）]"""),
            Regex("""第\s*(\d+(?:\.\d+)?)\s*[卷册]"""),
            Regex("""(?:vol\.?|volume)\s*(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE),
            Regex("""\b(\d+(?:\.\d+)?)\b"""),
        )
        for (p in patterns) {
            val m = p.find(title) ?: continue
            return m.groupValues[1].toFloatOrNull() ?: continue
        }
        return 0f
    }

    fun infoboxValue(infobox: JsonArray?, key: String): String? {
        if (infobox == null) return null
        for (el in infobox) {
            val obj = el as? JsonObject ?: continue
            if (obj.str("key") != key) continue
            return flattenInfoboxValue(obj["value"])
        }
        return null
    }

    fun infoboxEditions(infobox: JsonArray?): List<String> {
        if (infobox == null) return emptyList()
        return infobox.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val key = obj.str("key") ?: return@mapNotNull null
            if (!key.startsWith("版本")) return@mapNotNull null
            val value = flattenInfoboxValue(obj["value"]) ?: return@mapNotNull null
            "$key:$value"
        }
    }

    fun flattenInfoboxValue(value: JsonElement?): String? {
        if (value == null) return null
        return when (value) {
            is JsonPrimitive -> value.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            is JsonArray -> value.mapNotNull { item ->
                when (item) {
                    is JsonPrimitive -> item.contentOrNull
                    is JsonObject -> item.str("v")
                    else -> null
                }
            }.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" / ").ifBlank { null }
            else -> null
        }
    }

    fun normalizeIsbn(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.replace(" ", "").replace("-", "")
        return if (cleaned.length == 10 || cleaned.length == 13) cleaned else cleaned.ifBlank { null }
    }

    private fun stringList(el: JsonElement?): List<String> {
        val arr = el as? JsonArray ?: return emptyList()
        return arr.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
    }

    private fun tagNames(el: JsonElement?): List<String> {
        val arr = el as? JsonArray ?: return emptyList()
        return arr.mapNotNull { (it as? JsonObject)?.str("name") }
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun jsonString(value: String): String =
        buildString {
            append('"')
            value.forEach { ch ->
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> append(ch)
                }
            }
            append('"')
        }
}
