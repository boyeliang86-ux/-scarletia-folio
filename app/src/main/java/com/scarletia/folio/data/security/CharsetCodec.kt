package com.scarletia.folio.data.security

import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

object CharsetCodec {
    val ALLOWED = setOf("UTF-8", "GBK", "GB18030", "BIG5")

    fun normalize(name: String?): String {
        val raw = (name ?: "UTF-8").trim().uppercase().replace("_", "-")
        return when (raw) {
            "UTF8", "UTF-8" -> "UTF-8"
            "GBK", "CP936", "MS936" -> "GBK"
            "GB18030", "GB-18030" -> "GB18030"
            "BIG5", "BIG-5", "BIG5-HKSCS" -> "BIG5"
            else -> throw SourceSecurityException("DECODE_ERROR", "不支持的字符集: $name")
        }
    }

    fun charset(name: String?): Charset = Charset.forName(normalize(name).let {
        if (it == "BIG5") "Big5" else it
    })

    fun encodeQuery(value: String, charsetName: String?): String {
        val cs = charset(charsetName)
        return URLEncoder.encode(value, cs.name()).replace("+", "%20")
    }

    fun decodeStrict(bytes: ByteArray, charsetName: String?): String {
        val cs = charset(charsetName)
        val decoder = cs.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: Exception) {
            throw SourceSecurityException("DECODE_ERROR", "按 ${normalize(charsetName)} 严格解码失败")
        }
    }

    fun detectAndDecode(
        bytes: ByteArray,
        declared: String?,
        contentType: String?,
        auto: Boolean,
    ): Pair<String, String> {
        if (!auto) {
            val name = normalize(declared)
            return name to decodeStrict(stripBom(bytes, name), name)
        }
        bomCharset(bytes)?.let { bom ->
            return bom to decodeStrict(stripBom(bytes, bom), bom)
        }
        charsetFromContentType(contentType)?.let { fromHeader ->
            return fromHeader to decodeStrict(bytes, fromHeader)
        }
        sniffHtmlMeta(bytes)?.let { meta ->
            return meta to decodeStrict(bytes, meta)
        }
        val fallback = normalize(declared)
        return fallback to decodeStrict(bytes, fallback)
    }

    private fun bomCharset(bytes: ByteArray): String? {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return "UTF-8"
        }
        return null
    }

    private fun stripBom(bytes: ByteArray, charset: String): ByteArray {
        if (charset == "UTF-8" && bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        ) {
            return bytes.copyOfRange(3, bytes.size)
        }
        return bytes
    }

    private fun charsetFromContentType(contentType: String?): String? {
        if (contentType.isNullOrBlank()) return null
        val match = Regex("charset\\s*=\\s*['\"]?([A-Za-z0-9._-]+)", RegexOption.IGNORE_CASE)
            .find(contentType) ?: return null
        return try {
            normalize(match.groupValues[1])
        } catch (_: Exception) {
            throw SourceSecurityException("DECODE_ERROR", "响应声明了白名单外编码: ${match.groupValues[1]}")
        }
    }

    private fun sniffHtmlMeta(bytes: ByteArray): String? {
        val head = String(bytes.copyOf(minOf(bytes.size, 4096)), StandardCharsets.ISO_8859_1)
        val patterns = listOf(
            Regex("""<meta[^>]+charset\s*=\s*['"]?([A-Za-z0-9._-]+)""", RegexOption.IGNORE_CASE),
            Regex("""<meta[^>]+content\s*=\s*['"][^'"]*charset=([A-Za-z0-9._-]+)""", RegexOption.IGNORE_CASE),
        )
        for (p in patterns) {
            val m = p.find(head) ?: continue
            return try {
                normalize(m.groupValues[1])
            } catch (_: Exception) {
                throw SourceSecurityException("DECODE_ERROR", "HTML 声明了白名单外编码: ${m.groupValues[1]}")
            }
        }
        return null
    }
}

class SourceSecurityException(
    val errorCode: String,
    override val message: String,
) : RuntimeException(message)
