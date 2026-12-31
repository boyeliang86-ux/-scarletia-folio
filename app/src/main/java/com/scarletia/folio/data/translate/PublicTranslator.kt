package com.scarletia.folio.data.translate

import com.scarletia.folio.data.security.HostPolicy
import com.scarletia.folio.data.security.SafeHttp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder

class PublicTranslator(private val http: SafeHttp) {
    suspend fun translate(text: String, sourceLang: String, targetLang: String): String {
        val q = URLEncoder.encode(text.take(450), Charsets.UTF_8)
        val pair = "${normalize(sourceLang)}|${normalize(targetLang)}"
        val url = "https://api.mymemory.translated.net/get?q=$q&langpair=$pair"
        val resp = http.get(
            url,
            mapOf("User-Agent" to "scarletia/ScarletiaFolio/1.0 (Android)", "Accept" to "application/json"),
            HostPolicy(),
        )
        if (resp.code !in 200..299) error("公开翻译接口 HTTP ${resp.code}")
        val root = Json.parseToJsonElement(resp.bytes.decodeToString()).jsonObject
        return root["responseData"]?.jsonObject?.get("translatedText")?.jsonPrimitive?.content
            ?: error("公开翻译接口无结果")
    }

    private fun normalize(code: String) = when (code.lowercase()) {
        "zh", "zh-cn" -> "zh-CN"
        "ja", "jp" -> "ja"
        else -> "en"
    }
}
