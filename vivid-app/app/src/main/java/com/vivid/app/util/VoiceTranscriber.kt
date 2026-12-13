package com.vivid.app.util

import android.content.Context
import com.google.mlkit.genai.common.audio.AudioSource
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.speechrecognition.SpeechRecognition
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerOptions
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerResponse
import com.google.mlkit.genai.speechrecognition.speechRecognizerOptions
import com.google.mlkit.genai.speechrecognition.speechRecognizerRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Transcripción de notas de voz con ML Kit GenAI Speech Recognition
 * (on-device, modo Basic para compatibilidad amplia API 31+, con descarga
 * del modelo si hace falta). Descarga el audio firmado a caché y lo
 * transcribe desde archivo (ONE_SHOT): MP3/M4A/OGG/FLAC/WAV decodificados
 * automáticamente por la API.
 */
object VoiceTranscriber {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    suspend fun transcribeUrl(context: Context, url: String): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                val file = downloadToCache(context, url)
                transcribeFile(context, file)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun transcribeFile(context: Context, audioFile: File): Result<String> =
        withContext(Dispatchers.IO) {
            val options = speechRecognizerOptions {
                locale = Locale.getDefault()
                preferredMode = SpeechRecognizerOptions.Mode.MODE_BASIC
            }
            val recognizer = SpeechRecognition.getClient(options)
            val audioSource = AudioSource.fromFile(audioFile)
            try {
                when (recognizer.checkStatus()) {
                    FeatureStatus.AVAILABLE -> Unit
                    FeatureStatus.DOWNLOADABLE -> {
                        var completed = false
                        withTimeoutOrNull(180_000) {
                            recognizer.download().collect { downloadStatus ->
                                when (downloadStatus) {
                                    is DownloadStatus.DownloadCompleted -> completed = true
                                    is DownloadStatus.DownloadFailed ->
                                        throw IllegalStateException("No se pudo descargar el modelo de voz")
                                    is DownloadStatus.DownloadProgress -> Unit
                                    is DownloadStatus.DownloadStarted -> Unit
                                }
                            }
                        }
                        if (!completed) {
                            throw IllegalStateException("El modelo de voz sigue descargándose, inténtalo en un momento")
                        }
                    }
                    else -> throw IllegalStateException("Transcripción de voz no disponible en este dispositivo")
                }

                val request = speechRecognizerRequest { this.audioSource = audioSource }
                val parts = mutableListOf<String>()
                recognizer.startRecognition(request).collect { response ->
                    when (response) {
                        is SpeechRecognizerResponse.FinalTextResponse ->
                            if (response.text.isNotBlank()) parts += response.text
                        is SpeechRecognizerResponse.ErrorResponse ->
                            throw IllegalStateException("No se pudo transcribir el audio")
                        else -> Unit
                    }
                }
                val text = parts.joinToString(" ").trim()
                if (text.isEmpty()) {
                    Result.failure(IllegalStateException("No se detectó voz en el audio"))
                } else {
                    Result.success(text)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                runCatching { audioSource.close() }
                runCatching { recognizer.close() }
            }
        }

    private fun downloadToCache(context: Context, url: String): File {
        val dir = File(context.cacheDir, "voice_transcribe").apply { mkdirs() }
        val outFile = File(dir, "voice_${url.hashCode()}.m4a")
        if (outFile.exists() && outFile.length() > 0) return outFile
        val request = Request.Builder().url(url).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("Descarga falló (${response.code})")
            val body = response.body ?: throw IllegalStateException("Respuesta vacía")
            outFile.outputStream().use { out -> body.byteStream().copyTo(out) }
        }
        return outFile
    }
}
