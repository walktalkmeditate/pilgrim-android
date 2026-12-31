// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.walk

import android.app.AlarmManager
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.core.flags.FixedReleaseFlags
import org.walktalkmeditate.pilgrim.data.entity.WalkEvent
import org.walktalkmeditate.pilgrim.data.units.FakeUnitsPreferencesRepository
import org.walktalkmeditate.pilgrim.domain.WalkEventType
import org.walktalkmeditate.pilgrim.domain.WalkState
import org.walktalkmeditate.pilgrim.domain.isInProgress
import org.walktalkmeditate.pilgrim.walk.honor.HonorHarness

/** A start whose walk `:tracker` is slow to save: it may still land, so it is neither cancelled nor failed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class UiWalkControllerStartTest {

    @get:Rule val folder = TemporaryFolder()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var h: HonorHarness

    @Before
    fun setUp() {
        h = HonorHarness(folder.root)
    }

    @After
    fun tearDown() {
        runBlocking { scope.coroutineContext[Job]!!.cancelAndJoin() }
        h.close()
    }

    private fun controller(awaitMillis: Long) = UiWalkController(
        repository = h.repository,
        actionPublisher = WalkActionPublisher(app),
        watchdog = WalkTrackingWatchdog(app),
        scope = scope,
        releaseFlags = FixedReleaseFlags(honor = true),
        unitsPreferences = FakeUnitsPreferencesRepository(),
    ).apply { startAwaitTimeoutMillis = awaitMillis }

    private fun armedWatchdog(): ComponentName? =
        shadowOf(app.getSystemService(AlarmManager::class.java)).peekNextScheduledAlarm()
            ?.let { shadowOf(it.operation).savedIntent.component }

    @Test
    fun `a start the tracker has not answered in time says so, rather than cancelling its caller`() = runBlocking {
        val failure = runCatching { controller(awaitMillis = 50L).startWalk(intention = null) }.exceptionOrNull()

        assertTrue("was $failure", failure is WalkStartTimeoutException)
    }

    @Test
    fun `a start that is slow to land already has its watchdog`() = runBlocking {
        runCatching { controller(awaitMillis = 50L).startWalk(intention = null) }

        assertEquals(ComponentName(app, WatchdogReceiver::class.java), armedWatchdog())
    }

    @Test
    fun `a start the system refuses arms no watchdog`() = runBlocking {
        val refusing = object : android.content.ContextWrapper(app) {
            override fun startForegroundService(service: Intent): ComponentName? = error("not allowed to start in the background")
        }
        val ui = UiWalkController(
            repository = h.repository,
            actionPublisher = WalkActionPublisher(refusing),
            watchdog = WalkTrackingWatchdog(app),
            scope = scope,
            releaseFlags = FixedReleaseFlags(honor = true),
            unitsPreferences = FakeUnitsPreferencesRepository(),
        )

        assertTrue(runCatching { ui.startWalk(intention = null) }.exceptionOrNull() is IllegalStateException)
        assertNull(armedWatchdog())
    }

    @Test
    fun `a walk that lands in time is returned, with its watchdog armed`() = runBlocking {
        val started = async(start = CoroutineStart.UNDISPATCHED) { controller(awaitMillis = 30_000L).startWalk(intention = "slowly") }
        val walk = h.controller.startWalk(intention = "slowly")

        assertEquals(walk.id, started.await().id)
        assertEquals(ComponentName(app, WatchdogReceiver::class.java), armedWatchdog())
    }

    @Test
    fun `a walk an older version left paused is Active on screen`() = runBlocking {
        val walk = h.repository.startWalk(startTimestamp = 1_000L)
        h.repository.recordEvent(WalkEvent(walkId = walk.id, timestamp = 2_000L, eventType = WalkEventType.PAUSED))

        val shown = withTimeout(10_000L) { controller(awaitMillis = 50L).state.first { it.isInProgress } }

        assertTrue("was $shown", shown is WalkState.Active)
    }
}
