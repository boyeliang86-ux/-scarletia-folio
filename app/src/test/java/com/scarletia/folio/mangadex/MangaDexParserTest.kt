package com.scarletia.folio.mangadex

import com.scarletia.folio.data.remote.mangadex.MangaDexParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MangaDexParserTest {
    @Test
    fun coverUrlKeepsOriginalExtensionThenAppendsThumb() {
        val url = MangaDexParser.coverUrl("manga-id", "abc.png", 512)
        assertEquals("https://uploads.mangadex.org/covers/manga-id/abc.png.512.jpg", url)
    }

    @Test
    fun parseSearchPrefersChineseTitleAndCover() {
        val page = MangaDexParser.parseSearch(read("mangadex/search.json"))
        assertEquals(1, page.items.size)
        val hit = page.items.first()
        assertEquals("葬送的芙莉莲", hit.title)
        assertEquals("Kanehito Yamada", hit.author)
        assertTrue(hit.coverUrl!!.endsWith("abc.png.512.jpg"))
    }

    @Test
    fun parseFeedKeepsFractionalChapterAndExternalUrl() {
        val page = MangaDexParser.parseFeed(read("mangadex/feed.json"), "mangadex:demo")
        assertEquals(4, page.chapters.size)
        val frac = page.chapters.first { it.remoteId == "ch-0002" }
        assertEquals(2.5f, frac.chapterNumber)
        val ext = page.chapters.first { it.remoteId == "ch-ext" }
        assertEquals("https://mangaplus.shueisha.co.jp/viewer/1", ext.externalUrl)
        assertTrue(ext.unavailable || ext.pageCount == 0)
        val oneshot = page.chapters.first { it.remoteId == "ch-null" }
        assertNull(oneshot.chapterNumber)
        assertEquals("单篇", oneshot.title)
    }

    @Test
    fun groupTankobonByVolume() {
        val chapters = MangaDexParser.parseFeed(read("mangadex/feed.json"), "mangadex:demo").chapters
        val volumes = MangaDexParser.groupTankobon(chapters, "mangadex:demo")
        assertEquals(1, volumes.size)
        assertEquals(1f, volumes[0].volumeNumber)
        assertTrue(volumes[0].downloadUrl.contains("ch-0001"))
        assertFalse(volumes[0].downloadUrl.contains("ch-ext"))
    }

    private fun read(path: String) = checkNotNull(javaClass.classLoader.getResource(path)).readText()
}
