package com.scarletia.folio.opds

import com.scarletia.folio.data.remote.opds.OpdsParser
import com.scarletia.folio.domain.model.BookFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpdsParserTest {
    @Test
    fun parseAcquisitionAndNavigationWithRelativeUrls() {
        val feed = OpdsParser.parse(read("opds/catalog.xml"), "https://books.example.com/opds/")
        assertEquals("示例书库", feed.title)
        assertEquals("https://books.example.com/opds/?page=2", feed.next)
        assertEquals(2, feed.entries.size)
        val nav = feed.entries.first { it.id == "nav-fiction" }
        assertEquals("https://books.example.com/opds/fiction", nav.navigationHref)
        val book = feed.entries.first { it.id == "book-1" }
        assertEquals("示例作者", book.authors.first())
        assertTrue(book.summary.contains("简介"))
        assertEquals("https://books.example.com/opds/covers/1.jpg", book.coverUrl)
        val epub = book.acquisitions.first { it.format == BookFormat.EPUB && !it.sample }
        assertEquals("https://books.example.com/opds/files/1.epub", epub.href)
        assertTrue(book.acquisitions.any { it.sample })
        assertTrue(book.acquisitions.any { it.unsupported })
        assertTrue(feed.isAcquisition)
    }

    @Test
    fun rejectDoctype() {
        val xml = """<?xml version="1.0"?><!DOCTYPE feed [<!ENTITY x "y">]><feed xmlns="http://www.w3.org/2005/Atom"></feed>"""
        try {
            OpdsParser.parse(xml, "https://books.example.com/")
            throw AssertionError("should reject")
        } catch (e: Exception) {
            assertTrue(e.message!!.contains("DTD") || e.message!!.contains("ENTITY") || e.message!!.contains("DOCTYPE"))
        }
    }

    @Test
    fun openSearchTemplateReplacesQuery() {
        val url = OpdsParser.applySearchTemplate("https://books.example.com/search?q={searchTerms}&n={count?}", "无职转生")
        assertTrue(url.contains("q="))
        assertFalse(url.contains("{searchTerms}"))
    }

    private fun read(path: String) = checkNotNull(javaClass.classLoader.getResource(path)).readText()
}
