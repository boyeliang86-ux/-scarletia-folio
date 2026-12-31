package com.scarletia.folio.ocr

import com.scarletia.folio.data.ocr.BubbleMapper
import com.scarletia.folio.domain.model.OcrBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BubbleMapperTest {
    @Test
    fun mapsImageBoxOntoViewCoordinates() {
        val box = OcrBox("こんにちは", 100f, 50f, 300f, 150f)
        val mapped = BubbleMapper.mapToView(box, 1000f, 1500f, 500f, 750f, "你好")
        assertEquals(50f, mapped.left, 0.01f)
        assertEquals(25f, mapped.top, 0.01f)
        assertEquals(100f, mapped.width, 0.01f)
        assertEquals(50f, mapped.height, 0.01f)
        assertEquals("你好", mapped.translated)
        assertTrue(mapped.fontSp in 8f..22f)
    }

    @Test
    fun shrinksFontToFitBubble() {
        val small = BubbleMapper.fitFont("这是一段比较长的漫画气泡译文需要缩小字号", 40f, 20f)
        val large = BubbleMapper.fitFont("短", 200f, 80f)
        assertTrue(small <= large)
        assertTrue(small >= 8f)
    }

    @Test
    fun mergeNearbyLinesIntoOneBubble() {
        val a = OcrBox("上", 10f, 10f, 80f, 30f)
        val b = OcrBox("下", 12f, 34f, 78f, 54f)
        val merged = BubbleMapper.mergeNearby(listOf(a, b), gap = 12f)
        assertEquals(1, merged.size)
        assertTrue(merged[0].text.contains("上"))
        assertTrue(merged[0].text.contains("下"))
    }
}
