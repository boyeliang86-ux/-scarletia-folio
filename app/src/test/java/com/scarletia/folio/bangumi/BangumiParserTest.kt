package com.scarletia.folio.bangumi

import com.scarletia.folio.data.remote.bangumi.BangumiParser
import com.scarletia.folio.domain.model.WorkType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BangumiParserTest {
    @Test
    fun lightNovelSearchUsesTagNotMetaTags() {
        val body = BangumiParser.lightNovelSearchBody("无职转生")
        assertTrue(body.contains("\"tag\":[\"轻小说\"]"))
        assertFalse(body.contains("meta_tags"))
        assertTrue(body.contains("\"type\":[1]"))
    }

    @Test
    fun parseSearchClassifiesLightNovelByPlatformAndExactTag() {
        val json = read("bangumi/search_mushoku.json")
        val page = BangumiParser.parseSearch(json)
        assertEquals(39, page.total)
        assertEquals(20, page.limit)
        val series = page.items.first { it.remoteId == "101114" }
        assertEquals("无职转生～到了异世界就拿出真本事～", series.title)
        assertEquals(WorkType.LIGHT_NOVEL, series.workType)
        assertEquals("小说", series.platform)
        assertTrue(series.series)
    }

    @Test
    fun relatedSubjectsKeepOnlyTankobon() {
        val volumes = BangumiParser.parseRelatedTankobon(read("bangumi/related_101114.json"), "bangumi:101114")
        assertEquals(2, volumes.size)
        assertEquals("100704", volumes[0].remoteId)
        assertEquals(1f, volumes[0].volumeNumber)
        assertEquals("100705", volumes[1].remoteId)
        assertTrue(volumes.none { it.title.contains("动画") || it.title.contains("番外") })
    }

    @Test
    fun volumeDetailReadsIsbnPublisherAndKeepsEditionSeparate() {
        val detail = BangumiParser.parseVolumeDetail(read("bangumi/volume_100704.json"))
        assertEquals("2014-01-23", detail.date)
        assertEquals("9784040662206", detail.isbn)
        assertEquals("KADOKAWA", detail.publisher)
        assertTrue(detail.editions.any { it.contains("东立") })
        assertEquals("https://lain.bgm.tv/pic/cover/l/100704.jpg", detail.coverUrl)
    }

    @Test
    fun mangaPlatformWinsOverNovelAdaptationTag() {
        val type = BangumiParser.classify("漫画", listOf("小说改", "漫画"), listOf("小说改"))
        assertEquals(WorkType.MANGA, type)
    }

    private fun read(path: String) = checkNotNull(javaClass.classLoader.getResource(path)).readText()
}
