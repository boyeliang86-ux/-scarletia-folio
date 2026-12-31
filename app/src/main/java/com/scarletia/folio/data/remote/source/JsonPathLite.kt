package com.scarletia.folio.data.remote.source

import com.scarletia.folio.data.security.SourceSecurityException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

object JsonPathLite {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(text: String): JsonElement = json.parseToJsonElement(text)

    fun query(root: JsonElement, path: String): List<JsonElement> {
        if (path.isBlank() || path == "$" || path == "@") return listOf(root)
        if (!path.startsWith("$")) {
            throw SourceSecurityException("SCHEMA_INVALID", "JSONPath 必须以 $ 开头")
        }
        if (path.contains("(") || path.contains("?") || path.contains("@") && path != "$") {
            if (path.contains("(") || path.contains("?")) {
                throw SourceSecurityException("SCHEMA_INVALID", "禁止 JSONPath 脚本与过滤表达式")
            }
        }
        var current = listOf(root)
        val tokens = tokenize(path.removePrefix("$"))
        for (token in tokens) {
            current = current.flatMap { apply(it, token) }
        }
        return current
    }

    fun asText(element: JsonElement): String = when (element) {
        is JsonNull -> ""
        is JsonPrimitive -> element.contentOrNull ?: element.toString()
        else -> element.toString()
    }

    private fun tokenize(path: String): List<String> {
        val out = mutableListOf<String>()
        var i = 0
        val s = path
        while (i < s.length) {
            when (s[i]) {
                '.' -> i++
                '[' -> {
                    val end = s.indexOf(']', i)
                    if (end < 0) throw SourceSecurityException("SCHEMA_INVALID", "JSONPath 括号不匹配")
                    out += s.substring(i, end + 1)
                    i = end + 1
                }
                else -> {
                    val start = i
                    while (i < s.length && s[i] != '.' && s[i] != '[') i++
                    out += s.substring(start, i)
                }
            }
        }
        return out.filter { it.isNotBlank() }
    }

    private fun apply(node: JsonElement, token: String): List<JsonElement> {
        if (token == "[*]") {
            return when (node) {
                is JsonArray -> node.toList()
                is JsonObject -> node.values.toList()
                else -> emptyList()
            }
        }
        if (token.startsWith("[") && token.endsWith("]")) {
            val idx = token.substring(1, token.length - 1).toIntOrNull()
                ?: throw SourceSecurityException("SCHEMA_INVALID", "仅支持数字下标与 [*]")
            val arr = node as? JsonArray ?: return emptyList()
            return listOfNotNull(arr.getOrNull(idx))
        }
        val obj = node as? JsonObject ?: return emptyList()
        return listOfNotNull(obj[token])
    }
}
