package com.vivid.app.util

import android.content.Context
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Traducción on-device de captions/comentarios con ML Kit:
 * detecta el idioma del texto y, si difiere del idioma del dispositivo,
 * descarga el modelo del par y traduce. Sin servidor ni claves.
 */
object TextTranslator {

    suspend fun translateIfNeeded(context: Context, text: String): Result<String> =
        withContext(Dispatchers.Default) {
            val clean = text.trim()
            if (clean.isEmpty()) return@withContext Result.success(text)
            val languageClient = LanguageIdentification.getClient()
            var translator: com.google.mlkit.nl.translate.Translator? = null
            try {
                val detected = languageClient.identifyLanguage(clean).await()
                val target = Locale.getDefault().language
                if (detected == "und" || detected == target) {
                    return@withContext Result.success(text)
                }
                val options = TranslatorOptions.Builder()
                    .setSourceLanguage(detected)
                    .setTargetLanguage(target)
                    .build()
                translator = Translation.getClient(options)
                translator.downloadModelIfNeeded().await()
                val translated = translator.translate(clean).await()
                Result.success(translated)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                languageClient.close()
                translator?.close()
            }
        }
}
