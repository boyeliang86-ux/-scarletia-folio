package com.scarletia.folio.data.ocr

import com.scarletia.folio.domain.model.OcrBox
import com.scarletia.folio.domain.model.TranslatedBubble
import kotlin.math.max
import kotlin.math.min

object BubbleMapper {
    fun mapToView(
        box: OcrBox,
        imageWidth: Float,
        imageHeight: Float,
        viewWidth: Float,
        viewHeight: Float,
        translated: String,
    ): TranslatedBubble {
        val sx = if (imageWidth <= 0f) 1f else viewWidth / imageWidth
        val sy = if (imageHeight <= 0f) 1f else viewHeight / imageHeight
        val left = box.left * sx
        val top = box.top * sy
        val width = max(8f, (box.right - box.left) * sx)
        val height = max(8f, (box.bottom - box.top) * sy)
        val font = fitFont(translated, width, height)
        return TranslatedBubble(
            original = box.text,
            translated = translated,
            left = left,
            top = top,
            width = width,
            height = height,
            fontSp = font,
        )
    }

    fun fitFont(text: String, width: Float, height: Float): Float {
        if (text.isEmpty()) return 12f
        var size = min(22f, height * 0.42f)
        while (size > 8f) {
            val charsPerLine = max(1, (width / (size * 0.92f)).toInt())
            val lines = (text.length + charsPerLine - 1) / charsPerLine
            if (lines * size * 1.25f <= height) return size
            size -= 1f
        }
        return 8f
    }

    fun mergeNearby(boxes: List<OcrBox>, gap: Float = 12f): List<OcrBox> {
        if (boxes.isEmpty()) return emptyList()
        val sorted = boxes.sortedWith(compareBy<OcrBox> { it.top }.thenBy { it.left })
        val out = mutableListOf<OcrBox>()
        var current = sorted.first()
        for (i in 1 until sorted.size) {
            val next = sorted[i]
            val close = next.top - current.bottom <= gap &&
                next.left < current.right + gap &&
                next.right > current.left - gap
            current = if (close) {
                OcrBox(
                    text = (current.text + "\n" + next.text).trim(),
                    left = min(current.left, next.left),
                    top = min(current.top, next.top),
                    right = max(current.right, next.right),
                    bottom = max(current.bottom, next.bottom),
                )
            } else {
                out += current
                next
            }
        }
        out += current
        return out
    }
}
