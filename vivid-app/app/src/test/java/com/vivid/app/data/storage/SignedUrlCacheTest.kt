package com.vivid.app.data.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * La caché de URLs firmadas decide cuántas peticiones POST /storage/sign
 * hace la app: si reutilizara URLs caducadas, el feed mostraría vídeos
 * rotos; si nunca reutilizara, volveríamos al problema de red redundante.
 */
class SignedUrlCacheTest {

    private val hourMs = 60L * 60L * 1000L

    @Test fun `fresh url is reused`() {
        val cache = SignedUrlCache()
        val now = 1_700_000_000_000L
        cache.put("reels/u1/a.mp4", "https://b2.example/a?Authorization=x", now + 7 * 24 * hourMs)

        assertEquals(
            "https://b2.example/a?Authorization=x",
            cache.get("reels/u1/a.mp4", now)
        )
    }

    @Test fun `url expiring within the safety margin is not reused`() {
        val cache = SignedUrlCache()
        val now = 1_700_000_000_000L
        // Le quedan 30 min: menos que el margen de 1 h, toca re-firmar.
        cache.put("reels/u1/a.mp4", "url-corta", now + 30 * 60 * 1000L)

        assertNull(cache.get("reels/u1/a.mp4", now))
    }

    @Test fun `expired url is not reused`() {
        val cache = SignedUrlCache()
        val now = 1_700_000_000_000L
        cache.put("posts/u1/a.jpg", "url-vieja", now - 1000L)

        assertNull(cache.get("posts/u1/a.jpg", now))
    }

    @Test fun `unknown key misses`() {
        val cache = SignedUrlCache()
        assertNull(cache.get("stories/u1/nunca-vista.jpg", 1_700_000_000_000L))
    }

    @Test fun `blank urls are never stored`() {
        val cache = SignedUrlCache()
        val now = 1_700_000_000_000L
        cache.put("avatars/u1/a.jpg", "", now + 24 * hourMs)
        cache.put("avatars/u1/b.jpg", "   ", now + 24 * hourMs)

        assertEquals(0, cache.size)
        assertNull(cache.get("avatars/u1/a.jpg", now))
    }

    @Test fun `evict removes the entry`() {
        val cache = SignedUrlCache()
        val now = 1_700_000_000_000L
        cache.put("avatars/u1/a.jpg", "url", now + 24 * hourMs)
        cache.evict("avatars/u1/a.jpg")

        assertNull(cache.get("avatars/u1/a.jpg", now))
        assertEquals(0, cache.size)
    }

    @Test fun `put overwrites previous url for the same key`() {
        val cache = SignedUrlCache()
        val now = 1_700_000_000_000L
        cache.put("reels/u1/a.mp4", "url-vieja", now + 2 * hourMs)
        cache.put("reels/u1/a.mp4", "url-nueva", now + 24 * hourMs)

        assertEquals("url-nueva", cache.get("reels/u1/a.mp4", now))
        assertEquals(1, cache.size)
    }

    @Test fun `cache clears itself when full`() {
        val cache = SignedUrlCache(maxEntries = 2)
        val now = 1_700_000_000_000L
        val far = now + 24 * hourMs
        cache.put("k1", "u1", far)
        cache.put("k2", "u2", far)
        // Al llegar la tercera entrada con la caché llena (2) se limpia
        // entera antes de guardar: tamaño final 1, solo la última.
        cache.put("k3", "u3", far)

        assertEquals(1, cache.size)
        assertEquals("u3", cache.get("k3", now))
        assertNull(cache.get("k1", now))
    }
}
