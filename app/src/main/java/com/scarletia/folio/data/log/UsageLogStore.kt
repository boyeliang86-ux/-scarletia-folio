package com.scarletia.folio.data.log

import java.io.File
import java.util.concurrent.TimeUnit

class UsageLogStore(
    private val dir: File,
    private val maxFileBytes: Long = 512 * 1024,
    private val maxTotalBytes: Long = 5 * 1024 * 1024,
    private val keepDays: Int = 7,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    init {
        dir.mkdirs()
    }

    @Synchronized
    fun append(line: String) {
        rotateIfNeeded()
        currentFile().appendText(line + "\n")
        cleanup()
    }

    @Synchronized
    fun files(): List<File> = dir.listFiles()?.filter { it.isFile && it.name.endsWith(".log") }?.sortedBy { it.name }.orEmpty()

    @Synchronized
    fun totalBytes(): Long = files().sumOf { it.length() }

    @Synchronized
    fun lineCount(): Int = files().sumOf { it.readLines().size }

    @Synchronized
    fun merge(): String = files().joinToString("\n") { it.readText() }

    @Synchronized
    fun clear() {
        files().forEach { it.delete() }
    }

    private fun currentFile(): File {
        val existing = files().lastOrNull()
        if (existing != null && existing.length() < maxFileBytes) return existing
        return File(dir, "usage-${clock()}.log")
    }

    private fun rotateIfNeeded() {
        val current = files().lastOrNull() ?: return
        if (current.length() >= maxFileBytes) {
            File(dir, "usage-${clock()}.log").writeText("")
        }
    }

    private fun cleanup() {
        val cutoff = clock() - TimeUnit.DAYS.toMillis(keepDays.toLong())
        files().forEach { file ->
            if (file.lastModified() < cutoff) file.delete()
        }
        var total = totalBytes()
        val ordered = files().toMutableList()
        while (total > maxTotalBytes && ordered.isNotEmpty()) {
            val first = ordered.removeAt(0)
            total -= first.length()
            first.delete()
        }
    }
}
