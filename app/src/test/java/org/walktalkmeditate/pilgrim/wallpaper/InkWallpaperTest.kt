// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.wallpaper

import android.app.Activity
import android.app.Application
import android.app.WallpaperInfo
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.service.wallpaper.WallpaperService
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.core.ink.InkWallMotion.Behind

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class InkWallpaperTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `the phone finds it among its live wallpapers`() {
        val found = context.packageManager.queryIntentServices(Intent(WallpaperService.SERVICE_INTERFACE), PackageManager.GET_META_DATA).single { it.serviceInfo.packageName == context.packageName }
        assertEquals(android.Manifest.permission.BIND_WALLPAPER, found.serviceInfo.permission)
        val info = WallpaperInfo(context, found)
        assertEquals("Path", info.loadLabel(context.packageManager).toString())
        assertTrue(info.loadDescription(context.packageManager).isNotEmpty())
        assertNotNull(info.loadThumbnail(context.packageManager))
    }

    @Test
    fun `it goes straight to the preview, and to the list where there is none`() {
        val (straight, list) = InkWallpaper.ways(context)
        assertEquals(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER, straight.action)
        @Suppress("DEPRECATION")
        assertEquals(ComponentName(context, InkWallpaperService::class.java), straight.getParcelableExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT))
        assertEquals(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER, list.action)
    }

    @Test
    fun `without either it says so`() {
        shadowOf(context as Application).checkActivities(true)
        assertFalse(InkWallpaper.choose(Robolectric.buildActivity(Activity::class.java).get()))
    }

    @Test
    fun `a phone without live wallpapers is not offered one`() {
        val packages = shadowOf(context.packageManager)
        shadowOf(WallpaperManager.getInstance(context)).setIsSetWallpaperAllowed(true)
        shadowOf(WallpaperManager.getInstance(context)).setIsWallpaperSupported(true)
        packages.setSystemFeature(PackageManager.FEATURE_LIVE_WALLPAPER, false)
        assertFalse(InkWallpaper.canChoose(context))
        packages.setSystemFeature(PackageManager.FEATURE_LIVE_WALLPAPER, true)
        assertTrue(InkWallpaper.canChoose(context))
        shadowOf(WallpaperManager.getInstance(context)).setIsSetWallpaperAllowed(false)
        assertFalse(InkWallpaper.canChoose(context))
    }

    @Test
    fun `it knows which screens it is behind`() {
        assertEquals(Behind.HOME, InkWallpaperService.behind(WallpaperManager.FLAG_SYSTEM))
        assertEquals(Behind.LOCK, InkWallpaperService.behind(WallpaperManager.FLAG_LOCK))
        assertEquals(Behind.BOTH, InkWallpaperService.behind(WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK))
        assertEquals("nothing said", Behind.BOTH, InkWallpaperService.behind(0))
    }
}
