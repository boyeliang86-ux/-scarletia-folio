package com.scarletia.folio.data.security

import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.net.InetAddress
import java.net.Proxy
import java.net.URI
import java.util.concurrent.TimeUnit

data class SafeResponse(
    val code: Int,
    val finalUrl: String,
    val headers: Map<String, String>,
    val bytes: ByteArray,
    val contentType: String?,
) {
    fun text(charset: String?): String = CharsetCodec.decodeStrict(bytes, charset ?: "UTF-8")
}

class SafeDns(private val policyProvider: () -> HostPolicy) : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val policy = policyProvider()
        val addresses = UrlSafety.resolveAll(hostname)
        val lanAllowed = policy.lanOrigins.any { origin ->
            origin.contains("://$hostname", ignoreCase = true) ||
                origin.contains("://$hostname:", ignoreCase = true)
        }
        addresses.forEach { UrlSafety.checkAddress(it, policy, lanAllowed || policy.allowLoopback) }
        return addresses
    }
}

class SafeHttp(
    private val defaultPolicy: HostPolicy = HostPolicy(),
    connectTimeoutSec: Long = 10,
    readTimeoutSec: Long = 30,
) {
    @Volatile
    var policy: HostPolicy = defaultPolicy

    val client: OkHttpClient = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .followRedirects(false)
        .followSslRedirects(false)
        .dns(SafeDns { policy })
        .connectTimeout(connectTimeoutSec, TimeUnit.SECONDS)
        .readTimeout(readTimeoutSec, TimeUnit.SECONDS)
        .writeTimeout(readTimeoutSec, TimeUnit.SECONDS)
        .build()

    fun get(
        url: String,
        headers: Map<String, String> = emptyMap(),
        policy: HostPolicy = this.policy,
        maxBytes: Int = 5 * 1024 * 1024,
        methodHeadForbidden: Boolean = true,
    ): SafeResponse = execute("GET", url, headers, null, null, policy, maxBytes)

    fun post(
        url: String,
        headers: Map<String, String> = emptyMap(),
        body: ByteArray,
        contentType: String,
        policy: HostPolicy = this.policy,
        maxBytes: Int = 5 * 1024 * 1024,
    ): SafeResponse = execute("POST", url, headers, body, contentType, policy, maxBytes)

    fun execute(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: ByteArray?,
        contentType: String?,
        policy: HostPolicy,
        maxBytes: Int,
    ): SafeResponse {
        this.policy = policy
        var currentMethod = method.uppercase()
        var currentUrl = url
        var currentBody = body
        var currentHeaders = sanitizeHeaders(headers)
        var hops = 0
        var originHost = UrlSafety.parseAndCheck(currentUrl, policy).host
        while (true) {
            val uri = UrlSafety.parseAndCheck(currentUrl, policy)
            val builder = Request.Builder().url(uri.toString())
            currentHeaders.forEach { (k, v) -> builder.header(k, v) }
            when (currentMethod) {
                "GET" -> builder.get()
                "POST" -> {
                    val mt = (contentType ?: "application/octet-stream").toMediaType()
                    builder.post((currentBody ?: ByteArray(0)).toRequestBody(mt))
                }
                else -> throw SourceSecurityException("SCHEMA_INVALID", "仅支持 GET/POST")
            }
            client.newCall(builder.build()).execute().use { resp ->
                if (resp.code in listOf(301, 302, 303, 307, 308)) {
                    hops++
                    if (hops > 5) throw SourceSecurityException("HTTP_ERROR", "重定向超过 5 次")
                    val location = resp.header("Location")
                        ?: throw SourceSecurityException("HTTP_ERROR", "重定向缺少 Location")
                    val next = uri.resolve(location)
                    if (uri.scheme == "https" && next.scheme == "http") {
                        throw SourceSecurityException("UNSAFE_URL", "禁止 HTTPS 降级到 HTTP")
                    }
                    val nextPolicy = policy
                    UrlSafety.parseAndCheck(next.toString(), nextPolicy)
                    val cross = !next.host.equals(originHost, true) ||
                        next.scheme != uri.scheme ||
                        effectivePort(next) != effectivePort(uri)
                    if (cross) {
                        currentHeaders = currentHeaders.filterKeys {
                            it.equals("User-Agent", true) || it.equals("Accept", true)
                        }
                    }
                    if (resp.code == 303 || ((resp.code == 301 || resp.code == 302) && currentMethod == "POST")) {
                        currentMethod = "GET"
                        currentBody = null
                    } else if ((resp.code == 307 || resp.code == 308) && cross && currentMethod == "POST") {
                        throw SourceSecurityException("UNSAFE_URL", "跨域拒绝转发 POST 请求体")
                    }
                    currentUrl = next.toString()
                    originHost = next.host
                    return@use
                }
                val bytes = readLimited(resp, maxBytes)
                val headerMap = resp.headers.names().associateWith { resp.header(it).orEmpty() }
                return SafeResponse(
                    code = resp.code,
                    finalUrl = resp.request.url.toString(),
                    headers = headerMap,
                    bytes = bytes,
                    contentType = resp.header("Content-Type"),
                )
            }
        }
    }

    fun downloadTo(
        url: String,
        headers: Map<String, String>,
        policy: HostPolicy,
        rangeStart: Long,
        ifRange: String?,
        sink: (ByteArray, Int) -> Unit,
        onMeta: (code: Int, contentRange: String?, contentLength: Long, etag: String?, lastModified: String?) -> Boolean,
        maxBytes: Long = 500L * 1024 * 1024,
    ): Int {
        this.policy = policy
        var currentUrl = url
        var hops = 0
        var currentHeaders = sanitizeHeaders(headers).toMutableMap()
        if (rangeStart > 0) {
            currentHeaders["Range"] = "bytes=$rangeStart-"
            if (!ifRange.isNullOrBlank()) currentHeaders["If-Range"] = ifRange
        }
        while (true) {
            val uri = UrlSafety.parseAndCheck(currentUrl, policy)
            val builder = Request.Builder().url(uri.toString()).get()
            currentHeaders.forEach { (k, v) -> builder.header(k, v) }
            client.newCall(builder.build()).execute().use { resp ->
                if (resp.code in listOf(301, 302, 303, 307, 308)) {
                    hops++
                    if (hops > 5) throw SourceSecurityException("HTTP_ERROR", "重定向超过 5 次")
                    val location = resp.header("Location")
                        ?: throw SourceSecurityException("HTTP_ERROR", "重定向缺少 Location")
                    val next = uri.resolve(location)
                    if (uri.scheme == "https" && next.scheme == "http") {
                        throw SourceSecurityException("UNSAFE_URL", "禁止 HTTPS 降级到 HTTP")
                    }
                    UrlSafety.parseAndCheck(next.toString(), policy)
                    currentUrl = next.toString()
                    return@use
                }
                val length = resp.body?.contentLength() ?: -1L
                val proceed = onMeta(
                    resp.code,
                    resp.header("Content-Range"),
                    length,
                    resp.header("ETag"),
                    resp.header("Last-Modified"),
                )
                if (!proceed) return resp.code
                val body = resp.body ?: return resp.code
                val buf = ByteArray(16 * 1024)
                var total = 0L
                body.byteStream().use { input ->
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > maxBytes) {
                            throw SourceSecurityException("HTTP_ERROR", "文件超过 500MB")
                        }
                        sink(buf, n)
                    }
                }
                return resp.code
            }
        }
    }

    private fun readLimited(resp: Response, maxBytes: Int): ByteArray {
        val declared = resp.body?.contentLength() ?: -1L
        if (declared > maxBytes) {
            throw SourceSecurityException("HTTP_ERROR", "响应超过大小上限")
        }
        val body = resp.body ?: return ByteArray(0)
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        body.byteStream().use { input ->
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                total += n
                if (total > maxBytes) throw SourceSecurityException("HTTP_ERROR", "响应超过大小上限")
                out.write(buf, 0, n)
            }
        }
        return out.toByteArray()
    }

    companion object {
        private val FORBIDDEN = setOf(
            "host", "content-length", "transfer-encoding", "connection", "via",
        )

        fun sanitizeHeaders(headers: Map<String, String>): Map<String, String> {
            if (headers.size > 20) throw SourceSecurityException("SCHEMA_INVALID", "请求头过多")
            val out = LinkedHashMap<String, String>()
            headers.forEach { (k, v) ->
                val key = k.trim()
                if (key.isEmpty()) return@forEach
                val lower = key.lowercase()
                if (lower in FORBIDDEN || lower.startsWith("proxy-")) {
                    throw SourceSecurityException("SCHEMA_INVALID", "禁止请求头 $key")
                }
                if (key.contains('\r') || key.contains('\n') || v.contains('\r') || v.contains('\n')) {
                    throw SourceSecurityException("SCHEMA_INVALID", "请求头含换行")
                }
                if (v.length > 2048) throw SourceSecurityException("SCHEMA_INVALID", "请求头过长")
                out[key] = v
            }
            return out
        }

        private fun effectivePort(uri: URI): Int =
            if (uri.port == -1) UrlSafety.defaultPort(uri.scheme) else uri.port
    }
}
