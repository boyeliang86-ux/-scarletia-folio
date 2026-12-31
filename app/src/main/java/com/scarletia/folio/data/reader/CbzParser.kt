package com.scarletia.folio.data.reader

import java.io.File
import java.util.zip.ZipFile

object CbzParser {
    private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "webp", "gif")

    fun listImages(file: File): List<String> {
        ZipFile(file).use { zip ->
            return zip.entries().asSequence()
                .filter { !it.isDirectory }
                .map { it.name }
                .filter { name ->
                    val ext = name.substringAfterLast('.', "").lowercase()
                    ext in IMAGE_EXT && !name.contains("..") && !name.startsWith("/")
                }
                .sortedWith(naturalOrder())
                .toList()
        }
    }

    fun readImage(file: File, entryName: String): ByteArray {
        ZipFile(file).use { zip ->
            val entry = zip.getEntry(entryName) ?: error("missing $entryName")
            return zip.getInputStream(entry).readBytes()
        }
    }

    fun naturalOrder(): Comparator<String> = Comparator { a, b ->
        val aa = Regex("""\d+|\D+""").findAll(a.lowercase()).map { it.value }.toList()
        val bb = Regex("""\d+|\D+""").findAll(b.lowercase()).map { it.value }.toList()
        val n = minOf(aa.size, bb.size)
        for (i in 0 until n) {
            val x = aa[i]
            val y = bb[i]
            val cmp = if (x[0].isDigit() && y[0].isDigit()) {
                x.toBigInteger().compareTo(y.toBigInteger())
            } else {
                x.compareTo(y)
            }
            if (cmp != 0) return@Comparator cmp
        }
        aa.size.compareTo(bb.size)
    }
}
