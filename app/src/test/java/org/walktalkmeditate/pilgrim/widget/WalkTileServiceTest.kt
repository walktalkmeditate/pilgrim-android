// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.widget

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.MainActivity
import org.walktalkmeditate.pilgrim.service.WalkTrackingService

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 34], application = Application::class)
class WalkTileServiceTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val service = Robolectric.buildService(WalkTileService::class.java).create().get()

    private fun tracker(isThere: Boolean) = shadowOf(context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).setServices(
        if (!isThere) emptyList() else listOf(ActivityManager.RunningServiceInfo().apply { service = ComponentName(context, WalkTrackingService::class.java); foreground = true }),
    )

    @Test
    @Config(sdk = [28])
    fun `a touch opens the walk screen and starts nothing`() {
        service.onClick()

        val opened = shadowOf(context).nextStartedActivity
        assertEquals(ComponentName(context, MainActivity::class.java), opened.component)
        assertEquals(DeepLinkTarget.ActiveWalk, DeepLinkTarget.parse(opened))
        assertTrue(opened.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertNull("no walk begins", shadowOf(context).nextStartedService)
    }

    /** Robolectric cannot take the touch itself there. */
    @Test
    @Config(sdk = [34])
    fun `from Android 14 on it is the same`() {
        assertTrue(WalkTileService.intent(context).filterEquals(shadowOf(WalkTileService.pending(context)).savedIntent))
        assertEquals(DeepLinkTarget.ActiveWalk, DeepLinkTarget.parse(shadowOf(WalkTileService.pending(context)).savedIntent))
    }

    @Test
    fun `it is lit while a walk is on`() {
        assertEquals(Tile.STATE_INACTIVE, WalkTileService.state(context.also { tracker(isThere = false) }))
        assertEquals(Tile.STATE_ACTIVE, WalkTileService.state(context.also { tracker(isThere = true) }))
    }

    @Test
    fun `the phone finds it, and only the phone may use it`() {
        val found = context.packageManager.queryIntentServices(Intent(TileService.ACTION_QS_TILE), PackageManager.GET_META_DATA).single { it.serviceInfo.packageName == context.packageName }
        assertEquals(WalkTileService::class.java.name, found.serviceInfo.name)
        assertEquals("Walk", found.loadLabel(context.packageManager).toString())
        assertEquals("android.permission.BIND_QUICK_SETTINGS_TILE", found.serviceInfo.permission)
        assertEquals(context.packageName, found.serviceInfo.processName)
    }
}
