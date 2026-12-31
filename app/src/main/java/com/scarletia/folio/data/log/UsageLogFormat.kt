package com.scarletia.folio.data.log

object UsageLogFormat {
    fun escape(value: String): String =
        value.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r").replace("|", "\\|")

    fun redact(value: String): String {
        var s = value
        s = s.replace(Regex("""(?i)(authorization|cookie|api[_-]?key|token)=([^&\s]+)"""), "$1=***")
        s = s.replace(Regex("""(?i)(Bearer\s+)[A-Za-z0-9._\-]+"""), "$1***")
        s = s.replace(Regex("""([?&](?:token|key|sig|signature|auth)=)[^&]+"""), "$1***")
        return s
    }

    fun line(ts: String, category: String, fields: Map<String, Any?>): String {
        val body = fields.entries.joinToString(" ") { (k, v) ->
            "$k=${escape(redact(v?.toString().orEmpty()))}"
        }
        return "$ts|$category|$body"
    }
}
