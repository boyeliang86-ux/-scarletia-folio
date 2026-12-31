package com.scarletia.folio.data.reader

import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.File
import java.util.zip.ZipFile

data class EpubChapter(val title: String, val href: String, val text: String)

object EpubParser {
    fun parse(file: File): List<EpubChapter> {
        ZipFile(file).use { zip ->
            val container = zip.getEntry("META-INF/container.xml") ?: return fallback(zip)
            val containerXml = zip.getInputStream(container).bufferedReader().readText()
            val opfPath = Regex("""full-path\s*=\s*['"]([^'"]+)['"]""").find(containerXml)?.groupValues?.get(1)
                ?: return fallback(zip)
            val opfEntry = zip.getEntry(opfPath) ?: return fallback(zip)
            val opf = zip.getInputStream(opfEntry).bufferedReader().readText()
            val opfDir = opfPath.substringBeforeLast('/', "")
            val manifest = Regex("""<item\b[^>]*>""", RegexOption.IGNORE_CASE).findAll(opf).map { it.value }.mapNotNull { tag ->
                val id = attr(tag, "id") ?: return@mapNotNull null
                val href = attr(tag, "href") ?: return@mapNotNull null
                id to href
            }.toMap()
            val spine = Regex("""<itemref\b[^>]*>""", RegexOption.IGNORE_CASE).findAll(opf).mapNotNull { m ->
                attr(m.value, "idref")
            }.toList()
            val chapters = spine.mapIndexedNotNull { index, id ->
                val href = manifest[id] ?: return@mapIndexedNotNull null
                val path = if (opfDir.isBlank()) href else "$opfDir/$href"
                val entry = zip.getEntry(path) ?: zip.getEntry(href) ?: return@mapIndexedNotNull null
                val html = zip.getInputStream(entry).bufferedReader().readText()
                val doc = Jsoup.parse(html, "", Parser.htmlParser())
                val title = doc.title().ifBlank { "第 ${index + 1} 章" }
                val text = doc.body()?.text().orEmpty()
                EpubChapter(title, href, text)
            }
            return chapters.ifEmpty { fallback(zip) }
        }
    }

    private fun fallback(zip: ZipFile): List<EpubChapter> {
        return zip.entries().asSequence()
            .filter { it.name.endsWith(".xhtml") || it.name.endsWith(".html") || it.name.endsWith(".htm") }
            .sortedBy { it.name }
            .mapIndexed { index, entry ->
                val html = zip.getInputStream(entry).bufferedReader().readText()
                val doc = Jsoup.parse(html)
                EpubChapter(doc.title().ifBlank { "第 ${index + 1} 章" }, entry.name, doc.body()?.text().orEmpty())
            }.toList()
    }

    private fun attr(tag: String, name: String): String? {
        val m = Regex("""$name\s*=\s*['"]([^'"]+)['"]""", RegexOption.IGNORE_CASE).find(tag)
        return m?.groupValues?.get(1)
    }
}
