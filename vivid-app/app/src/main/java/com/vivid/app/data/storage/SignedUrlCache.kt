package com.vivid.app.data.storage

import java.util.concurrent.ConcurrentHashMap

/**
 * Caché en memoria de URLs firmadas de B2 por clave remota.
 *
 * Extraída de [WorkerStorageProvider] para poder testearla en JVM sin
 * Android/Firebase/OkHttp: es el comportamiento que más impacto tiene en
 * el número de peticiones al Worker (feed y reels firman decenas de URLs).
 *
 * Reglas:
 *  - Se reutiliza una URL solo si le queda más de [minRemainingMs] de vida.
 *    Los ViewModels ya re-firman al detectar expiración, así que este margen
 *    evita servir URLs a punto de caducar a mitad de una reproducción.
 *  - Al borrar un archivo hay que llamar a [evict] (su URL deja de servir).
 *  - Al superar [maxEntries] entradas se limpia entera: re-firmar es barato
 *    y acota el crecimiento en sesiones largas de scroll.
 *  - URLs en blanco nunca se guardan (serían "aciertos" inútiles).
 */
class SignedUrlCache(
    private val minRemainingMs: Long = DEFAULT_MIN_REMAINING_MS,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES
) {
    private data class Entry(val url: String, val expiresAtMs: Long)

    private val entries = ConcurrentHashMap<String, Entry>()

    /** URL vigente para [key] en el instante [nowMs], o null si toca re-firmar. */
    fun get(key: String, nowMs: Long): String? =
        entries[key]?.takeIf { it.expiresAtMs > nowMs + minRemainingMs }?.url

    fun put(key: String, url: String, expiresAtMs: Long) {
        if (url.isBlank()) return
        if (entries.size >= maxEntries) entries.clear()
        entries[key] = Entry(url, expiresAtMs)
    }

    fun evict(key: String) {
        entries.remove(key)
    }

    val size: Int get() = entries.size

    companion object {
        /** 1 h: por debajo de este resto de vida no se reutiliza una URL. */
        const val DEFAULT_MIN_REMAINING_MS: Long = 60L * 60L * 1000L
        const val DEFAULT_MAX_ENTRIES: Int = 512
    }
}
