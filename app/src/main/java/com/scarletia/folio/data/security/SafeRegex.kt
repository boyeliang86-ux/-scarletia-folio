package com.scarletia.folio.data.security

import com.google.re2j.Pattern
import com.google.re2j.PatternSyntaxException

object SafeRegex {
    private const val MAX_PATTERN = 256
    private const val MAX_INPUT = 1_048_576
    private const val MAX_GROUPS = 10
    private const val MAX_MATCHES = 1000
    private const val BUDGET_NS = 100_000_000L

    fun compile(pattern: String): Pattern {
        if (pattern.length > MAX_PATTERN) {
            throw SourceSecurityException("SCHEMA_INVALID", "正则超过 256 字符")
        }
        rejectDangerous(pattern)
        return try {
            Pattern.compile(pattern)
        } catch (e: PatternSyntaxException) {
            throw SourceSecurityException("SCHEMA_INVALID", "正则无法编译: ${e.message}")
        }
    }

    fun firstGroup(pattern: String, input: String, group: Int = 1): String? {
        if (input.length > MAX_INPUT) {
            throw SourceSecurityException("SCHEMA_INVALID", "正则输入超过 1MB")
        }
        val compiled = compile(pattern)
        if (compiled.groupCount() > MAX_GROUPS) {
            throw SourceSecurityException("SCHEMA_INVALID", "正则捕获组超过 10")
        }
        val start = System.nanoTime()
        val matcher = compiled.matcher(input)
        val found = matcher.find()
        if (System.nanoTime() - start > BUDGET_NS) {
            throw SourceSecurityException("SCHEMA_INVALID", "正则匹配超时")
        }
        if (!found) return null
        val idx = if (group <= 0) 0 else group
        if (idx > matcher.groupCount()) return matcher.group()
        return matcher.group(idx)
    }

    fun findAll(pattern: String, input: String): List<String> {
        if (input.length > MAX_INPUT) {
            throw SourceSecurityException("SCHEMA_INVALID", "正则输入超过 1MB")
        }
        val compiled = compile(pattern)
        val matcher = compiled.matcher(input)
        val out = ArrayList<String>()
        val start = System.nanoTime()
        while (matcher.find()) {
            out += matcher.group()
            if (out.size > MAX_MATCHES) {
                throw SourceSecurityException("SCHEMA_INVALID", "正则匹配结果超过 1000")
            }
            if (System.nanoTime() - start > BUDGET_NS) {
                throw SourceSecurityException("SCHEMA_INVALID", "正则匹配超时")
            }
        }
        return out
    }

    fun validate(pattern: String) {
        compile(pattern)
    }

    private fun rejectDangerous(pattern: String) {
        if (pattern.contains("(?<") || pattern.contains("(?'")) {
            throw SourceSecurityException("SCHEMA_INVALID", "禁止命名捕获以外的扩展语法")
        }
        if (Regex("""\\[1-9]""").containsMatchIn(pattern)) {
            throw SourceSecurityException("SCHEMA_INVALID", "禁止反向引用")
        }
        if (pattern.contains("(?=") || pattern.contains("(?!") ||
            pattern.contains("(?<=") || pattern.contains("(?<!")
        ) {
            throw SourceSecurityException("SCHEMA_INVALID", "禁止环视")
        }
        if (Regex("""(?:\+|\*|\{\d+,?\d*\})\s*(?:\+|\*|\?)""").containsMatchIn(pattern) ||
            Regex("""\([^)]*[\+\*][^)]*\)[\+\*]""").containsMatchIn(pattern)
        ) {
            throw SourceSecurityException("SCHEMA_INVALID", "禁止嵌套量词")
        }
    }
}
