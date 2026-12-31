package com.scarletia.folio.data.download

import com.scarletia.folio.domain.model.BookFormat
import java.io.File
import java.util.zip.ZipFile

object FileMagic {
    fun detect(header: ByteArray): BookFormat {
        if (header.size >= 5 &&
            header[0] == 0x25.toByte() && header[1] == 0x50.toByte() &&
            header[2] == 0x44.toByte() && header[3] == 0x46.toByte() &&
            header[4] == 0x2D.toByte()
        ) {
            return BookFormat.PDF
        }
        if (header.size >= 4 &&
            header[0] == 0x50.toByte() && header[1] == 0x4B.toByte() &&
            header[2] == 0x03.toByte() && header[3] == 0x04.toByte()
        ) {
            return BookFormat.EPUB
        }
        return BookFormat.UNKNOWN
    }

    fun looksLikeHtml(header: ByteArray): Boolean {
        val text = header.decodeToString().trimStart().lowercase()
        return text.startsWith("<!doctype html") || text.startsWith("<html") || text.startsWith("<head")
    }

    fun verify(file: File, expected: BookFormat): Boolean {
        if (!file.exists() || file.length() <= 0L) return false
        val header = file.inputStream().use { it.readNBytes(16) }
        if (looksLikeHtml(header)) return false
        return when (expected) {
            BookFormat.PDF -> detect(header) == BookFormat.PDF
            BookFormat.EPUB -> detect(header) == BookFormat.EPUB && isEpub(file)
            BookFormat.CBZ -> detect(header) == BookFormat.EPUB && isCbz(file)
            BookFormat.TXT -> isTxt(file)
            BookFormat.UNKNOWN -> detect(header) != BookFormat.UNKNOWN || isTxt(file)
        }
    }

    fun isEpub(file: File): Boolean {
        return try {
            ZipFile(file).use { zip ->
                val mime = zip.getEntry("mimetype") ?: return false
                val mimeText = zip.getInputStream(mime).bufferedReader().readText().trim()
                mimeText == "application/epub+zip" && zip.getEntry("META-INF/container.xml") != null
            }
        } catch (_: Exception) {
            false
        }
    }

    fun isCbz(file: File): Boolean {
        return try {
            ZipFile(file).use { zip ->
                zip.entries().asSequence().any { e ->
                    val n = e.name.lowercase()
                    n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") ||
                        n.endsWith(".webp") || n.endsWith(".gif")
                }
            }
        } catch (_: Exception) {
            false
        }
    }

    fun isTxt(file: File): Boolean {
        val bytes = file.inputStream().use { it.readNBytes(4096) }
        if (looksLikeHtml(bytes)) return false
        if (bytes.any { it < 0x09 && it != 0x0A.toByte() && it != 0x0D.toByte() }) return false
        return true
    }

    fun imageExt(header: ByteArray): String? {
        if (header.size >= 3 && header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte()) {
            return "jpg"
        }
        if (header.size >= 8 &&
            header[0] == 0x89.toByte() && header[1] == 0x50.toByte() &&
            header[2] == 0x4E.toByte() && header[3] == 0x47.toByte()
        ) {
            return "png"
        }
        if (header.size >= 12 &&
            header.decodeToString(0, 4) == "RIFF" && header.decodeToString(8, 12) == "WEBP"
        ) {
            return "webp"
        }
        if (header.size >= 6) {
            val sig = header.decodeToString(0, 6)
            if (sig == "GIF87a" || sig == "GIF89a") return "gif"
        }
        return null
    }
}
