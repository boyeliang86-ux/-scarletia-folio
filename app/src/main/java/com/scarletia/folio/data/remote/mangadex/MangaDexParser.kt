package com.scarletia.folio.data.remote.mangadex

import com.scarletia.folio.domain.model.CatalogHit
import com.scarletia.folio.domain.model.ChapterInfo
import com.scarletia.folio.domain.model.SourceType
import com.scarletia.folio.domain.model.VolumeInfo
import com.scarletia.folio.domain.model.WorkType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class MangaDexSearchPage(
    val items: List<CatalogHit>,
    val total: Int,
    val limit: Int,
    val offset: Int,
)

data class MangaDexFeedPage(
    val chapters: List<ChapterInfo>,
    val total: Int,
    val limit: Int,
    val offset: Int,
)

data class AtHomePages(
    val baseUrl: String,
    val hash: String,
    val data: List<String>,
    val dataSaver: List<String>,
    val fetchedAtMs: Long,
) {
    fun originalUrls(): List<String> = data.map { "$baseUrl/data/$hash/$it" }
    fun saverUrls(): List<String> = dataSaver.map { "$baseUrl/data-saver/$hash/$it" }
    fun expired(now: Long, ttlMs: Long = 10 * 60 * 1000L) = now - fetchedAtMs > ttlMs
}

object MangaDexParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun coverUrl(mangaId: String, fileName: String, size: Int? = 512): String {
        val base = "https://uploads.mangadex.org/covers/$mangaId/$fileName"
        return if (size == null) base else "$base.$size.jpg"
    }

    fun parseSearch(body: String): MangaDexSearchPage {
        val root = json.parseToJsonElement(body).jsonObject
        if (root.str("result") != null && root.str("result") != "ok") {
            return MangaDexSearchPage(emptyList(), 0, 20, 0)
        }
        val data = root["data"] as? JsonArray ?: JsonArray(emptyList())
        val items = data.mapNotNull { parseManga(it.jsonObject) }
        return MangaDexSearchPage(
            items = items,
            total = root["total"]?.jsonPrimitive?.intOrNull ?: items.size,
            limit = root["limit"]?.jsonPrimitive?.intOrNull ?: 20,
            offset = root["offset"]?.jsonPrimitive?.intOrNull ?: 0,
        )
    }

    fun parseManga(obj: JsonObject): CatalogHit? {
        val id = obj.str("id") ?: return null
        val attr = obj["attributes"] as? JsonObject ?: return null
        val title = pickPreferredTitle(attr["title"] as? JsonObject, attr["altTitles"] as? JsonArray) ?: id
        val desc = pickLocalized(attr["description"] as? JsonObject).orEmpty()
        val rels = obj["relationships"] as? JsonArray ?: JsonArray(emptyList())
        val coverFile = rels.mapNotNull { it as? JsonObject }
            .firstOrNull { it.str("type") == "cover_art" }
            ?.get("attributes")?.let { it as? JsonObject }
            ?.str("fileName")
        val author = rels.mapNotNull { it as? JsonObject }
            .firstOrNull { it.str("type") == "author" }
            ?.get("attributes")?.let { it as? JsonObject }
            ?.str("name")
        return CatalogHit(
            id = "mangadex:$id",
            source = SourceType.MANGADEX,
            remoteId = id,
            title = title,
            author = author,
            coverUrl = coverFile?.let { coverUrl(id, it, 512) },
            summary = desc,
            workType = WorkType.MANGA,
            series = true,
            extra = mapOf(
                "status" to (attr.str("status") ?: ""),
                "lastVolume" to (attr.str("lastVolume") ?: ""),
                "lastChapter" to (attr.str("lastChapter") ?: ""),
            ),
        )
    }

    fun parseFeed(body: String, workId: String): MangaDexFeedPage {
        val root = json.parseToJsonElement(body).jsonObject
        val data = root["data"] as? JsonArray ?: JsonArray(emptyList())
        val chapters = data.mapIndexedNotNull { index, el ->
            parseChapter(el.jsonObject, workId, index)
        }
        return MangaDexFeedPage(
            chapters = chapters,
            total = root["total"]?.jsonPrimitive?.intOrNull ?: chapters.size,
            limit = root["limit"]?.jsonPrimitive?.intOrNull ?: 100,
            offset = root["offset"]?.jsonPrimitive?.intOrNull ?: 0,
        )
    }

    fun parseChapter(obj: JsonObject, workId: String, index: Int): ChapterInfo? {
        val id = obj.str("id") ?: return null
        val attr = obj["attributes"] as? JsonObject ?: return null
        val volume = attr.str("volume")?.toFloatOrNull()
        val chapter = attr.str("chapter")?.toFloatOrNull()
        val titleRaw = attr.str("title")
        val lang = attr.str("translatedLanguage")
        val pages = attr["pages"]?.jsonPrimitive?.intOrNull
        val external = attr.str("externalUrl")
        val unavailable = attr["isUnavailable"]?.jsonPrimitive?.booleanOrNull ?: false
        val rels = obj["relationships"] as? JsonArray ?: JsonArray(emptyList())
        val group = rels.mapNotNull { it as? JsonObject }
            .firstOrNull { it.str("type") == "scanlation_group" }
            ?.get("attributes")?.let { it as? JsonObject }
            ?.str("name")
        val title = when {
            !titleRaw.isNullOrBlank() -> titleRaw
            chapter != null -> "第 ${trimNum(chapter)} 话"
            else -> "单篇"
        }
        return ChapterInfo(
            id = "mangadex-ch:$id",
            workId = workId,
            chapterNumber = chapter,
            volumeNumber = volume,
            sortOrder = index,
            title = title,
            scanGroup = group,
            language = lang,
            pageCount = pages,
            downloadUrl = id,
            externalUrl = external,
            unavailable = unavailable || ((pages ?: 0) == 0 && external.isNullOrBlank()),
            remoteId = id,
        )
    }

    fun groupTankobon(chapters: List<ChapterInfo>, workId: String): List<VolumeInfo> {
        return chapters.filter { it.volumeNumber != null }
            .groupBy { it.volumeNumber!! }
            .toSortedMap()
            .entries
            .mapIndexed { index, (vol, chs) ->
                VolumeInfo(
                    id = "mangadex-vol:$workId:$vol",
                    workId = workId,
                    volumeNumber = vol,
                    sortOrder = index,
                    title = "单行本 Vol.${trimNum(vol)}",
                    downloadUrl = chs.joinToString(",") { it.remoteId ?: it.downloadUrl },
                    remoteId = vol.toString(),
                )
            }
    }

    fun parseAtHome(body: String, now: Long): AtHomePages {
        val root = json.parseToJsonElement(body).jsonObject
        val baseUrl = root.str("baseUrl") ?: error("missing baseUrl")
        val chapter = root["chapter"]?.jsonObject ?: error("missing chapter")
        val hash = chapter.str("hash") ?: error("missing hash")
        val data = (chapter["data"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
        val saver = (chapter["dataSaver"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
        return AtHomePages(baseUrl, hash, data, saver, now)
    }

    fun pickPreferredTitle(title: JsonObject?, altTitles: JsonArray?): String? {
        val alts = altTitles?.mapNotNull { it as? JsonObject }.orEmpty()
        for (lang in listOf("zh", "zh-hk", "en")) {
            title?.str(lang)?.takeIf { it.isNotBlank() }?.let { return it }
            alts.firstNotNullOfOrNull { it.str(lang)?.takeIf { v -> v.isNotBlank() } }?.let { return it }
        }
        return pickLocalized(title) ?: pickAltTitle(altTitles)
    }

    fun pickLocalized(map: JsonObject?): String? {
        if (map == null) return null
        val order = listOf("zh", "zh-hk", "en", "ja", "ja-ro")
        for (k in order) {
            val v = map.str(k)
            if (!v.isNullOrBlank()) return v
        }
        return map.values.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.firstOrNull { it.isNotBlank() }
    }

    fun pickAltTitle(arr: JsonArray?): String? {
        if (arr == null) return null
        val maps = arr.mapNotNull { it as? JsonObject }
        for (k in listOf("zh", "zh-hk", "en")) {
            maps.firstNotNullOfOrNull { it.str(k) }?.let { if (it.isNotBlank()) return it }
        }
        return maps.firstNotNullOfOrNull { pickLocalized(it) }
    }

    fun trimNum(n: Float): String =
        if (n % 1f == 0f) n.toInt().toString() else n.toString()

    private fun JsonObject.str(key: String): String? {
        val el = this[key] ?: return null
        if (el is JsonPrimitive) {
            val c = el.contentOrNull
            return if (c.isNullOrBlank() || c == "null") null else c
        }
        return null
    }
}
