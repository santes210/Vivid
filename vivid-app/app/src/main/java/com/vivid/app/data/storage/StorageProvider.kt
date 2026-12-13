package com.vivid.app.data.storage

/**
 * Abstracción sobre el backend de almacenamiento de archivos.
 *
 * ¿Por qué una interface?
 * ------------------------
 * Hoy usamos Backblaze B2 con credenciales embebidas (modo "direct").
 * Mañana, cuando quieras migrar a Cloud Functions / tu propio server,
 * solo cambias la implementación en [StorageModule] y todo lo demás
 * (ViewModels, UI) sigue funcionando sin tocar nada.
 *
 * Cualquier backend debe poder:
 *   1. Subir un archivo binario dado por un path local.
 *   2. Devolver la URL pública (o firmada) desde donde ExoPlayer
 *      pueda reproducir el video.
 */
/**
 * TTL máximo que admite Backblaze B2 para una URL firmada: 7 días.
 * (b2_get_download_authorization rechaza valores mayores.)
 */
const val MAX_SIGNED_TTL_SEC: Int = 604_800

interface StorageProvider {

    /**
     * Sube un archivo al bucket y devuelve la URL pública reproducible.
     *
     * @param localFilePath ruta absoluta al archivo en disco del dispositivo
     * @param remoteKey    ruta lógica dentro del bucket, p. ej.
     *                     "reels/{uid}/{timestamp}.mp4"
     * @param onProgress   callback con % (0..100) para actualizar la UI
     * @return URL final del archivo (string)
     */
    suspend fun uploadFile(
        localFilePath: String,
        remoteKey: String,
        onProgress: (Int) -> Unit = {}
    ): String

    /**
     * Borra un archivo del bucket (para eliminar reels).
     * Opcional — algunos backends no lo soportan, debe devolver false.
     */
    suspend fun deleteFile(remoteKey: String): Boolean = false

    /**
     * Genera (o renueva) una URL firmada para reproducir un archivo ya subido.
     *
     * Necesario porque las URLs firmadas expiran (TTL). Cuando el feed carga
     * un reel viejo, su URL puede estar caducada, así que se regenera con el
     * [remoteKey] (storageKey guardado en Firestore).
     *
     * @return URL firmada lista para ExoPlayer/Coil
     */
    suspend fun signDownloadUrl(
        remoteKey: String,
        ttlSec: Int = 604_800
    ): String

    /**
     * Firma varias URLs en lote (feed/reels al cargar una página entera).
     *
     * Devuelve un mapa clave→URL solo con las claves que se pudieron firmar:
     * una clave ausente significa "no firmable ahora" (sin permiso, privada
     * sin seguir, o fallo transitorio ya reintentado por la implementación),
     * nunca "archivo borrado". El llamante degrada a la URL guardada en
     * Firestore, igual que con [signDownloadUrl] en individual.
     *
     * La implementación por defecto firma una a una (sirve para fakes/tests
     * y futuros backends); [WorkerStorageProvider] la sobrescribe con una
     * sola petición al Worker aprovechando además la caché en memoria.
     */
    suspend fun signDownloadUrls(
        remoteKeys: Collection<String>,
        ttlSec: Int = 604_800
    ): Map<String, String> {
        val signed = LinkedHashMap<String, String>()
        for (key in remoteKeys.distinct()) {
            if (key.isBlank()) continue
            runCatching { signDownloadUrl(key, ttlSec) }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?.let { signed[key] = it }
        }
        return signed
    }
}
