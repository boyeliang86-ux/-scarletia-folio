package com.scarletia.folio.data.ocr

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.scarletia.folio.domain.model.OcrBox
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class ComicOcr {
    private val japanese = TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    private val latin = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    suspend fun recognize(bitmap: Bitmap): List<OcrBox> {
        val image = InputImage.fromBitmap(bitmap, 0)
        val jp = runCatching { run(japanese, image) }.getOrDefault(emptyList())
        val la = runCatching { run(latin, image) }.getOrDefault(emptyList())
        val merged = (jp + la).distinctBy { "${it.text}|${it.left.toInt()}|${it.top.toInt()}" }
        return BubbleMapper.mergeNearby(merged)
    }

    private suspend fun run(
        recognizer: com.google.mlkit.vision.text.TextRecognizer,
        image: InputImage,
    ): List<OcrBox> = suspendCancellableCoroutine { cont ->
        recognizer.process(image)
            .addOnSuccessListener { text ->
                val boxes = text.textBlocks.flatMap { block ->
                    block.lines.mapNotNull { line ->
                        val box = line.boundingBox ?: return@mapNotNull null
                        OcrBox(line.text, box.left.toFloat(), box.top.toFloat(), box.right.toFloat(), box.bottom.toFloat())
                    }
                }
                cont.resume(boxes)
            }
            .addOnFailureListener { cont.resumeWithException(it) }
    }
}
