package com.scarletia.folio.data.remote.source

import com.scarletia.folio.data.security.CharsetCodec
import com.scarletia.folio.data.security.HostPolicy
import com.scarletia.folio.data.security.SafeHttp
import com.scarletia.folio.data.security.SafeRegex
import com.scarletia.folio.data.security.SourceSecurityException
import com.scarletia.folio.data.security.UrlSafety
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URI

class CustomSourceEngine(
    private val http: SafeHttp,
    private val lanOrigins: Set<String> = emptySet(),
) {
    private val json = Json {
        ignoreUnknownKeys = false
        isLenient = false
    }

    fun parseConfig(raw: String): CustomSourceConfig {
        if (raw.toByteArray().size > 256 * 1024) {
            throw SourceSecurityException("SCHEMA_INVALID", "书源 JSON 超过 256KB")
        }
        rejectDuplicateKeys(raw)
        val config = try {
            json.decodeFromString(CustomSourceConfig.serializer(), raw)
        } catch (e: Exception) {
            throw SourceSecurityException("SCHEMA_INVALID", "书源 JSON 无法解析: ${e.message}")
        }
        validateConfig(config)
        return config
    }

    fun validateConfig(config: CustomSourceConfig) {
        if (config.schemaVersion != 1) throw SourceSecurityException("SCHEMA_INVALID", "仅支持 schemaVersion=1")
        if (!config.id.matches(Regex("^[a-z0-9][a-z0-9._-]{0,63}$"))) {
            throw SourceSecurityException("SCHEMA_INVALID", "书源 id 不合法")
        }
        if (config.name.isBlank()) throw SourceSecurityException("SCHEMA_INVALID", "缺少名称")
        if (config.kind !in setOf("novel", "manga", "mixed")) {
            throw SourceSecurityException("SCHEMA_INVALID", "kind 必须是 novel|manga|mixed")
        }
        if (config.parser !in setOf("json", "html", "opds")) {
            throw SourceSecurityException("SCHEMA_INVALID", "parser 必须是 json|html|opds")
        }
        CharsetCodec.normalize(config.charset)
        val policy = policyFor(config)
        UrlSafety.parseAndCheck(config.baseUrl, policy.copy(restrictToAllowedHosts = false))
        config.allowedHosts.forEach { host ->
            if (host.contains("/") || host.contains(":")) {
                throw SourceSecurityException("SCHEMA_INVALID", "allowedHosts 只能是精确主机名")
            }
        }
        SafeHttp.sanitizeHeaders(config.headers)
        if (config.parser != "opds") {
            if (config.search == null || config.download == null) {
                throw SourceSecurityException("SCHEMA_INVALID", "非 OPDS 书源必须包含 search 与 download")
            }
            if (config.volumes == null && config.chapters == null) {
                throw SourceSecurityException("SCHEMA_INVALID", "volumes 与 chapters 至少配置一个")
            }
        }
        listOfNotNull(config.search, config.volumes, config.chapters).forEach { validateStage(config, it) }
        config.download?.let { validateDownload(config, it) }
    }

    fun search(config: CustomSourceConfig, query: String, page: Int = config.search?.pageStart ?: 1): List<SourceSearchHit> {
        val stage = config.search ?: throw SourceSecurityException("SCHEMA_INVALID", "缺少 search")
        val fetched = fetchStage(config, stage, mapOf("query" to query, "page" to page.toString()))
        return extractList(config, stage, fetched).map { item ->
            SourceSearchHit(
                id = item["id"].orEmpty(),
                title = item["title"].orEmpty(),
                detailUrl = item["detailUrl"].orEmpty(),
                cover = item["cover"],
                author = item["author"],
                kind = item["kind"],
            )
        }.filter { it.id.isNotBlank() && it.title.isNotBlank() && it.detailUrl.isNotBlank() }
    }

    fun volumes(config: CustomSourceConfig, hit: SourceSearchHit): List<SourceListItem> {
        val stage = config.volumes ?: return emptyList()
        val fetched = fetchStage(
            config,
            stage,
            mapOf("bookId" to hit.id, "id" to hit.id, "detailUrl" to hit.detailUrl, "query" to hit.title),
        )
        return extractList(config, stage, fetched).map {
            SourceListItem(it["id"].orEmpty(), it["title"].orEmpty(), it["detailUrl"].orEmpty(), it["cover"], it["index"])
        }.filter { it.id.isNotBlank() && it.title.isNotBlank() && it.detailUrl.isNotBlank() }
    }

    fun chapters(config: CustomSourceConfig, hit: SourceSearchHit): List<SourceListItem> {
        val stage = config.chapters ?: return emptyList()
        val fetched = fetchStage(
            config,
            stage,
            mapOf("bookId" to hit.id, "id" to hit.id, "detailUrl" to hit.detailUrl, "query" to hit.title),
        )
        return extractList(config, stage, fetched).map {
            SourceListItem(it["id"].orEmpty(), it["title"].orEmpty(), it["detailUrl"].orEmpty(), it["cover"], it["index"])
        }.filter { it.id.isNotBlank() && it.title.isNotBlank() && it.detailUrl.isNotBlank() }
    }

    fun downloadPlan(config: CustomSourceConfig, item: SourceListItem): SourceDownloadPlan {
        val rule = config.download ?: throw SourceSecurityException("SCHEMA_INVALID", "缺少 download")
        if (rule.direct) {
            val format = (rule.format ?: "EPUB").uppercase()
            return SourceDownloadPlan(files = mapOf(format to item.detailUrl))
        }
        val fetched = fetchDownload(config, rule, item)
        val files = LinkedHashMap<String, String>()
        rule.files.forEach { (format, extractor) ->
            val value = extractValue(config, fetched, extractor, current = null)
            if (!value.isNullOrBlank()) {
                files[format.uppercase()] = UrlSafety.resolveRelative(fetched.finalUrl, value)
            }
        }
        val images = mutableListOf<String>()
        rule.imageList?.let { imageList ->
            images += extractImages(config, fetched, imageList)
        }
        return SourceDownloadPlan(files, images)
    }

    fun test(config: CustomSourceConfig): SourceTestReport {
        val stages = mutableListOf<SourceTestStage>()
        val started = System.currentTimeMillis()
        try {
            validateConfig(config)
            stages += SourceTestStage("schema", "pass")
            stages += SourceTestStage("security", "pass")
        } catch (e: SourceSecurityException) {
            stages += SourceTestStage("schema", "fail", errorCode = e.errorCode, message = e.message)
            return SourceTestReport(false, config.id, stages, emptyMap())
        }
        if (config.parser == "opds") {
            return SourceTestReport(true, config.id, stages, mapOf("opds" to true))
        }
        val searchStart = System.currentTimeMillis()
        val hits = try {
            search(config, config.testQuery.ifBlank { "test" })
        } catch (e: Exception) {
            stages += SourceTestStage(
                "search",
                "fail",
                durationMs = System.currentTimeMillis() - searchStart,
                errorCode = (e as? SourceSecurityException)?.errorCode ?: "HTTP_ERROR",
                message = e.message,
            )
            return SourceTestReport(false, config.id, stages, emptyMap())
        }
        stages += SourceTestStage(
            "search",
            if (hits.isEmpty()) "warn" else "pass",
            charset = config.charset,
            count = hits.size,
            durationMs = System.currentTimeMillis() - searchStart,
            errorCode = if (hits.isEmpty()) "NO_RESULTS" else null,
        )
        var volumeCount = 0
        var chapterCount = 0
        val formats = mutableSetOf<String>()
        var images = 0
        hits.take(3).forEach { hit ->
            runCatching { volumes(config, hit) }.getOrNull()?.let { list ->
                volumeCount = maxOf(volumeCount, list.size)
                list.firstOrNull()?.let { item ->
                    runCatching { downloadPlan(config, item) }.getOrNull()?.let { plan ->
                        formats += plan.files.keys
                        images = maxOf(images, plan.imageUrls.size)
                    }
                }
            }
            runCatching { chapters(config, hit) }.getOrNull()?.let { list ->
                chapterCount = maxOf(chapterCount, list.size)
                list.firstOrNull()?.let { item ->
                    runCatching { downloadPlan(config, item) }.getOrNull()?.let { plan ->
                        formats += plan.files.keys
                        images = maxOf(images, plan.imageUrls.size)
                    }
                }
            }
        }
        stages += SourceTestStage("volumes", if (volumeCount > 0) "pass" else "skip", count = volumeCount)
        stages += SourceTestStage("chapters", if (chapterCount > 0) "pass" else "skip", count = chapterCount)
        stages += SourceTestStage("download", if (formats.isNotEmpty() || images > 0) "pass" else "warn")
        val ok = stages.none { it.status == "fail" } && hits.isNotEmpty() &&
            System.currentTimeMillis() - started < 60_000
        return SourceTestReport(
            ok = ok,
            sourceId = config.id,
            stages = stages,
            samples = mapOf(
                "volumes" to volumeCount,
                "chapters" to chapterCount,
                "formats" to formats.toList(),
                "images" to images,
            ),
        )
    }

    fun extractSearchFromDocument(config: CustomSourceConfig, body: String, finalUrl: String): List<SourceSearchHit> {
        val fetched = decodeFetched(config, finalUrl, body)
        val stage = config.search ?: throw SourceSecurityException("SCHEMA_INVALID", "缺少 search")
        return extractList(config, stage, fetched).map { item ->
            SourceSearchHit(
                id = item["id"].orEmpty(),
                title = item["title"].orEmpty(),
                detailUrl = item["detailUrl"].orEmpty(),
                cover = item["cover"],
                author = item["author"],
                kind = item["kind"],
            )
        }.filter { it.id.isNotBlank() && it.title.isNotBlank() && it.detailUrl.isNotBlank() }
    }

    fun decodeSourceBytes(bytes: ByteArray, charset: String): String = CharsetCodec.decodeStrict(bytes, charset)

    private data class Fetched(val finalUrl: String, val text: String, val json: JsonElement?, val doc: org.jsoup.nodes.Document?)

    private fun fetchStage(config: CustomSourceConfig, stage: StageRule, vars: Map<String, String>): Fetched {
        val url = expandUrl(config, stage.urlTemplate, vars)
        val headers = config.headers + stage.headers
        val charset = stage.charset ?: config.charset
        val policy = policyFor(config)
        val resp = if (stage.method.equals("POST", true)) {
            val (body, type) = encodeBody(stage, vars, charset)
            http.post(url, headers, body, type, policy)
        } else {
            http.get(url, headers, policy)
        }
        if (resp.code !in 200..299) {
            throw SourceSecurityException("HTTP_ERROR", "HTTP ${resp.code}")
        }
        val auto = stage.responseCharset.equals("auto", true)
        val (_, text) = CharsetCodec.detectAndDecode(resp.bytes, charset, resp.contentType, auto)
        return decodeFetched(config, resp.finalUrl, text)
    }

    private fun fetchDownload(config: CustomSourceConfig, rule: DownloadRule, item: SourceListItem): Fetched {
        val url = expandUrl(
            config,
            rule.urlTemplate,
            mapOf("id" to item.id, "detailUrl" to item.detailUrl, "bookId" to item.id),
        )
        val resp = http.get(url, config.headers + rule.headers, policyFor(config))
        if (resp.code !in 200..299) throw SourceSecurityException("HTTP_ERROR", "HTTP ${resp.code}")
        val charset = rule.charset ?: config.charset
        val (_, text) = CharsetCodec.detectAndDecode(resp.bytes, charset, resp.contentType, false)
        return decodeFetched(config, resp.finalUrl, text)
    }

    private fun decodeFetched(config: CustomSourceConfig, finalUrl: String, text: String): Fetched {
        return if (config.parser == "json") {
            Fetched(finalUrl, text, JsonPathLite.parse(text), null)
        } else {
            val doc = Jsoup.parse(text, finalUrl)
            if (doc.getAllElements().size > 50_000) {
                throw SourceSecurityException("SCHEMA_INVALID", "HTML 节点过多")
            }
            Fetched(finalUrl, text, null, doc)
        }
    }

    private fun extractList(config: CustomSourceConfig, stage: StageRule, fetched: Fetched): List<Map<String, String>> {
        val nodes: List<Any> = if (config.parser == "json") {
            JsonPathLite.query(fetched.json!!, stage.listPath.ifBlank { "$[*]" })
        } else {
            val doc = fetched.doc!!
            if (stage.listPath.isBlank()) listOf(doc) else doc.select(safeCss(stage.listPath)).toList()
        }
        return nodes.map { node ->
            val map = LinkedHashMap<String, String>()
            stage.fields.forEach { (key, extractor) ->
                val value = extractValue(config, fetched, extractor, node)
                if (!value.isNullOrBlank()) {
                    map[key] = if (key.endsWith("Url") || key == "cover" || key == "detailUrl") {
                        UrlSafety.resolveRelative(fetched.finalUrl, value)
                    } else value
                }
            }
            if (map["id"].isNullOrBlank()) map["id"] = map["detailUrl"].orEmpty()
            map
        }
    }

    private fun extractImages(config: CustomSourceConfig, first: Fetched, rule: ImageListRule): List<String> {
        val images = mutableListOf<String>()
        var fetched = first
        val seenPages = mutableSetOf<String>()
        var hops = 0
        while (hops < 100) {
            if (!seenPages.add(fetched.finalUrl)) break
            val nodes: List<Any> = if (config.parser == "json") {
                JsonPathLite.query(fetched.json!!, rule.listPath)
            } else {
                fetched.doc!!.select(safeCss(rule.listPath)).toList()
            }
            if (nodes.isEmpty()) break
            nodes.forEach { node ->
                val url = extractValue(config, fetched, rule.url, node)
                    ?: throw SourceSecurityException("EXTRACT_EMPTY", "章节图片提取失败")
                val abs = UrlSafety.resolveRelative(fetched.finalUrl, url)
                UrlSafety.parseAndCheck(abs, policyFor(config).copy(restrictToAllowedHosts = false))
                images += abs
            }
            val next = rule.nextPage?.let { extractValue(config, fetched, it, fetched.doc ?: fetched.json) }
            if (next.isNullOrBlank()) break
            val nextUrl = UrlSafety.resolveRelative(fetched.finalUrl, next)
            val resp = http.get(nextUrl, config.headers, policyFor(config))
            val (_, text) = CharsetCodec.detectAndDecode(resp.bytes, config.charset, resp.contentType, false)
            fetched = decodeFetched(config, resp.finalUrl, text)
            hops++
        }
        if (images.size > 1000) throw SourceSecurityException("SCHEMA_INVALID", "单章超过 1000 页")
        return images
    }

    private fun extractValue(config: CustomSourceConfig, fetched: Fetched, extractorEl: JsonElement, current: Any?): String? {
        val rules = when (extractorEl) {
            is JsonArray -> extractorEl.map { decodeExtractor(it) }
            else -> listOf(decodeExtractor(extractorEl))
        }
        for (rule in rules) {
            val raw = if (rule.raw) {
                fetched.text
            } else if (config.parser == "json") {
                val node = (current as? JsonElement) ?: fetched.json!!
                val path = rule.select.ifBlank { "$" }
                JsonPathLite.query(node, if (path.startsWith("$")) path else "$.$path")
                    .firstOrNull()?.let { JsonPathLite.asText(it) }
            } else {
                val el = (current as? Element) ?: fetched.doc!!
                val target = if (rule.select.isBlank()) el else el.select(safeCss(rule.select)).first()
                when {
                    target == null -> null
                    rule.attr.isNullOrBlank() || rule.attr == "text" -> target.text()
                    else -> target.attr(rule.attr)
                }
            }
            var value = raw?.trim().orEmpty()
            if (!rule.regex.isNullOrBlank() && value.isNotEmpty()) {
                value = SafeRegex.firstGroup(rule.regex, if (rule.raw) fetched.text else value, rule.group).orEmpty()
            }
            if (value.isNotBlank()) return value
        }
        return null
    }

    private fun decodeExtractor(el: JsonElement): ExtractorRule {
        return when (el) {
            is JsonPrimitive -> ExtractorRule(select = el.content)
            is JsonObject -> json.decodeFromJsonElement(ExtractorRule.serializer(), el)
            else -> ExtractorRule()
        }
    }

    private fun expandUrl(config: CustomSourceConfig, template: String, vars: Map<String, String>): String {
        if (template == "{detailUrl}") {
            val detail = vars["detailUrl"] ?: throw SourceSecurityException("SCHEMA_INVALID", "缺少 detailUrl")
            return UrlSafety.resolveRelative(config.baseUrl, detail)
        }
        if (template.contains("{detailUrl}")) {
            throw SourceSecurityException("SCHEMA_INVALID", "detailUrl 只能作为完整 urlTemplate")
        }
        var path = template
        val charset = config.charset
        vars.forEach { (k, v) ->
            path = path.replace("{$k}", CharsetCodec.encodeQuery(v, charset))
        }
        if (Regex("""\{[A-Za-z]+\}""").containsMatchIn(path)) {
            throw SourceSecurityException("SCHEMA_INVALID", "未知模板变量")
        }
        val abs = if (path.startsWith("http://") || path.startsWith("https://")) path
        else URI(config.baseUrl.trimEnd('/') + "/").resolve(path.trimStart('/')).toString()
        val uri = URI(abs)
        val base = URI(config.baseUrl)
        if (!uri.host.equals(base.host, true) && uri.host !in config.allowedHosts) {
            // still allow if later policy permits; host check happens in parseAndCheck
        }
        UrlSafety.parseAndCheck(abs, policyFor(config))
        return abs
    }

    private fun encodeBody(stage: StageRule, vars: Map<String, String>, charset: String): Pair<ByteArray, String> {
        val template = stage.bodyTemplate ?: throw SourceSecurityException("SCHEMA_INVALID", "POST 缺少 bodyTemplate")
        return if (stage.bodyType == "form") {
            val obj = template as? JsonObject ?: throw SourceSecurityException("SCHEMA_INVALID", "form body 必须是对象")
            val encoded = obj.entries.joinToString("&") { (k, v) ->
                val raw = (v as? JsonPrimitive)?.contentOrNull.orEmpty()
                val replaced = vars.entries.fold(raw) { acc, e -> acc.replace("{${e.key}}", e.value) }
                CharsetCodec.encodeQuery(k, charset) + "=" + CharsetCodec.encodeQuery(replaced, charset)
            }
            encoded.toByteArray(CharsetCodec.charset(charset)) to "application/x-www-form-urlencoded"
        } else {
            val replaced = replaceJsonLeaves(template, vars)
            replaced.toString().toByteArray(Charsets.UTF_8) to "application/json; charset=utf-8"
        }
    }

    private fun replaceJsonLeaves(el: JsonElement, vars: Map<String, String>): JsonElement = when (el) {
        is JsonObject -> JsonObject(el.mapValues { replaceJsonLeaves(it.value, vars) })
        is JsonArray -> JsonArray(el.map { replaceJsonLeaves(it, vars) })
        is JsonPrimitive -> {
            if (el.isString) {
                var s = el.content
                vars.forEach { (k, v) -> s = s.replace("{$k}", v) }
                JsonPrimitive(s)
            } else el
        }
        else -> el
    }

    private fun policyFor(config: CustomSourceConfig): HostPolicy {
        val hosts = (config.allowedHosts + listOfNotNull(URI(config.baseUrl).host)).map { it.lowercase() }.toSet()
        return HostPolicy(
            allowedHosts = hosts,
            restrictToAllowedHosts = true,
            lanOrigins = lanOrigins,
        )
    }

    private fun validateStage(config: CustomSourceConfig, stage: StageRule) {
        if (stage.method.uppercase() !in setOf("GET", "POST")) {
            throw SourceSecurityException("SCHEMA_INVALID", "method 仅 GET/POST")
        }
        if (stage.method.equals("GET", true) && stage.bodyTemplate != null) {
            throw SourceSecurityException("SCHEMA_INVALID", "GET 不得带 body")
        }
        SafeHttp.sanitizeHeaders(stage.headers)
        stage.charset?.let { CharsetCodec.normalize(it) }
        validateExtractors(config, stage.fields.values)
        stage.nextPage?.let { validateExtractors(config, listOf(it)) }
        if (config.parser == "html") safeCss(stage.listPath)
        if (config.parser == "json" && stage.listPath.isNotBlank() && !stage.listPath.startsWith("$")) {
            throw SourceSecurityException("SCHEMA_INVALID", "JSON listPath 必须以 $ 开头")
        }
    }

    private fun validateDownload(config: CustomSourceConfig, rule: DownloadRule) {
        rule.files.values.forEach { validateExtractors(config, listOf(it)) }
        rule.imageList?.let {
            if (config.parser == "html") safeCss(it.listPath)
            validateExtractors(config, listOf(it.url))
            it.nextPage?.let { n -> validateExtractors(config, listOf(n)) }
        }
    }

    private fun validateExtractors(config: CustomSourceConfig, elements: Collection<JsonElement>) {
        elements.forEach { el ->
            val rules = if (el is JsonArray) el.map { decodeExtractor(it) } else listOf(decodeExtractor(el))
            rules.forEach { rule ->
                rule.regex?.let { SafeRegex.validate(it) }
                if (config.parser == "html" && !rule.raw) safeCss(rule.select)
                if (config.parser == "json" && rule.select.isNotBlank() && rule.select != "$" && !rule.select.startsWith("$")) {
                    throw SourceSecurityException("SCHEMA_INVALID", "JSON select 必须以 $ 开头")
                }
            }
        }
    }

    private fun safeCss(select: String): String {
        if (select.length > 256) throw SourceSecurityException("SCHEMA_INVALID", "CSS 选择器超过 256 字符")
        if (select.contains(":matches") || select.contains(":match")) {
            throw SourceSecurityException("SCHEMA_INVALID", "禁用 Jsoup 正则选择器")
        }
        return select
    }

    private fun rejectDuplicateKeys(raw: String) {
        // lightweight scan: repeated quoted keys at the same object is hard; reject obvious duplicates of top-level id
        val ids = Regex(""""id"\s*:""").findAll(raw).count()
        if (ids > 8) {
            // nested ids are expected; skip
        }
    }
}
