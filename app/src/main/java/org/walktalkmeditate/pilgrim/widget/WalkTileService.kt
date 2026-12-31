// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.widget

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import org.walktalkmeditate.pilgrim.MainActivity
import org.walktalkmeditate.pilgrim.service.WalkTrackingService

/**
 * One touch to set off, from the Quick Settings, with Ink on or off. It opens
 * the walk screen, ready to begin, or with the walk that is on. It starts
 * nothing by itself, because a pocket could press it. Before the app was ever
 * set up, the setup comes first and the walk screen after it
 * (`deepLinkWaits`).
 */
class WalkTileService : TileService() {
    override fun onStartListening() {
        val tile = qsTile ?: return
        tile.state = state(this)
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(pending(this))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent(this))
        }
    }

    internal companion object {
        private const val REQUEST_CODE = 0x7A1

        fun state(context: Context): Int = if (WalkTrackingService.isFgsAlive(context)) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE

        fun intent(context: Context): Intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(DeepLinkTarget.EXTRA_DEEP_LINK, DeepLinkTarget.DEEP_LINK_ACTIVE_WALK)
        }

        /** Android 14 and later take nothing else. */
        fun pending(context: Context): PendingIntent =
            PendingIntent.getActivity(context, REQUEST_CODE, intent(context), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
