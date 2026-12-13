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
import java.io.OutputStream
import java.util.concurrent.TimeUnit

/**
 * Guarda archivos en el dispositivo vía MediaStore.
 *
 * - API 29+: sin permisos (`RELATIVE_PATH` + `IS_PENDING`: la fila es
 *   invisible hasta terminar la copia).
 * - API 26–28: requiere `WRITE_EXTERNAL_STORAGE` concedido.
 *
 * Todo es streaming (sin cargar el archivo entero en memoria) y si algo
 * falla a mitad se borra la fila parcial.
 */
object MediaSaver {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.MINUTES)
            .build()
    }

    /** Descarga [url] (firmada B2 o pública) y la guarda en la galería. */
    suspend fun saveToGallery(
        context: Context,
        url: String,
        displayName: String,
        isVideo: Boolean
    ): Result<String> {
        if (url.isBlank()) return Result.failure(IllegalArgumentException("La URL está vacía"))
        val mime = guessMimeType(url, isVideo)
        return writeToGallery(context, ensureExtension(displayName, mime), mime, isVideo) { out ->
            val request = Request.Builder().url(url).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Descarga falló (${response.code})")
                }
                val body = response.body ?: throw IllegalStateException("Respuesta vacía")
                body.byteStream().use { input -> input.copyTo(out) }
            }
        }
    }

    /** Guarda bytes ya en memoria (p. ej. una story base64 o un JSON exportado a Descargas). */
    suspend fun saveBytesToGallery(
        context: Context,
        bytes: ByteArray,
        displayName: String,
        isVideo: Boolean
    ): Result<String> {
        val mime = guessMimeType(displayName, isVideo)
        return writeToGallery(context, ensureExtension(displayName, mime), mime, isVideo) { out ->
            out.write(bytes)
        }
    }

    /** Guarda bytes en Descargas/Vivid (exportaciones); en API <29 cae a la galería. */
    suspend fun saveBytesToDownloads(
        context: Context,
        bytes: ByteArray,
        displayName: String,
        mimeType: String
    ): Result<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return saveBytesToGallery(context, bytes, displayName, isVideo = false)
        }
        return writeToGallery(
            context = context,
            displayName = displayName,
            mimeType = mimeType,
            isVideo = false,
            downloads = true
        ) { out -> out.write(bytes) }
    }

    private suspend fun writeToGallery(
        context: Context,
        displayName: String,
        mimeType: String,
        isVideo: Boolean,
        downloads: Boolean = false,
        write: (OutputStream) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                ContextCompat.checkSelfPermission(context, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                throw SecurityException("Falta el permiso de almacenamiento")
            }

            val collection = when {
                downloads && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI
                isVideo -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                else -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
            val relativePath = when {
                downloads && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                    "${Environment.DIRECTORY_DOWNLOADS}/Vivid"
                isVideo -> "${Environment.DIRECTORY_MOVIES}/Vivid"
                else -> "${Environment.DIRECTORY_PICTURES}/Vivid"
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }

            val resolver = context.contentResolver
            val uri = resolver.insert(collection, values)
                ?: throw IllegalStateException("MediaStore no devolvió URI")

            try {
                val out = resolver.openOutputStream(uri)
                    ?: throw FileNotFoundException("Sin salida para $uri")
                out.use { output ->
                    write(output)
                    currentCoroutineContext().ensureActive()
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
            "json" -> "application/json"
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
            "application/json" -> "json"
            else -> if (mimeType.startsWith("video")) "mp4" else "jpg"
        }
        return "$displayName.$ext"
    }
}
