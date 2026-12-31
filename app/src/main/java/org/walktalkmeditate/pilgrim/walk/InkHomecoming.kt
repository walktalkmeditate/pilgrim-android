// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.walk

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.util.Log
import androidx.core.app.NotificationCompat
import java.time.Duration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import org.walktalkmeditate.pilgrim.MainActivity
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.ink.InkScrollKeeper
import org.walktalkmeditate.pilgrim.core.ink.InkScrollPicture
import org.walktalkmeditate.pilgrim.core.ink.InkScrollShelf
import org.walktalkmeditate.pilgrim.data.WalkRepository
import org.walktalkmeditate.pilgrim.data.entity.Walk
import org.walktalkmeditate.pilgrim.data.units.UnitSystem
import org.walktalkmeditate.pilgrim.data.walk.WalkDistanceCalculator
import org.walktalkmeditate.pilgrim.data.walk.WalkMetricsMath
import org.walktalkmeditate.pilgrim.service.WalkScene
import org.walktalkmeditate.pilgrim.service.WalkTrackingService
import org.walktalkmeditate.pilgrim.service.setWalkScene
import org.walktalkmeditate.pilgrim.ui.walk.WalkFormat
import org.walktalkmeditate.pilgrim.widget.DeepLinkTarget

/**
 * A walk that is over, with Ink on: the walker is back at the house and takes
 * off their hat. A quiet notification of its own, because the walk's goes with
 * the tracker. On iPhone it is the last thing the Live Activity shows
 * (`WalkActivityManager.finish`).
 */
internal class InkHomecoming(private val context: Context, private val repository: WalkRepository, private val shelf: InkScrollShelf) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    /** For as long as the app lives. It goes when another walk begins, when a walk is deleted or archived, and with Ink. */
    suspend fun follow(isWalking: Flow<Boolean>, forgotten: Flow<Int>, isInk: Flow<Boolean>) = coroutineScope {
        launch {
            isWalking.distinctUntilChanged().collectLatest { isOn ->
                if (isOn) return@collectLatest leave()
                // A walk that was thrown away leaves nothing, and one that was saved has come home by now.
                delay(LINGER_MS)
                shelf.tidy(null)
            }
        }
        launch { forgotten.drop(1).collect { leave() } }
        launch { isInk.collect { if (!it) leave() } }
    }

    private fun leave() = manager.cancel(NOTIFICATION_ID)

    /** The walk is saved. Without a picture there is no notification either. */
    suspend fun arrive(walkId: Long) {
        try {
            val look = shelf.look ?: return
            val walk = repository.getWalk(walkId)?.takeIf { it.endTimestamp != null } ?: return
            val kept = shelf.kept(walk.startTimestamp) ?: return
            val tile = InkScrollKeeper.scroll(kept.walk, kept.isImperial, kept.scroll).home()
            val isDark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            val scene = InkScrollPicture.of(tile, kept.walk, shelf, isDark)?.let { WalkScene.of(it, shelf) } ?: return
            val words = words(walk, if (look.isImperial) UnitSystem.Imperial else UnitSystem.Metric)
            // Another one may have begun, or this one may be gone, while it was drawn.
            if (repository.getActiveWalk() != null || repository.getWalk(walkId) == null || !shelf.isOn) return
            WalkTrackingService.createNotificationChannel(context)
            manager.notify(NOTIFICATION_ID, notification(context, walkId, words, scene))
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.w(TAG, "nobody comes home from walk $walkId", t)
        }
    }

    private suspend fun words(walk: Walk, units: UnitSystem): String {
        val events = repository.eventsFor(walk.id)
        val meters = walk.distanceMeters ?: WalkDistanceCalculator.computeDistanceMeters(repository.locationSamplesFor(walk.id), events)
        val millis = WalkMetricsMath.activeDurationMillis(walk, WalkMetricsMath.pauseSpans(walk, events))
        return context.getString(R.string.walk_notification_home_words, WalkFormat.duration(millis), WalkFormat.distance(meters, units))
    }

    companion object {
        private const val TAG = "InkHomecoming"

        /** The walk's own is 1. */
        const val NOTIFICATION_ID = 2
        private const val REQUEST_CODE = 0x1A7
        val STAY: Duration = Duration.ofMinutes(30)
        const val LINGER_MS = 60_000L

        fun notification(context: Context, walkId: Long, words: String, scene: WalkScene): Notification {
            val open = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtras(Bundle().apply {
                    putString(DeepLinkTarget.EXTRA_DEEP_LINK, DeepLinkTarget.DEEP_LINK_WALK_SUMMARY)
                    putLong(DeepLinkTarget.EXTRA_WALK_ID, walkId)
                })
            }
            fun quiet(text: String?) = NotificationCompat.Builder(context, WalkTrackingService.CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle(context.getString(R.string.walk_notification_home))
                .setContentText(text)
                .setSilent(true)
                .setShowWhen(false)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
            return quiet(words)
                .setAutoCancel(true)
                .setTimeoutAfter(STAY.toMillis())
                .setContentIntent(PendingIntent.getActivity(context, REQUEST_CODE, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(quiet(null).build())
                .setWalkScene(context, context.getString(R.string.walk_notification_home_line, words), scene)
                .build()
        }
    }
}
