package com.scarletia.folio.data.remote.opds

import com.scarletia.folio.data.security.SourceSecurityException
import com.scarletia.folio.domain.model.BookFormat
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.net.URI
import javax.xml.parsers.DocumentBuilderFactory

data class OpdsLink(
    val rel: String,
    val href: String,
    val type: String?,
    val title: String?,
)

data class OpdsAcquisition(
    val href: String,
    val type: String?,
    val format: BookFormat,
    val rel: String,
    val sample: Boolean,
    val unsupported: Boolean,
)

data class OpdsEntry(
    val id: String,
    val title: String,
    val authors: List<String>,
    val summary: String,
    val coverUrl: String?,
    val thumbnailUrl: String?,
    val navigationHref: String?,
    val acquisitions: List<OpdsAcquisition>,
    val categories: List<String>,
)

data class OpdsFeed(
    val id: String?,
    val title: String,
    val entries: List<OpdsEntry>,
    val next: String?,
    val previous: String?,
    val searchHref: String?,
    val searchType: String?,
    val isAcquisition: Boolean,
    val self: String?,
)

object OpdsParser {
    fun parse(xml: String, baseUrl: String): OpdsFeed {
        rejectDangerousXml(xml)
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        try {
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        } catch (_: Exception) {
        }
        try {
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false)
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        } catch (_: Exception) {
        }
        factory.isExpandEntityReferences = false
        val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
        val root = doc.documentElement ?: throw SourceSecurityException("EXTRACT_EMPTY", "空 OPDS 文档")
        val xmlBase = resolveBase(baseUrl, root.getAttribute("xml:base").ifBlank { null })
        if (root.localName == "entry" || root.nodeName.endsWith("entry")) {
            val entry = parseEntry(root, xmlBase)
            return OpdsFeed(entry.id, entry.title, listOf(entry), null, null, null, null, entry.acquisitions.isNotEmpty(), xmlBase)
        }
        val feedLinks = childLinks(root, xmlBase)
        val entries = childElements(root, "entry").map { parseEntry(it, xmlBase) }
        val isAcquisition = entries.any { it.acquisitions.isNotEmpty() }
        val search = feedLinks.firstOrNull { it.rel == "search" }
        return OpdsFeed(
            id = childText(root, "id"),
            title = childText(root, "title") ?: "OPDS",
            entries = entries,
            next = feedLinks.firstOrNull { it.rel == "next" }?.href,
            previous = feedLinks.firstOrNull { it.rel == "previous" || it.rel == "prev" }?.href,
            searchHref = search?.href,
            searchType = search?.type,
            isAcquisition = isAcquisition,
            self = feedLinks.firstOrNull { it.rel == "self" }?.href,
        )
    }

    fun parseOpenSearch(xml: String): String? {
        rejectDangerousXml(xml)
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
        val urls = doc.getElementsByTagNameNS("http://a9.com/-/spec/opensearch/1.1/", "Url")
        var fallback: String? = null
        for (i in 0 until urls.length) {
            val el = urls.item(i) as? Element ?: continue
            val template = el.getAttribute("template")
            val type = el.getAttribute("type")
            if (template.isBlank()) continue
            if (type.contains("atom", true) || type.contains("opds", true)) return template
            if (fallback == null) fallback = template
        }
        return fallback
    }

    fun applySearchTemplate(template: String, query: String, startPage: Int? = 1, count: Int? = 20): String {
        var t = template.replace("{searchTerms}", java.net.URLEncoder.encode(query, Charsets.UTF_8))
        t = replaceOptional(t, "startPage", startPage?.toString())
        t = replaceOptional(t, "startIndex", startPage?.toString())
        t = replaceOptional(t, "count", count?.toString())
        if (Regex("""\{[A-Za-z]+\}""").containsMatchIn(t)) {
            throw SourceSecurityException("SCHEMA_INVALID", "OpenSearch 含未知必需参数")
        }
        return t
    }

    fun formatOf(type: String?): BookFormat {
        val t = (type ?: "").substringBefore(';').trim().lowercase()
        return when (t) {
            "application/epub+zip" -> BookFormat.EPUB
            "application/vnd.comicbook+zip", "application/x-cbz", "application/cbz" -> BookFormat.CBZ
            "application/pdf" -> BookFormat.PDF
            "text/plain" -> BookFormat.TXT
            else -> BookFormat.UNKNOWN
        }
    }

    private fun parseEntry(el: Element, base: String): OpdsEntry {
        val entryBase = resolveBase(base, el.getAttribute("xml:base").ifBlank { null })
        val links = childLinks(el, entryBase)
        val acquisitions = links.mapNotNull { link ->
            val rel = link.rel
            if (!rel.startsWith("http://opds-spec.org/acquisition")) return@mapNotNull null
            if (rel.contains("indirect")) return@mapNotNull null
            val buyish = rel.endsWith("/buy") || rel.endsWith("/borrow") || rel.endsWith("/subscribe")
            val sample = rel.endsWith("/sample")
            val format = formatOf(link.type)
            OpdsAcquisition(
                href = link.href,
                type = link.type,
                format = format,
                rel = rel,
                sample = sample,
                unsupported = buyish || format == BookFormat.UNKNOWN,
            )
        }.distinctBy { it.format to it.sample }
        val nav = links.firstOrNull {
            it.rel == "subsection" ||
                (it.type?.contains("profile=opds-catalog") == true && it.rel != "self")
        }?.href
        val cover = links.firstOrNull {
            it.rel == "http://opds-spec.org/image" || it.rel == "http://opds-spec.org/cover"
        }?.href
        val thumb = links.firstOrNull {
            it.rel == "http://opds-spec.org/image/thumbnail" || it.rel == "http://opds-spec.org/thumbnail"
        }?.href
        val summaryRaw = childText(el, "summary") ?: childText(el, "content").orEmpty()
        val authors = childElements(el, "author").mapNotNull { childText(it, "name") }
        return OpdsEntry(
            id = childText(el, "id") ?: childText(el, "title").orEmpty(),
            title = childText(el, "title") ?: "未命名",
            authors = authors,
            summary = htmlToText(summaryRaw),
            coverUrl = cover ?: thumb,
            thumbnailUrl = thumb ?: cover,
            navigationHref = if (acquisitions.isEmpty()) nav else null,
            acquisitions = acquisitions,
            categories = childElements(el, "category").mapNotNull {
                it.getAttribute("label").ifBlank { it.getAttribute("term") }.ifBlank { null }
            },
        )
    }

    private fun childLinks(parent: Element, base: String): List<OpdsLink> {
        return childElements(parent, "link").mapNotNull { el ->
            val href = el.getAttribute("href")
            if (href.isBlank()) return@mapNotNull null
            if (href.startsWith("data:")) return@mapNotNull null
            val resolved = URI(base).resolve(href).toString()
            OpdsLink(
                rel = el.getAttribute("rel"),
                href = resolved,
                type = el.getAttribute("type").ifBlank { null },
                title = el.getAttribute("title").ifBlank { null },
            )
        }
    }

    private fun childElements(parent: Element, local: String): List<Element> {
        val out = mutableListOf<Element>()
        val nodes = parent.childNodes
        for (i in 0 until nodes.length) {
            val n = nodes.item(i)
            if (n.nodeType == Node.ELEMENT_NODE) {
                val el = n as Element
                val name = el.localName ?: el.nodeName.substringAfter(':')
                if (name == local) out += el
            }
        }
        return out
    }

    private fun childText(parent: Element, local: String): String? {
        val el = childElements(parent, local).firstOrNull() ?: return null
        return el.textContent?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun htmlToText(raw: String): String {
        if (!raw.contains('<')) return raw
        return Jsoup.parse(raw, "", Parser.htmlParser()).text()
    }

    private fun resolveBase(base: String, xmlBase: String?): String {
        if (xmlBase.isNullOrBlank()) return base
        return URI(base).resolve(xmlBase).toString()
    }

    private fun rejectDangerousXml(xml: String) {
        if (xml.contains("<!DOCTYPE", true) || xml.contains("<!ENTITY", true)) {
            throw SourceSecurityException("SCHEMA_INVALID", "拒绝含 DTD/ENTITY 的 XML")
        }
    }

    private fun replaceOptional(template: String, name: String, value: String?): String {
        val optional = "{$name?}"
        val required = "{$name}"
        return if (value != null) {
            template.replace(optional, value).replace(required, value)
        } else {
            template.replace(optional, "").replace(required, "")
        }
    }
}
