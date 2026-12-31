package com.scarletia.folio.source

import com.scarletia.folio.data.remote.source.CustomSourceEngine
import com.scarletia.folio.data.security.CharsetCodec
import com.scarletia.folio.data.security.SafeHttp
import com.scarletia.folio.data.security.SafeRegex
import com.scarletia.folio.data.security.UrlSafety
import com.scarletia.folio.data.security.HostPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class CustomSourceEngineTest {
    private val engine = CustomSourceEngine(SafeHttp(HostPolicy(allowLoopback = true, allowHttpPublic = true)))

    private val htmlSource = """
        {
          "schemaVersion": 1,
          "id": "gbk-demo",
          "name": "GBK 示例",
          "kind": "mixed",
          "parser": "html",
          "baseUrl": "https://source.example.com",
          "charset": "GBK",
          "testQuery": "无职转生",
          "allowedHosts": [],
          "headers": {},
          "search": {
            "urlTemplate": "/search?q={query}",
            "method": "GET",
            "listPath": "ul.results > li.book",
            "fields": {
              "id": {"select": "a.title", "attr": "href", "regex": "/book/([A-Za-z0-9_-]+)", "group": 1},
              "title": {"select": "a.title", "attr": "text"},
              "cover": [{"select": "img.cover", "attr": "data-src"}, {"select": "img.cover", "attr": "src"}],
              "detailUrl": {"select": "a.title", "attr": "href"},
              "kind": {"select": ".type", "attr": "text"}
            }
          },
          "volumes": {
            "urlTemplate": "{detailUrl}",
            "listPath": "ul.volumes > li",
            "fields": {
              "id": {"select": "a", "attr": "href"},
              "title": {"select": "a", "attr": "text"},
              "detailUrl": {"select": "a", "attr": "href"}
            }
          },
          "download": {
            "urlTemplate": "{detailUrl}",
            "files": {"EPUB": {"select": "a.epub", "attr": "href"}}
          }
        }
    """.trimIndent()

    @Test
    fun parseHtmlCssRulesFromGbkBytes() {
        val cfg = engine.parseConfig(htmlSource)
        val htmlUtf = checkNotNull(javaClass.classLoader.getResource("source/gbk_search.html")).readText()
        val gbk = htmlUtf.toByteArray(Charset.forName("GBK"))
        val decoded = engine.decodeSourceBytes(gbk, "GBK")
        assertTrue(decoded.contains("无职转生"))
        val hits = engine.extractSearchFromDocument(cfg, decoded, "https://source.example.com/search")
        assertEquals(2, hits.size)
        assertEquals("wxzs", hits[0].id)
        assertEquals("无职转生", hits[0].title)
        assertTrue(hits[0].cover!!.contains("wxzs.jpg"))
        assertEquals("https://source.example.com/book/wxzs", hits[0].detailUrl)
        assertEquals("轻小说", hits[0].kind)
    }

    @Test
    fun gbkQueryEncodingDiffersFromUtf8() {
        val gbk = CharsetCodec.encodeQuery("无职转生", "GBK")
        val utf = CharsetCodec.encodeQuery("无职转生", "UTF-8")
        assertTrue(gbk != utf)
        assertTrue(gbk.contains("%"))
    }

    @Test
    fun rejectLookaroundRegex() {
        try {
            SafeRegex.validate("(?=abc)def")
            throw AssertionError("should reject")
        } catch (e: Exception) {
            assertTrue(e.message!!.contains("环视") || e.message!!.contains("正则"))
        }
    }

    @Test
    fun rejectLoopbackAndMetadata() {
        try {
            UrlSafety.parseAndCheck("https://127.0.0.1/secret", HostPolicy())
            throw AssertionError("loopback")
        } catch (e: Exception) {
            assertTrue(e.message!!.contains("禁止") || e.message!!.contains("127"))
        }
        try {
            UrlSafety.parseAndCheck("http://example.com", HostPolicy())
            throw AssertionError("http")
        } catch (e: Exception) {
            assertTrue(e.message!!.contains("HTTPS") || e.message!!.contains("http"))
        }
    }

    @Test
    fun jsonParserExtractsItems() {
        val jsonSource = """
        {
          "schemaVersion": 1,
          "id": "json-demo",
          "name": "JSON 示例",
          "kind": "novel",
          "parser": "json",
          "baseUrl": "https://source.example.com",
          "charset": "UTF-8",
          "testQuery": "demo",
          "search": {
            "urlTemplate": "/api/search?q={query}",
            "listPath": "${'$'}.data.items[*]",
            "fields": {
              "id": {"select": "${'$'}.id"},
              "title": {"select": "${'$'}.title"},
              "cover": {"select": "${'$'}.cover"},
              "detailUrl": {"select": "${'$'}.url"}
            }
          },
          "volumes": {
            "urlTemplate": "{detailUrl}",
            "listPath": "${'$'}.data.volumes[*]",
            "fields": {
              "id": {"select": "${'$'}.id"},
              "title": {"select": "${'$'}.title"},
              "detailUrl": {"select": "${'$'}.url"}
            }
          },
          "download": {
            "urlTemplate": "{detailUrl}",
            "files": {"EPUB": {"select": "${'$'}.data.files.epub"}}
          }
        }
        """.trimIndent()
        val cfg = engine.parseConfig(jsonSource)
        val body = """{"data":{"items":[{"id":"1","title":"示例书","cover":"/c.jpg","url":"/book/1"}]}}"""
        val hits = engine.extractSearchFromDocument(cfg, body, "https://source.example.com/api/search")
        assertEquals(1, hits.size)
        assertEquals("示例书", hits[0].title)
        assertEquals("https://source.example.com/book/1", hits[0].detailUrl)
    }
}
