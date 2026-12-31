package com.scarletia.folio.data.remote.mangadex

import com.scarletia.folio.data.download.CbzPacker
import com.scarletia.folio.data.log.UsageLogger
import com.scarletia.folio.data.remote.http.RateLimiter
import com.scarletia.folio.data.security.HostPolicy
import com.scarletia.folio.data.security.SafeHttp
import com.scarletia.folio.data.security.UrlSafety
import com.scarletia.folio.domain.model.CatalogHit
import com.scarletia.folio.domain.model.ChapterInfo
import com.scarletia.folio.domain.model.WorkDetail
import kotlinx.coroutines.delay
import java.io.File
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

class MangaDexClient(
    private val http: SafeHttp,
    private val logger: UsageLogger? = null,
) {
    private val apiLimiter = RateLimiter(permitsPerSecond = 4.0)
    private val atHomeTimes = ArrayDeque<Long>()
    private val policy = HostPolicy(restrictToAllowedHosts = false)
    private val atHomeCache = ConcurrentHashMap<String, AtHomePages>()

    suspend fun search(query: String, offset: Int = 0): List<CatalogHit> {
        val url = buildString {
            append("https://api.mangadex.org/manga?title=")
            append(java.net.URLEncoder.encode(query, Charsets.UTF_8))
            append("&includes[]=cover_art&includes[]=author")
            append("&contentRating[]=safe&contentRating[]=suggestive")
            append("&limit=20&offset=$offset")
        }
        val body = apiGet(url)
        return MangaDexParser.parseSearch(body).items
    }

    suspend fun detail(id: String): CatalogHit {
        val url = "https://api.mangadex.org/manga/$id?includes[]=cover_art&includes[]=author"
        val body = apiGet(url)
        val root = kotlinx.serialization.json.Json.parseToJsonElement(body)
        val data = (root as kotlinx.serialization.json.JsonObject)["data"] as kotlinx.serialization.json.JsonObject
        return MangaDexParser.parseManga(data) ?: error("无法解析 MangaDex 作品")
    }

    suspend fun feed(mangaId: String, workId: String): List<ChapterInfo> {
        val all = mutableListOf<ChapterInfo>()
        var offset = 0
        while (offset < 10_000) {
            val url = "https://api.mangadex.org/manga/$mangaId/feed" +
                "?translatedLanguage[]=zh&translatedLanguage[]=zh-hk&translatedLanguage[]=en" +
                "&order[volume]=asc&order[chapter]=asc&includes[]=scanlation_group&limit=100&offset=$offset"
            val page = MangaDexParser.parseFeed(apiGet(url), workId)
            if (page.chapters.isEmpty()) break
            all += page.chapters
            offset += page.limit
            if (offset >= page.total) break
        }
        return all.distinctBy { it.remoteId }
    }

    suspend fun loadDetail(id: String): WorkDetail {
        val hit = detail(id)
        val chapters = feed(id, hit.id)
        val volumes = MangaDexParser.groupTankobon(chapters, hit.id)
        return WorkDetail(hit = hit, volumeCount = volumes.size, volumes = volumes, chapters = chapters)
    }

    suspend fun atHome(chapterId: String, force: Boolean = false): AtHomePages {
        val cached = atHomeCache[chapterId]
        val now = System.currentTimeMillis()
        if (!force && cached != null && !cached.expired(now)) return cached
        throttleAtHome()
        val resp = http.get(
            "https://api.mangadex.org/at-home/server/$chapterId",
            apiHeaders(),
            policy,
        )
        if (resp.code == 404 || resp.code == 410) {
            throw ChapterUnavailableException(chapterId, resp.code)
        }
        if (resp.code == 429) {
            delay(2000)
            throw IllegalStateException("MangaDex 限流")
        }
        if (resp.code !in 200..299) error("at-home HTTP ${resp.code}")
        val pages = MangaDexParser.parseAtHome(resp.bytes.decodeToString(), now)
        atHomeCache[chapterId] = pages
        return pages
    }

    suspend fun downloadChapterCbz(chapterId: String, dest: File, dataSaver: Boolean): File {
        var pages = atHome(chapterId)
        val images = mutableListOf<ByteArray>()
        val urls = if (dataSaver) pages.saverUrls().ifEmpty { pages.originalUrls() } else pages.originalUrls()
        urls.forEachIndexed { index, url ->
            val bytes = fetchImage(url, pages, chapterId, dataSaver)
            images += bytes
        }
        CbzPacker.pack(images, dest)
        return dest
    }

    suspend fun pageBytes(chapterId: String, index: Int, dataSaver: Boolean): ByteArray {
        val pages = atHome(chapterId)
        val urls = if (dataSaver) pages.saverUrls().ifEmpty { pages.originalUrls() } else pages.originalUrls()
        val url = urls.getOrNull(index) ?: error("页码越界")
        return fetchImage(url, pages, chapterId, dataSaver)
    }

    suspend fun pageCount(chapterId: String): Int = atHome(chapterId).data.size

    private suspend fun fetchImage(url: String, pages: AtHomePages, chapterId: String, dataSaver: Boolean): ByteArray {
        UrlSafety.parseAndCheck(url, policy)
        val started = System.currentTimeMillis()
        var resp = http.get(url, mapOf("User-Agent" to BangumiClientUserAgent()), policy, maxBytes = 30 * 1024 * 1024)
        if (resp.code == 403 || resp.code == 404) {
            val refreshed = atHome(chapterId, force = true)
            val urls = if (dataSaver) refreshed.saverUrls().ifEmpty { refreshed.originalUrls() } else refreshed.originalUrls()
            val idx = pages.data.indexOfFirst { url.endsWith(it) }.coerceAtLeast(0)
            val retryUrl = urls.getOrNull(idx) ?: urls.first()
            resp = http.get(retryUrl, mapOf("User-Agent" to BangumiClientUserAgent()), policy, maxBytes = 30 * 1024 * 1024)
        }
        reportIfNeeded(url, resp.code in 200..299, resp.bytes.size, System.currentTimeMillis() - started, resp.headers["X-Cache"] ?: resp.headers["x-cache"])
        if (resp.code !in 200..299) error("图片 HTTP ${resp.code}")
        return resp.bytes
    }

    private fun reportIfNeeded(url: String, success: Boolean, bytes: Int, duration: Long, cacheHeader: String?) {
        val host = runCatching { URI(url).host }.getOrNull() ?: return
        if (host.endsWith("mangadex.org")) return
        runCatching {
            val cached = cacheHeader?.startsWith("HIT", true) == true
            val json = """{"url":${jsonStr(url)},"success":$success,"cached":$cached,"bytes":$bytes,"duration":$duration}"""
            http.post(
                "https://api.mangadex.network/report",
                mapOf("User-Agent" to BangumiClientUserAgent(), "Content-Type" to "application/json"),
                json.toByteArray(),
                "application/json",
                policy,
            )
        }
    }

    private suspend fun apiGet(url: String): String {
        apiLimiter.acquire()
        val started = System.currentTimeMillis()
        val resp = http.get(url, apiHeaders(), policy)
        logger?.logCatalogRequest("mangadex", "api.mangadex.org", URI(url).path, resp.code, System.currentTimeMillis() - started, 0, if (resp.code in 200..299) null else "HTTP ${resp.code}")
        if (resp.code == 403) error("MangaDex 403，已停止重试")
        if (resp.code == 429) {
            delay(2500)
            error("MangaDex 429")
        }
        if (resp.code !in 200..299) error("MangaDex HTTP ${resp.code}")
        return resp.bytes.decodeToString()
    }

    private fun apiHeaders() = mapOf(
        "User-Agent" to "scarletia/ScarletiaFolio/1.0 (Android) (https://app.example.com)",
        "Accept" to "application/json",
    )

    private suspend fun throttleAtHome() {
        val now = System.currentTimeMillis()
        synchronized(atHomeTimes) {
            while (atHomeTimes.isNotEmpty() && now - atHomeTimes.first() > 60_000) atHomeTimes.removeFirst()
            if (atHomeTimes.size >= 40) {
                val wait = 60_000 - (now - atHomeTimes.first())
                if (wait > 0) Thread.sleep(wait.coerceAtMost(5_000))
            }
            atHomeTimes.addLast(System.currentTimeMillis())
        }
    }

    private fun jsonStr(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    companion object {
        fun BangumiClientUserAgent() = "scarletia/ScarletiaFolio/1.0 (Android) (https://app.example.com)"
    }
}

class ChapterUnavailableException(val chapterId: String, val code: Int) : RuntimeException("章节不可用 HTTP $code")
