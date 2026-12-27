// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.walk

import android.app.Application
import android.content.ComponentName
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WalkFinishedReceiverTest {

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val receiver = ComponentName(context, WalkFinishedReceiver::class.java)

    @Test
    fun `a finished walk is announced to the receiver by name`() {
        WalkFinishedReceiver.announce(context, walkId = 42L)

        val sent = shadowOf(context).broadcastIntents.single()
        assertEquals(receiver, sent.component)
        assertEquals(42L, sent.getLongExtra(WalkFinishedReceiver.EXTRA_WALK_ID, -1L))
    }

    @Test
    fun `the receiver runs in the UI process and only this app can reach it`() {
        val info = context.packageManager.getReceiverInfo(receiver, 0)

        assertEquals(context.packageName, info.processName)
        assertFalse(info.exported)
    }
}
