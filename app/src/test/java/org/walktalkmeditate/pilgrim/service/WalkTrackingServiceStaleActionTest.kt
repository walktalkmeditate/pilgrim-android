// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.service

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * A notification an older version posted can still carry its Pause button.
 * The service is attached but not created, so nothing Hilt injects is there:
 * an action that reached for the controller would throw.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WalkTrackingServiceStaleActionTest {

    @Test
    fun `a Pause tapped on an older version's notification leaves no service behind`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val service = Robolectric.buildService(WalkTrackingService::class.java).get()
        val stale = Intent(context, WalkTrackingService::class.java)
            .setAction("org.walktalkmeditate.pilgrim.service.WalkTrackingService.PAUSE")

        service.onStartCommand(stale, 0, 1)

        assertTrue(shadowOf(service).isStoppedBySelf)
    }
}
