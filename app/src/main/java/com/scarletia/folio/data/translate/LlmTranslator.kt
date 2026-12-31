package com.scarletia.folio.data.translate

import com.scarletia.folio.data.security.HostPolicy
import com.scarletia.folio.data.security.SafeHttp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

class LlmTranslator(
    private val http: SafeHttp,
    private val baseUrl: () -> String,
    private val apiKey: () -> String,
    private val model: () -> String,
) {
    suspend fun translate(text: String, sourceLang: String, targetLang: String): String {
        val key = apiKey()
        if (key.isBlank()) error("未配置 LLM API Key")
        val payload = buildJsonObject {
            put("model", model())
            put("temperature", 0.2)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", SYSTEM_PROMPT)
                })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", "将以下${sourceLang}文本翻译成${targetLang}，只输出译文：\n$text")
                })
            })
        }
        val url = baseUrl().trimEnd('/') + "/chat/completions"
        val resp = postWithAuth(url, payload.toString(), key)
        if (resp.code !in 200..299) error("LLM HTTP ${resp.code}")
        return parseContent(resp.bytes.decodeToString())
    }

    suspend fun translateBubbles(bubbles: List<String>, sourceLang: String, targetLang: String): List<String> {
        val key = apiKey()
        if (key.isBlank()) error("未配置 LLM API Key")
        val joined = bubbles.mapIndexed { i, t -> """{"i":$i,"t":${JsonPrimitive(t)}}""" }.joinToString(",", "[", "]")
        val payload = buildJsonObject {
            put("model", model())
            put("temperature", 0.2)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", SYSTEM_PROMPT + " 输入为 JSON 数组，输出同样长度的 JSON 字符串数组。")
                })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", "把漫画气泡从${sourceLang}译成${targetLang}：$joined")
                })
            })
        }
        val url = baseUrl().trimEnd('/') + "/chat/completions"
        val resp = postWithAuth(url, payload.toString(), key)
        if (resp.code !in 200..299) error("LLM HTTP ${resp.code}")
        val content = parseContent(resp.bytes.decodeToString())
        val arr = runCatching { Json.parseToJsonElement(content) as JsonArray }.getOrNull()
        return if (arr != null && arr.size == bubbles.size) {
            arr.map { it.jsonPrimitive.content }
        } else {
            bubbles.map { translate(it, sourceLang, targetLang) }
        }
    }

    private fun parseContent(body: String): String {
        val root = Json.parseToJsonElement(body).jsonObject
        return root["choices"]!!.jsonArray[0].jsonObject["message"]!!.jsonObject["content"]!!.jsonPrimitive.content.trim()
    }

    private fun postWithAuth(url: String, json: String, key: String) = http.client.newCall(
        okhttp3.Request.Builder()
            .url(url)
            .header("User-Agent", "scarletia/ScarletiaFolio/1.0 (Android)")
            .header("Authorization", "Bearer $key")
            .header("Content-Type", "application/json")
            .post(json.toRequestBody("application/json".toMediaType()))
            .build(),
    ).execute().use { resp ->
        com.scarletia.folio.data.security.SafeResponse(
            code = resp.code,
            finalUrl = resp.request.url.toString(),
            headers = emptyMap(),
            bytes = resp.body?.bytes() ?: ByteArray(0),
            contentType = resp.header("Content-Type"),
        )
    }

    companion object {
        const val SYSTEM_PROMPT =
            "你是轻小说与漫画译者。保留人名、招式、语气词的二次元语境，译文简洁自然，适合竖排气泡。不要解释，不要添加注释。"
    }
}
