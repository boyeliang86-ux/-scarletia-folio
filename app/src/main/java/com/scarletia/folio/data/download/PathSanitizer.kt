package com.scarletia.folio.data.download

import com.scarletia.folio.domain.model.BookFormat
import com.scarletia.folio.domain.model.WorkType
import java.io.File
import java.nio.charset.StandardCharsets

object PathSanitizer {
    private val ILLEGAL = Regex("""[\\/:*?"<>|\u0000-\u001F\u007F\u200E\u200F\u202A-\u202E]""")

    fun sanitizeSegment(raw: String, maxBytes: Int = 120): String {
        var s = raw.replace(ILLEGAL, "_").trim().trim('.')
        if (s.isEmpty() || s == "." || s == "..") s = "untitled"
        val bytes = s.toByteArray(StandardCharsets.UTF_8)
        if (bytes.size > maxBytes) {
            var cut = s
            while (cut.toByteArray(StandardCharsets.UTF_8).size > maxBytes && cut.isNotEmpty()) {
                cut = cut.dropLast(1)
            }
            s = cut.ifBlank { "untitled" }
        }
        return s
    }

    fun extensionFor(format: BookFormat): String = when (format) {
        BookFormat.EPUB -> "epub"
        BookFormat.CBZ -> "cbz"
        BookFormat.PDF -> "pdf"
        BookFormat.TXT -> "txt"
        BookFormat.UNKNOWN -> "bin"
    }

    fun mimeFor(format: BookFormat): String = when (format) {
        BookFormat.EPUB -> "application/epub+zip"
        BookFormat.CBZ -> "application/vnd.comicbook+zip"
        BookFormat.PDF -> "application/pdf"
        BookFormat.TXT -> "text/plain"
        BookFormat.UNKNOWN -> "application/octet-stream"
    }

    fun mimeForFile(name: String): String {
        val lower = name.lowercase()
        return when {
            lower.endsWith(".epub") -> mimeFor(BookFormat.EPUB)
            lower.endsWith(".cbz") -> mimeFor(BookFormat.CBZ)
            lower.endsWith(".pdf") -> mimeFor(BookFormat.PDF)
            lower.endsWith(".txt") -> mimeFor(BookFormat.TXT)
            lower.endsWith(".zip") -> "application/zip"
            else -> "application/octet-stream"
        }
    }

    fun categoryDir(workType: WorkType, serial: Boolean): String = when {
        workType == WorkType.MANGA && serial -> "manga/serial"
        workType == WorkType.MANGA -> "manga/volumes"
        else -> "light_novel/volumes"
    }

    fun uniqueFile(dir: File, baseName: String, ext: String): File {
        dir.mkdirs()
        val safe = sanitizeSegment(baseName)
        var candidate = File(dir, "$safe.$ext")
        var i = 2
        while (candidate.exists()) {
            candidate = File(dir, "$safe ($i).$ext")
            i++
        }
        val canonicalDir = dir.canonicalFile
        val canonical = candidate.canonicalFile
        if (!canonical.path.startsWith(canonicalDir.path)) {
            throw IllegalArgumentException("路径越界")
        }
        return candidate
    }
}
