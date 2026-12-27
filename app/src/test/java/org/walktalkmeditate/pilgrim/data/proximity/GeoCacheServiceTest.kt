// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.data.proximity

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.data.FakePreferencesDataStore
import org.walktalkmeditate.pilgrim.data.share.DeviceTokenSource

/**
 * The queue of stones and whispers left without a network. The UI and `:tracker` processes each
 * build a [GeoCacheService] over the same file, so the tests give two services one store.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class GeoCacheServiceTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val store = FakePreferencesDataStore()
    private val server = FakeServer()
    private var now = 1_000_000L

    private fun service() = GeoCacheService(
        context = context,
        store = store,
        httpClient = OkHttpClient.Builder().addInterceptor(server).build(),
        deviceTokenStore = object : DeviceTokenSource {
            override suspend fun getToken(): String = "device-token"
        },
        json = Json { ignoreUnknownKeys = true },
        clock = { now },
    )

    private fun stone(latitude: Double) = PendingPlacement(
        type = PendingPlacement.PlacementType.Stone,
        latitude = latitude,
        longitude = -122.3,
        payload = "{}",
        timestampMs = now,
    )

    @Test
    fun `a queued stone is posted once and leaves the queue`() = runBlocking {
        val service = service()
        service.enqueuePending(stone(1.0))

        service.syncPendingPlacements()
        service.syncPendingPlacements()

        assertEquals(listOf(1.0), server.posted)
    }

    @Test
    fun `a stone the server did not take stays queued`() = runBlocking {
        val service = service()
        service.enqueuePending(stone(1.0))
        service.enqueuePending(stone(2.0))
        server.refuse += 1.0

        service.syncPendingPlacements()
        server.refuse.clear()
        service.syncPendingPlacements()

        assertEquals(listOf(2.0, 1.0), server.posted)
    }

    @Test
    fun `a stone left while the queue is being posted is kept`() = runBlocking {
        val service = service()
        service.enqueuePending(stone(1.0))
        server.holdNextPost()
        val sync = launch(Dispatchers.IO) { service.syncPendingPlacements() }
        server.awaitHeldPost()

        service.enqueuePending(stone(2.0))
        server.release()
        sync.join()
        service.syncPendingPlacements()

        assertEquals(listOf(1.0, 2.0), server.posted)
    }

    @Test
    fun `two processes posting at once send a stone once`() = runBlocking {
        val ui = service()
        val tracker = service()
        ui.enqueuePending(stone(1.0))
        server.holdNextPost()
        val first = launch(Dispatchers.IO) { ui.syncPendingPlacements() }
        server.awaitHeldPost()

        withTimeout(TIMEOUT_MS) { tracker.syncPendingPlacements() }
        server.release()
        first.join()

        assertEquals(listOf(1.0), server.posted)
    }

    @Test
    fun `a stone already posted is not posted again after the walk ends mid-queue`() = runBlocking {
        val service = service()
        service.enqueuePending(stone(1.0))
        service.enqueuePending(stone(2.0))
        server.hold(latitude = 2.0)
        val sync = launch(Dispatchers.IO) { service.syncPendingPlacements() }
        server.awaitHeldPost()

        sync.cancelAndJoin()
        server.release()
        service.syncPendingPlacements()

        assertEquals("the first stone", 1, server.posted.count { it == 1.0 })
    }

    @Test
    fun `a stone older than a week is dropped`() = runBlocking {
        val service = service()
        service.enqueuePending(stone(1.0))
        now += PendingPlacement.TTL_MS

        service.syncPendingPlacements()
        now -= PendingPlacement.TTL_MS
        service.syncPendingPlacements()

        assertEquals(emptyList<Double>(), server.posted)
    }

    /** Answers posts by the latitude they carry. */
    private class FakeServer : Interceptor {
        val posted: MutableList<Double> = CopyOnWriteArrayList()
        val refuse: MutableSet<Double> = ConcurrentHashMap.newKeySet()
        @Volatile private var held: (Double) -> Boolean = { false }
        @Volatile private var reached = CompletableDeferred<Unit>()
        @Volatile private var gate = CountDownLatch(0)

        fun holdNextPost() = holdWhere { true }

        fun hold(latitude: Double) = holdWhere { it == latitude }

        private fun holdWhere(matches: (Double) -> Boolean) {
            reached = CompletableDeferred()
            gate = CountDownLatch(1)
            held = matches
        }

        suspend fun awaitHeldPost() = withTimeout(TIMEOUT_MS) { reached.await() }

        fun release() = gate.countDown()

        override fun intercept(chain: Interceptor.Chain): Response {
            val body = Buffer().also { chain.request().body!!.writeTo(it) }.readUtf8()
            val latitude = Json.parseToJsonElement(body).jsonObject.getValue("latitude").jsonPrimitive.content.toDouble()
            if (held(latitude)) {
                held = { false }
                reached.complete(Unit)
                gate.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)
            }
            if (chain.call().isCanceled()) throw IOException("Canceled")
            val taken = latitude !in refuse
            if (taken) posted += latitude
            return Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(if (taken) 201 else 503)
                .message("")
                .body("{}".toResponseBody("application/json".toMediaType()))
                .build()
        }
    }

    private companion object {
        const val TIMEOUT_MS = 5_000L
    }
}
