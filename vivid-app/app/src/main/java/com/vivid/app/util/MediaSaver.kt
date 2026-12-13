package com.vivid.app.util

import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.FileNotFoundException
import java.util.concurrent.TimeUnit

/**
 * Guarda una foto/vídeo remoto en la galería del dispositivo (MediaStore).
 *
 * - API 29+: sin permisos (cada app escribe sus propios medios con
 *   `RELATIVE_PATH` + `IS_PENDING`, la fila es invisible hasta terminar).
 * - API 26–28: requiere `WRITE_EXTERNAL_STORAGE` concedido; si no, falla
 *   con [SecurityException] para que la UI avise en vez de fallar oscuro.
 *
 * La descarga es streaming directo a la fila de MediaStore (no carga el
 * archivo entero en memoria): vale para vídeos. Si algo falla a mitad se
 * borra la fila a medias para no dejar basura en la galería.
 */
object MediaSaver {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.MINUTES)
            .build()
    }

    suspend fun saveToGallery(
        context: Context,
        url: String,
        displayName: String,
        isVideo: Boolean
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            require(url.isNotBlank()) { "La URL está vacía" }

            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                ContextCompat.checkSelfPermission(context, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                throw SecurityException("Falta el permiso de almacenamiento")
            }

            val mime = guessMimeType(url, isVideo)
            val finalName = ensureExtension(displayName, mime)
            val collection = if (isVideo) {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
            val relativePath = if (isVideo) {
                "${Environment.DIRECTORY_MOVIES}/Vivid"
            } else {
                "${Environment.DIRECTORY_PICTURES}/Vivid"
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, finalName)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }

            val resolver = context.contentResolver
            val uri = resolver.insert(collection, values)
                ?: throw IllegalStateException("MediaStore no devolvió URI")

            try {
                val request = Request.Builder().url(url).build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IllegalStateException("Descarga falló (${response.code})")
                    }
                    val body = response.body ?: throw IllegalStateException("Respuesta vacía")
                    val out = resolver.openOutputStream(uri)
                        ?: throw FileNotFoundException("Sin salida para $uri")
                    body.byteStream().use { input ->
                        out.use { output ->
                            input.copyTo(output)
                            currentCoroutineContext().ensureActive()
                        }
                    }
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val done = ContentValues().apply {
                        put(MediaStore.MediaColumns.IS_PENDING, 0)
                    }
                    resolver.update(uri, done, null, null)
                }
                Result.success(uri.toString())
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun guessMimeType(url: String, isVideo: Boolean): String {
        val extension = url.substringBefore('?').substringAfterLast('.', "")
            .lowercase().takeIf { it.length in 2..5 } ?: return if (isVideo) "video/mp4" else "image/jpeg"
        return when (extension) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "mp4" -> "video/mp4"
            "mov" -> "video/quicktime"
            "webm" -> "video/webm"
            "m4v" -> "video/mp4"
            else -> if (isVideo) "video/mp4" else "image/jpeg"
        }
    }

    private fun ensureExtension(displayName: String, mimeType: String): String {
        if ('.' in displayName) return displayName
        val ext = when (mimeType) {
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            "video/quicktime" -> "mov"
            "video/webm" -> "webm"
            else -> if (mimeType.startsWith("video")) "mp4" else "jpg"
        }
        return "$displayName.$ext"
    }
}
