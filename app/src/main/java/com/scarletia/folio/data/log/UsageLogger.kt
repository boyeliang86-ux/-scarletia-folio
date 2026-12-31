package com.scarletia.folio.data.log

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class UsageLogger(
    private val store: UsageLogStore,
    private val header: String,
) {
    private val executor = Executors.newSingleThreadExecutor()
    private val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US)

    init {
        executor.execute { store.append(header) }
    }

    fun log(category: String, fields: Map<String, Any?>) {
        val ts = fmt.format(Date())
        val line = UsageLogFormat.line(ts, category, fields)
        executor.execute { store.append(line) }
    }

    fun logCatalogRequest(sourceId: String, host: String, path: String, statusCode: Int?, durationMs: Long, itemCount: Int, error: String?) {
        log("CATALOG", mapOf("sourceId" to sourceId, "host" to host, "path" to path, "statusCode" to statusCode, "durationMs" to durationMs, "itemCount" to itemCount, "error" to error))
    }

    fun logSourceParse(sourceType: String, sourceId: String, ruleName: String, parsedCount: Int, durationMs: Long, error: String?) {
        log("PARSE", mapOf("sourceType" to sourceType, "sourceId" to sourceId, "ruleName" to ruleName, "parsedCount" to parsedCount, "durationMs" to durationMs, "error" to error))
    }

    fun logDownloadEvent(taskId: String, category: String, format: String, action: String, bytes: Long, totalBytes: Long, resumed: Boolean, durationMs: Long, errorCode: String?, reason: String?) {
        log("DOWNLOAD", mapOf("taskId" to taskId, "category" to category, "format" to format, "action" to action, "bytes" to bytes, "totalBytes" to totalBytes, "resumed" to resumed, "durationMs" to durationMs, "errorCode" to errorCode, "reason" to reason))
    }

    fun logLocalFileAction(action: String, format: String, bytes: Long, result: String, reason: String?) {
        log("STORAGE", mapOf("action" to action, "format" to format, "bytes" to bytes, "result" to result, "reason" to reason))
    }

    fun logTranslate(engine: String, chars: Int, cached: Boolean, error: String?) {
        log("TRANSLATE", mapOf("engine" to engine, "chars" to chars, "cached" to cached, "error" to error))
    }

    fun exportText(): String = store.merge()
    fun summary(): Pair<Int, Long> = store.lineCount() to store.totalBytes()
    fun clear() = store.clear()
}
