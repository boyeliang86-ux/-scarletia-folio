package com.scarletia.folio.data.translate

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class MlKitTranslator {
    suspend fun translate(text: String, sourceLang: String, targetLang: String): String {
        val source = mapLang(sourceLang)
        val target = mapLang(targetLang)
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(source)
            .setTargetLanguage(target)
            .build()
        val translator = Translation.getClient(options)
        try {
            suspendCancellableCoroutine { cont ->
                translator.downloadModelIfNeeded(DownloadConditions.Builder().build())
                    .addOnSuccessListener { cont.resume(Unit) }
                    .addOnFailureListener { cont.resumeWithException(it) }
            }
            return suspendCancellableCoroutine { cont ->
                translator.translate(text)
                    .addOnSuccessListener { cont.resume(it) }
                    .addOnFailureListener { cont.resumeWithException(it) }
            }
        } finally {
            translator.close()
        }
    }

    private fun mapLang(code: String): String = when (code.lowercase()) {
        "zh", "zh-cn", "zh-hans" -> TranslateLanguage.CHINESE
        "ja", "jp" -> TranslateLanguage.JAPANESE
        "en" -> TranslateLanguage.ENGLISH
        else -> TranslateLanguage.JAPANESE
    }
}
