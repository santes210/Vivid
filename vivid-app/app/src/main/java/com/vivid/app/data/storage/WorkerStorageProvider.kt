package com.vivid.app.data.storage

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.vivid.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.CertificatePinner
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

class WorkerStorageProvider(
    private val workerBaseUrl: String,
    private val auth: FirebaseAuth
) : StorageProvider {

    // Sin URL configurada la app SIGUE funcionando (feed/Firestore no dependen
    // del Worker): solo fallan las operaciones de storage/push, y lo hacen con
    // un IOException claro en callWorker() en vez de crashear al arrancar
    // (antes StorageModule hacía check() y el init require()).
    private val baseUrl = workerBaseUrl.trim().trimEnd('/')

    /**
     * Caché en memoria de URLs firmadas (ver [SignedUrlCache]).
     * Antes CADA llamada a signDownloadUrl hacía un POST al Worker, aunque
     * la URL anterior siguiera vigente 7 días; en el feed/reels eso eran
     * decenas de peticiones redundantes al abrir la app.
     */
    private val signedUrlCache = SignedUrlCache()

    private val client: OkHttpClient = buildHttpClient()

    private fun buildHttpClient(): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.MINUTES)
            .readTimeout(60, TimeUnit.SECONDS)

        applyWorkerCertPinning(builder)
        return builder.build()
    }

    private fun applyWorkerCertPinning(builder: OkHttpClient.Builder) {
        val rawPins = BuildConfig.WORKER_PIN
        if (rawPins.isBlank() || baseUrl.isBlank()) return

        val host = runCatching { URI(baseUrl).host }.getOrNull()
        if (host.isNullOrBlank()) {
            Log.w(TAG, "No se pudo extraer el host de $baseUrl para el cert pinning")
            return
        }

        var added = false

        val pinner = CertificatePinner.Builder().apply {
            for (candidate in rawPins.split(';')) {
                val pin = candidate.trim()

                if (PIN_PATTERN.matches(pin)) {
                    add(host, pin)
                    added = true
                } else {
                    Log.w(TAG, "Pin ignorado (formato inválido): $pin")
                }
            }
        }.build()

        if (added) {
            builder.certificatePinner(pinner)
            Log.i(TAG, "Cert pinning activo para $host")
        }
    }

    override suspend fun uploadFile(
        localFilePath: String,
        remoteKey: String,
        onProgress: (Int) -> Unit
    ): String = withContext(Dispatchers.IO) {
        val file = File(localFilePath)

        require(file.exists() && file.isFile && file.length() > 0L) {
            "No existe el archivo o está vacío: $localFilePath"
        }

        require(remoteKey.isNotBlank()) {
            "La ruta remota está vacía"
        }

        val contentType = guessContentType(remoteKey)
        val sizeBytes = file.length()

        onProgress(5)

        val ticket = callWorker(
            "storage/upload-url",
            JSONObject().apply {
                put("key", remoteKey)
                put("contentType", contentType)
                put("sizeBytes", sizeBytes)
            }
        )

        val uploadUrl = ticket.optString("uploadUrl")
        val uploadToken = ticket.optString("uploadAuthToken")
        val effectiveKey = ticket.optString("remoteKey")
            .takeIf { it.isNotBlank() }
            ?: remoteKey

        if (uploadUrl.isBlank() || uploadToken.isBlank()) {
            throw IOException("El Worker no devolvió credenciales de subida")
        }

        onProgress(20)

        val sha1 = sha1Hex(file)

        val uploadContext = currentCoroutineContext()
        val uploadRequest = Request.Builder()
            .url(uploadUrl)
            .header("Authorization", uploadToken)
            .header("X-Bz-File-Name", b2EncodeFileName(effectiveKey))
            .header("Content-Type", contentType)
            .header("X-Bz-Content-Sha1", sha1)
            .post(UploadProgressBody(file.asRequestBody(contentType.toMediaType()),
                checkActive = { uploadContext.ensureActive() },
                progress = { percent -> onProgress(20 + percent * 70 / 100) }))
            .build()

        client.newCall(uploadRequest).execute().use { response ->
            if (!response.isSuccessful) {
                val detail = response.body?.string().orEmpty().take(300)
                throw IOException("b2_upload_file falló (${response.code}): $detail")
            }
        }

        onProgress(90)

        val uploadId = "$sha1:$sizeBytes"

        try {
            callWorker(
                "storage/complete",
                JSONObject().apply {
                    put("key", effectiveKey)
                    put("uploadId", uploadId)
                    put("sizeBytes", sizeBytes)
                    put("contentType", contentType)
                }
            )
        } catch (e: IOException) {
            val message = e.message.orEmpty().lowercase()

            if ((e is StorageRequestException && e.statusCode in setOf(403, 413)) ||
                message.contains("quota") || message.contains("too large")) {
                runCatching { deleteFile(effectiveKey) }
                throw e
            }

            Log.w(TAG, "storage/complete falló (best-effort): ${e.message}")
        }

        onProgress(95)

        val signedUrl = signDownloadUrl(effectiveKey)

        check(signedUrl.isNotBlank()) {
            "No se pudo firmar la URL de descarga"
        }

        onProgress(100)
        signedUrl
    }

    override suspend fun signDownloadUrl(
        remoteKey: String,
        ttlSec: Int
    ): String = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        signedUrlCache.get(remoteKey, now)?.let { return@withContext it }

        val response = callWorker(
            "storage/sign",
            JSONObject().apply {
                put("key", remoteKey)
                put("ttlSec", ttlSec)
            }
        )

        val signedUrl = response.optString("signedUrl")
        if (signedUrl.isNotBlank()) {
            // El Worker devuelve expiresAt (epoch seg); si faltara, se estima
            // con el TTL realmente concedido (acotado al máximo de B2).
            val expiresAtSec = response.optLong("expiresAt", 0L)
            val expiresAtMs = if (expiresAtSec > 0L) {
                expiresAtSec * 1000L
            } else {
                now + ttlSec.coerceIn(1, MAX_SIGNED_TTL_SEC) * 1000L
            }
            signedUrlCache.put(remoteKey, signedUrl, expiresAtMs)
        }
        signedUrl
    }

    /**
     * Firma en lote: primero la caché en memoria y solo las claves que
     * faltan van en UNA petición por chunk a /storage/sign-batch.
     *
     * Degradación segura pensada para el despliegue: si el Worker aún no
     * tiene el endpoint (404) o el chunk falla, se firma clave a clave con
     * [signDownloadUrl] (que ya reintenta 401/red). Las claves que el Worker
     * rechaza por permiso van en su mapa `errors` y NO se reintentan: el
     * resultado simplemente las omite, como espera el llamante.
     */
    override suspend fun signDownloadUrls(
        remoteKeys: Collection<String>,
        ttlSec: Int
    ): Map<String, String> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val result = LinkedHashMap<String, String>()
        val misses = mutableListOf<String>()
        for (key in remoteKeys.distinct()) {
            if (key.isBlank()) continue
            val cached = signedUrlCache.get(key, now)
            if (cached != null) result[key] = cached else misses += key
        }

        for (chunk in misses.chunked(MAX_BATCH_SIGN_KEYS)) {
            currentCoroutineContext().ensureActive()
            try {
                val response = callWorker(
                    "storage/sign-batch",
                    JSONObject().apply {
                        put("keys", JSONArray(chunk))
                        put("ttlSec", ttlSec)
                    }
                )
                val urls = response.optJSONObject("urls") ?: JSONObject()
                val expiresAtSec = response.optLong("expiresAt", 0L)
                val expiresAtMs = if (expiresAtSec > 0L) {
                    expiresAtSec * 1000L
                } else {
                    System.currentTimeMillis() + ttlSec.coerceIn(1, MAX_SIGNED_TTL_SEC) * 1000L
                }
                for (key in chunk) {
                    val url = urls.optString(key)
                    if (url.isNotBlank()) {
                        result[key] = url
                        signedUrlCache.put(key, url, expiresAtMs)
                    }
                }
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                Log.w(TAG, "sign-batch falló, degradando a firma individual: ${e.message}")
                for (key in chunk) {
                    runCatching { signDownloadUrl(key, ttlSec) }
                        .getOrNull()
                        ?.takeIf { it.isNotBlank() }
                        ?.let { result[key] = it }
                }
            }
        }
        result
    }

    override suspend fun deleteFile(remoteKey: String): Boolean =
        withContext(Dispatchers.IO) {
            try {
                val response = callWorker(
                    "storage/delete",
                    JSONObject().apply {
                        put("key", remoteKey)
                    }
                )

                // deleted=false también es éxito si B2 ya no tenía el archivo.
                // En ambos casos la URL cacheada deja de servir: se invalida.
                signedUrlCache.evict(remoteKey)
                response.optBoolean("ok", false)
            } catch (e: Exception) {
                Log.w(TAG, "deleteFile falló para $remoteKey: ${e.message}")
                false
            }
        }

    /**
     * Llama al Worker con la misma resiliencia que el resto de la app:
     *
     * - 401: UNA vez, renueva el ID token de Firebase (forceRefresh) y repite.
     *   Aplica a TODAS las rutas storage (upload-url/complete/sign/delete):
     *   son peticiones de ticket/metadatos, nunca los bytes del archivo, así
     *   que repetirlas es seguro (complete es idempotente por uploadId y
     *   delete por clave). Antes solo se renovaba en storage/sign y una
     *   sesión caducada a mitad de una subida la hacía fallar.
     * - 408/429/5xx transitorios e IOException de red: hasta 2 reintentos con
     *   backoff exponencial (0,5 s / 1 s). El Worker es idempotente en
     *   estas rutas, así que reintentar no duplica cuota ni borrados.
     */
    private suspend fun callWorker(
        path: String,
        body: JSONObject
    ): JSONObject {
        if (baseUrl.isBlank()) {
            throw IOException(
                "VIVID_WORKER_URL no está configurada en el build. " +
                    "Compila con -PvividWorkerUrl=https://vivid-push.<cuenta>.workers.dev"
            )
        }
        val payload = body.toString()
        var forceRefresh = false
        var refreshed = false
        var transientFailures = 0

        while (true) {
            currentCoroutineContext().ensureActive()
            var retryWithFreshToken = false
            try {
                val idToken = currentIdToken(forceRefresh)
                val request = Request.Builder()
                    .url("$baseUrl/$path")
                    .header("Authorization", "Bearer $idToken")
                    .post(payload.toRequestBody(JSON_MEDIA))
                    .build()

                client.newCall(request).execute().use { response ->
                    val raw = response.body?.string().orEmpty()

                    if (response.code == 401 && !refreshed) {
                        refreshed = true
                        forceRefresh = true
                        retryWithFreshToken = true
                    } else {
                        if (!response.isSuccessful) throw StorageRequestException(response.code)
                        return runCatching {
                            JSONObject(raw)
                        }.getOrElse {
                            throw IOException("Respuesta no válida de $path")
                        }
                    }
                }
            } catch (e: StorageRequestException) {
                if (e.statusCode !in TRANSIENT_STATUS_CODES || transientFailures >= MAX_TRANSIENT_RETRIES) {
                    throw e
                }
                transientFailures++
                Log.w(TAG, "callWorker $path: HTTP ${e.statusCode}, reintento $transientFailures")
                delay(backoffMs(transientFailures))
                continue
            } catch (e: IOException) {
                // Cubre errores de red/timeout de OkHttp (StorageRequestException
                // ya quedó capturada arriba). Ojo: un JSON inválido también es
                // IOException; reintentar una respuesta malformada solo retrasa
                // el error unas décimas y el Worker siempre devuelve JSON.
                if (transientFailures >= MAX_TRANSIENT_RETRIES) throw e
                transientFailures++
                Log.w(TAG, "callWorker $path: error de red (${e.message}), reintento $transientFailures")
                delay(backoffMs(transientFailures))
                continue
            }
            if (retryWithFreshToken) continue
            // Inalcanzable: execute().use o devuelve, lanza, o marca retryWithFreshToken.
            throw IOException("Respuesta no válida de $path")
        }
    }

    private fun backoffMs(failure: Int): Long = 500L * (1L shl (failure - 1))

    private suspend fun currentIdToken(forceRefresh: Boolean = false): String {
        val user = auth.currentUser
            ?: throw IOException("Necesitas iniciar sesión para subir o ver archivos")

        val result = user.getIdToken(forceRefresh).await()

        return result.token
            ?: throw IOException("No se pudo obtener el token de sesión")
    }

    private fun guessContentType(key: String): String = when {
        key.endsWith(".jpg", true) || key.endsWith(".jpeg", true) -> "image/jpeg"
        key.endsWith(".png", true) -> "image/png"
        key.endsWith(".gif", true) -> "image/gif"
        key.endsWith(".webp", true) -> "image/webp"
        key.endsWith(".mp3", true) -> "audio/mpeg"
        key.endsWith(".m4a", true) -> "audio/mp4"
        key.endsWith(".aac", true) -> "audio/aac"
        key.endsWith(".wav", true) -> "audio/wav"
        key.endsWith(".ogg", true) -> "audio/ogg"
        key.endsWith(".mp4", true) -> "video/mp4"
        else -> "application/octet-stream"
    }

    private fun sha1Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-1")

        file.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)

            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }

        return digest.digest().joinToString("") {
            "%02x".format(it)
        }
    }

    private fun b2EncodeFileName(fileName: String): String =
        URLEncoder.encode(fileName, "UTF-8").replace("+", "%20")

    companion object {
        private const val TAG = "WorkerStorage"
        private const val MAX_TRANSIENT_RETRIES = 2
        // Debe coincidir con MAX_BATCH_SIGN_KEYS del Worker (storage.js).
        private const val MAX_BATCH_SIGN_KEYS = 50
        private val TRANSIENT_STATUS_CODES = setOf(408, 429, 500, 502, 503, 504)
        private val JSON_MEDIA =
            "application/json; charset=utf-8".toMediaType()

        private val PIN_PATTERN =
            Regex("^sha256/[A-Za-z0-9+/=_-]+$")
    }
}
