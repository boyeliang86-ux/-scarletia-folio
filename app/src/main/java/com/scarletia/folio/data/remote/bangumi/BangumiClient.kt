package com.scarletia.folio.data.remote.bangumi

import com.scarletia.folio.data.log.UsageLogger
import com.scarletia.folio.data.remote.http.RateLimiter
import com.scarletia.folio.data.security.HostPolicy
import com.scarletia.folio.data.security.SafeHttp
import com.scarletia.folio.domain.model.CatalogHit
import com.scarletia.folio.domain.model.VolumeInfo
import com.scarletia.folio.domain.model.WorkDetail
import com.scarletia.folio.domain.model.WorkType
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class BangumiClient(
    private val http: SafeHttp,
    private val logger: UsageLogger? = null,
) {
    private val limiter = RateLimiter(permitsPerSecond = 2.0, minIntervalMs = 500)
    private val inflight = Mutex()
    private val policy = HostPolicy(restrictToAllowedHosts = false)

    suspend fun search(keyword: String, type: WorkType?, offset: Int = 0): List<CatalogHit> {
        val bodies = when (type) {
            WorkType.LIGHT_NOVEL, WorkType.NOVEL -> listOf(BangumiParser.lightNovelSearchBody(keyword), BangumiParser.novelSearchBody(keyword))
            WorkType.MANGA -> listOf(BangumiParser.mangaSearchBody(keyword), BangumiParser.mangaTagSearchBody(keyword))
            else -> listOf(
                BangumiParser.lightNovelSearchBody(keyword),
                BangumiParser.mangaSearchBody(keyword),
            )
        }
        val merged = LinkedHashMap<String, CatalogHit>()
        for (body in bodies) {
            val page = postSearch(body, offset)
            page.items.forEach { merged.putIfAbsent(it.remoteId, it) }
        }
        return merged.values.toList()
    }

    suspend fun detail(id: String): CatalogHit {
        val body = get("/v0/subjects/$id")
        val obj = kotlinx.serialization.json.Json.parseToJsonElement(body)
        return BangumiParser.parseSubjectHit(obj as kotlinx.serialization.json.JsonObject)
            ?: error("无法解析 Bangumi 条目")
    }

    suspend fun tankobon(id: String, workId: String): List<VolumeInfo> {
        val body = get("/v0/subjects/$id/subjects")
        return BangumiParser.parseRelatedTankobon(body, workId)
    }

    suspend fun volumeDetail(volId: String) = BangumiParser.parseVolumeDetail(get("/v0/subjects/$volId"))

    suspend fun loadDetail(id: String): WorkDetail {
        val hit = detail(id)
        val volumes = tankobon(id, hit.id)
        return WorkDetail(hit = hit, volumeCount = volumes.size, volumes = volumes)
    }

    private suspend fun postSearch(body: String, offset: Int): com.scarletia.folio.data.remote.bangumi.BangumiSearchPage {
        limiter.acquire()
        val started = System.currentTimeMillis()
        var lastError: Exception? = null
        repeat(3) { attempt ->
            try {
                val resp = http.post(
                    url = "https://api.bgm.tv/v0/search/subjects?limit=20&offset=$offset",
                    headers = headers(),
                    body = body.toByteArray(),
                    contentType = "application/json",
                    policy = policy,
                )
                logger?.logCatalogRequest("bangumi", "api.bgm.tv", "/v0/search/subjects", resp.code, System.currentTimeMillis() - started, 0, if (resp.code in 200..299) null else "HTTP ${resp.code}")
                if (resp.code == 429) {
                    delay(1000L * (attempt + 1))
                    return@repeat
                }
                if (resp.code == 403) error("Bangumi 403")
                if (resp.code !in 200..299) error("Bangumi HTTP ${resp.code}")
                return BangumiParser.parseSearch(resp.bytes.decodeToString())
            } catch (e: Exception) {
                lastError = e
                delay(400L * (attempt + 1) * (attempt + 1))
            }
        }
        throw lastError ?: IllegalStateException("Bangumi 搜索失败")
    }

    private suspend fun get(path: String): String {
        limiter.acquire()
        val started = System.currentTimeMillis()
        val resp = http.get("https://api.bgm.tv$path", headers(), policy)
        logger?.logCatalogRequest("bangumi", "api.bgm.tv", path, resp.code, System.currentTimeMillis() - started, 0, if (resp.code in 200..299) null else "HTTP ${resp.code}")
        if (resp.code == 404) error("未找到条目")
        if (resp.code !in 200..299) error("Bangumi HTTP ${resp.code}")
        return resp.bytes.decodeToString()
    }

    private fun headers() = mapOf(
        "User-Agent" to USER_AGENT,
        "Accept" to "application/json",
    )

    companion object {
        const val USER_AGENT = "scarletia/ScarletiaFolio/1.0 (Android) (https://app.example.com)"
    }
}
