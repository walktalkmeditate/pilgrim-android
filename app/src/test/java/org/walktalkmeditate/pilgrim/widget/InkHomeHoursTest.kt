// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.widget

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class InkHomeHoursTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() = WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().build())

    private fun work(hour: String) = WorkManager.getInstance(context).getWorkInfosForUniqueWork(InkHomeHours.name(Instant.parse(hour))).get()

    @Test
    fun `the widget is drawn again when the next hour begins, once`() {
        val hours = InkHomeHours(context)
        hours.next(Instant.parse("2026-12-28T13:20:00Z"))
        hours.next(Instant.parse("2026-12-28T13:59:59Z"))
        assertEquals(listOf(40 * 60_000L + 5_000), work("2026-12-28T14:00:00Z").map { it.initialDelayMillis })
    }

    /** Work that takes the place of itself is canceled in the middle of what it does. */
    @Test
    fun `whoever is drawing this hour asks for the next without being stopped`() {
        val hours = InkHomeHours(context)
        hours.next(Instant.parse("2026-12-28T13:20:00Z"))
        hours.next(Instant.parse("2026-12-28T14:00:05Z"))
        assertEquals(1, work("2026-12-28T14:00:00Z").count { !it.state.isFinished })
        assertEquals(1, work("2026-12-28T15:00:00Z").count { !it.state.isFinished })
    }
}
