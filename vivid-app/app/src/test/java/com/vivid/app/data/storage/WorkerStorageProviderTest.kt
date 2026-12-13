package com.vivid.app.data.storage

import android.app.Application
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GetTokenResult
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Tests HTTP del proveedor contra un MockWebServer local: la caché de
 * URLs firmadas, la firma en lote y la degradación a firma individual
 * cuando el Worker aún no tiene /storage/sign-batch. Sin red real ni
 * Firebase real (Auth va mockeado como en el resto de la suite).
 *
 * Robolectric (SDK 34): en JVM pura, los stubs de android.jar rompen la
 * inicialización de FirebasePerf (NetworkRequestMetricBuilder usa
 * android.os.Bundle real). Con el framework real eso no ocurre.
 *
 * Application base (no VividApplication): nuestro onCreate llama a
 * FirebaseCrashlytics.getInstance() y en Robolectric no hay FirebaseApp
 * inicializado ("Default FirebaseApp is not initialized"). Este test solo
 * necesita el framework + MockWebServer; FirebaseAuth va mockeado.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class WorkerStorageProviderTest {

    private lateinit var server: MockWebServer
    private lateinit var provider: WorkerStorageProvider

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()

        val tokenResult = mockk<GetTokenResult> {
            every { token } returns "test-token"
        }
        val user = mockk<FirebaseUser> {
            every { getIdToken(any()) } returns Tasks.forResult(tokenResult)
        }
        val auth = mockk<FirebaseAuth> {
            every { currentUser } returns user
        }
        provider = WorkerStorageProvider(server.url("/").toString(), auth)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun jsonResponse(body: String): MockResponse =
        MockResponse()
            .setResponseCode(200)
            .setHeader("Content-Type", "application/json")
            .setBody(body)

    private fun expiresAtSec(): Long = System.currentTimeMillis() / 1000 + 604_800

    @Test
    fun `second sign is served from cache without another request`() = runBlocking {
        server.enqueue(
            jsonResponse(
                """{"signedUrl":"https://b2.example/reels/u1/a.mp4?Authorization=t1","expiresAt":${expiresAtSec()}}"""
            )
        )

        val first = provider.signDownloadUrl("reels/u1/a.mp4")
        val second = provider.signDownloadUrl("reels/u1/a.mp4")

        assertEquals("https://b2.example/reels/u1/a.mp4?Authorization=t1", first)
        assertEquals(first, second)
        assertEquals(1, server.requestCount)

        val request = server.takeRequest()
        assertEquals("/storage/sign", request.path)
        assertEquals("Bearer test-token", request.getHeader("Authorization"))
    }

    @Test
    fun `batch sign resolves many keys with a single request and caches them`() = runBlocking {
        server.enqueue(
            jsonResponse(
                """
                {"urls":{
                  "posts/u1/a.jpg":"https://b2.example/posts/u1/a.jpg?Authorization=t1",
                  "reels/u1/b.mp4":"https://b2.example/reels/u1/b.mp4?Authorization=t2"
                },"errors":{},"expiresAt":${expiresAtSec()}}
                """.trimIndent()
            )
        )

        val signed = provider.signDownloadUrls(listOf("posts/u1/a.jpg", "reels/u1/b.mp4"))

        assertEquals(2, signed.size)
        assertTrue(signed["posts/u1/a.jpg"]!!.contains("posts/u1/a.jpg"))
        assertTrue(signed["reels/u1/b.mp4"]!!.contains("reels/u1/b.mp4"))
        assertEquals(1, server.requestCount)
        assertEquals("/storage/sign-batch", server.takeRequest().path)

        // Segunda tanda: todo caché, cero peticiones nuevas.
        val again = provider.signDownloadUrls(listOf("posts/u1/a.jpg", "reels/u1/b.mp4"))
        assertEquals(signed, again)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `batch failure degrades to individual signing`() = runBlocking {
        // Worker viejo sin el endpoint (404) y luego las firmas individuales.
        server.enqueue(
            MockResponse()
                .setResponseCode(404)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"error":"Not found"}""")
        )
        server.enqueue(
            jsonResponse(
                """{"signedUrl":"https://b2.example/posts/u1/a.jpg?Authorization=t1","expiresAt":${expiresAtSec()}}"""
            )
        )
        server.enqueue(
            jsonResponse(
                """{"signedUrl":"https://b2.example/reels/u1/b.mp4?Authorization=t2","expiresAt":${expiresAtSec()}}"""
            )
        )

        val signed = provider.signDownloadUrls(listOf("posts/u1/a.jpg", "reels/u1/b.mp4"))

        assertEquals(2, signed.size)
        assertEquals(3, server.requestCount)
        assertEquals("/storage/sign-batch", server.takeRequest().path)
        assertEquals("/storage/sign", server.takeRequest().path)
        assertEquals("/storage/sign", server.takeRequest().path)
    }
}
