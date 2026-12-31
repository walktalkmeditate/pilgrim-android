// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.wallpaper

import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import android.view.WindowManager
import androidx.core.content.getSystemService
import org.walktalkmeditate.pilgrim.core.ink.InkWallPage

/** The way from Settings to Android's own preview, where the wallpaper is chosen or not. */
internal object InkWallpaper {
    fun canChoose(context: Context): Boolean {
        val manager = context.getSystemService<WallpaperManager>() ?: return false
        return context.packageManager.hasSystemFeature(PackageManager.FEATURE_LIVE_WALLPAPER) && manager.isWallpaperSupported && manager.isSetWallpaperAllowed
    }

    /** Straight to the preview, or to the list of live wallpapers where a phone does not have the first. */
    fun ways(context: Context): List<Intent> = listOf(
        Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
            .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(context, InkWallpaperService::class.java)),
        Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER),
    )

    /** False when the phone has neither. */
    fun choose(context: Context): Boolean = ways(context).any { way ->
        try {
            context.startActivity(way)
            true
        } catch (e: ActivityNotFoundException) {
            Log.i(TAG, "No ${way.action}", e)
            false
        } catch (e: SecurityException) {
            Log.w(TAG, "Not allowed: ${way.action}", e)
            false
        }
    }

    /** The page for the whole screen, behind the bars too. */
    fun page(context: Context): InkWallPage? {
        val windows = context.getSystemService<WindowManager>() ?: return null
        val metrics = android.util.DisplayMetrics()
        @Suppress("DEPRECATION")
        windows.defaultDisplay.getRealMetrics(metrics)
        return if (metrics.widthPixels > 0 && metrics.heightPixels > 0) InkWallPage(metrics.widthPixels, metrics.heightPixels) else null
    }

    private const val TAG = "InkWallpaper"
}
