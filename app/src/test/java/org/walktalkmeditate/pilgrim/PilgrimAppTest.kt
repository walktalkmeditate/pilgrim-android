// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim

import android.app.ActivityManager
import android.app.AlarmManager
import android.content.ComponentName
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.data.entity.Walk
import org.walktalkmeditate.pilgrim.service.WalkTrackingService

/** The real app, started as the wallpaper, a widget or an alarm starts it, and then by somebody who opens it. */
@RunWith(RobolectricTestRunner::class)
// Instrumented, Mapbox's native calls do nothing. Its library is not there on a computer.
@Config(sdk = [34], application = PilgrimApp::class, instrumentedPackages = ["com.mapbox.common"])
class PilgrimAppTest {
    private val app = ApplicationProvider.getApplicationContext<PilgrimApp>()
    private val repository get() = app.walkRepositoryProvider.get()

    private fun unfinished(): Walk = runBlocking { repository.startWalk(startTimestamp = 1_000) }
    private fun end(walk: Walk) = runBlocking { repository.getWalk(walk.id)?.endTimestamp }

    /** Everything a process does before anybody opens the app. */
    private fun startAgain() = app.onCreate()

    @Test
    fun `a process that nobody opened ends no walk`() {
        val walk = unfinished()
        startAgain()
        Thread.sleep(500)
        assertNull(end(walk))
        assertEquals("and wakes no tracker", 0, shadowOf(app.getSystemService(Context.ALARM_SERVICE) as AlarmManager).scheduledAlarms.count { it.operation != null && shadowOf(it.operation).isBroadcast })
    }

    @Test
    fun `whoever opens the app finds a walk with a dead tracker ended`() {
        val walk = unfinished()
        startAgain()
        assertTrue(app.open())
        assertNotNull(end(walk))
        assertFalse("once per process", app.open())
    }

    @Test
    fun `whoever opens the app while the tracker is on its way back finds the walk going`() {
        val walk = unfinished()
        startAgain()
        shadowOf(app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).setServices(
            listOf(ActivityManager.RunningServiceInfo().apply { service = ComponentName(app, WalkTrackingService::class.java); restarting = 99 }),
        )
        app.open()
        assertNull(end(walk))
    }

    @Test
    fun `sweeps and syncs wait for the first screen`() {
        val work = WorkManager.getInstance(app)
        fun sweeps() = work.getWorkInfosForUniqueWork(SWEEPER).get().count { it.state == WorkInfo.State.ENQUEUED }
        // Another test in this process may have asked for it.
        work.cancelUniqueWork(SWEEPER).result.get()
        startAgain()
        assertEquals(0, sweeps())
        app.open()
        assertEquals(1, sweeps())
    }

    private companion object { const val SWEEPER = "orphan-recording-sweeper" }
}
