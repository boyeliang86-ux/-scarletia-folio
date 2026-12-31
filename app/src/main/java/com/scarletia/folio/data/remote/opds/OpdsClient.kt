package com.scarletia.folio.data.remote.opds

import com.scarletia.folio.data.log.UsageLogger
import com.scarletia.folio.data.security.HostPolicy
import com.scarletia.folio.data.security.SafeHttp
import com.scarletia.folio.data.security.UrlSafety

class OpdsClient(
    private val http: SafeHttp,
    private val logger: UsageLogger? = null,
) {
    fun browse(url: String, lanOrigins: Set<String> = emptySet(), extraHeaders: Map<String, String> = emptyMap()): OpdsFeed {
        val policy = HostPolicy(restrictToAllowedHosts = false, lanOrigins = lanOrigins, allowHttpPublic = lanOrigins.isNotEmpty())
        UrlSafety.parseAndCheck(url, policy)
        val started = System.currentTimeMillis()
        val resp = http.get(
            url,
            extraHeaders + mapOf(
                "User-Agent" to "scarletia/ScarletiaFolio/1.0 (Android) (https://app.example.com)",
                "Accept" to "application/atom+xml,application/xml,text/xml,*/*",
            ),
            policy,
        )
        logger?.logSourceParse("OPDS", url, "feed", 0, System.currentTimeMillis() - started, if (resp.code in 200..299) null else "HTTP ${resp.code}")
        if (resp.code == 401) error("需要重新认证")
        if (resp.code !in 200..299) error("OPDS HTTP ${resp.code}")
        return OpdsParser.parse(resp.bytes.decodeToString(), resp.finalUrl)
    }

    fun search(feed: OpdsFeed, query: String, lanOrigins: Set<String> = emptySet()): OpdsFeed {
        val href = feed.searchHref ?: error("该目录不支持搜索")
        val target = if (href.contains("{searchTerms}")) {
            OpdsParser.applySearchTemplate(href, query)
        } else if (feed.searchType?.contains("opensearch", true) == true) {
            val desc = browseRaw(href, lanOrigins)
            val template = OpdsParser.parseOpenSearch(desc) ?: error("无法解析 OpenSearch")
            val abs = UrlSafety.resolveRelative(href, template)
            OpdsParser.applySearchTemplate(abs, query)
        } else {
            href
        }
        return browse(target, lanOrigins)
    }

    private fun browseRaw(url: String, lanOrigins: Set<String>): String {
        val policy = HostPolicy(restrictToAllowedHosts = false, lanOrigins = lanOrigins)
        val resp = http.get(url, mapOf("User-Agent" to "scarletia/ScarletiaFolio/1.0 (Android)"), policy)
        return resp.bytes.decodeToString()
    }
}
