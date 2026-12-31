// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.walk

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.walktalkmeditate.pilgrim.data.WalkRepository
import org.walktalkmeditate.pilgrim.service.WalkTrackingService

/**
 * Broadcast handler for [WalkTrackingWatchdog]'s periodic alarm. Runs
 * in the UI process. Decides whether to revive the tracker FGS based
 * on the cross-process FGS-alive check and the persisted active walk
 * row in Room. Always re-schedules itself if a walk is still active,
 * so revival attempts continue at [WalkTrackingWatchdog.INTERVAL_MS]
 * cadence until the user finishes / discards the walk.
 *
 * Why a `goAsync` coroutine instead of inline work in `onReceive`:
 * Room reads + service start can suspend, and broadcast receivers
 * have a ~10s onReceive budget on Android. The
 * `BroadcastReceiver.PendingResult.finish()` hold-open mechanism is
 * the documented way to do bounded async work.
 */
@AndroidEntryPoint
class WatchdogReceiver : BroadcastReceiver() {

    @Inject lateinit var repository: WalkRepository

    @Inject lateinit var watchdog: WalkTrackingWatchdog

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != WalkTrackingWatchdog.ACTION_WATCHDOG_CHECK) return
        val pending = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                handleCheck(context)
            } catch (t: Throwable) {
                Log.w(TAG, "watchdog onReceive failed", t)
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun handleCheck(context: Context) {
        val activeWalk = repository.getActiveWalk()
        if (activeWalk == null) {
            // The walk completed or was discarded — but our cancel()
            // path may have lost the race against this alarm firing.
            // Nothing to revive; do not re-schedule.
            Log.i(TAG, "watchdog: no active walk, stopping")
            return
        }
        val fgsAlive = WalkTrackingService.isFgsAlive(context)
        if (fgsAlive) {
            Log.i(TAG, "watchdog: FGS alive, walk=${activeWalk.id} healthy")
            watchdog.lastSeenAlive = System.currentTimeMillis()
        } else {
            Log.w(TAG, "watchdog: FGS dead but walk=${activeWalk.id} still active, reviving")
            try {
                val startIntent = Intent(context, WalkTrackingService::class.java).apply {
                    action = WalkTrackingService.ACTION_START
                    // Omit EXTRA_FRESH_START — this is a revival path,
                    // not a UI-initiated fresh start. Service's
                    // startTracking treats no-fresh-start as a
                    // restoreActiveWalk + resume-pipeline flow.
                }
                ContextCompat.startForegroundService(context, startIntent)
            } catch (t: Throwable) {
                Log.w(TAG, "watchdog: startForegroundService failed", t)
            }
        }
        // Chain the next check. A walk that has been silent for hours is
        // given up here, but never ended: that is for whoever opens the
        // app next ([WalkRecovery]). Before that moved out of the process
        // start, this very alarm ended such a walk by starting the process,
        // and without a limit it would now ring until then.
        val lastSign = lastSign(repository.lastLocationSampleFor(activeWalk.id)?.timestamp, activeWalk.startTimestamp, watchdog.lastSeenAlive)
        if (keepsWatching(fgsAlive, lastSign, System.currentTimeMillis())) {
            watchdog.schedule()
        } else {
            Log.w(TAG, "watchdog: walk=${activeWalk.id} silent since $lastSign, no longer watching")
        }
    }

    internal companion object {
        private const val TAG = "WatchdogReceiver"
        private const val PATIENCE_MS = 6L * 60L * 60L * 1000L

        /** A walk that rests leaves no places, only a tracker that was [seenAlive]. */
        fun lastSign(place: Long?, start: Long, seenAlive: Long): Long = maxOf(place ?: 0, start, seenAlive)

        /** While the tracker is there always, however long somebody rests, and without it for [PATIENCE_MS]. */
        fun keepsWatching(isFgsAlive: Boolean, lastSign: Long, now: Long): Boolean = isFgsAlive || now - lastSign < PATIENCE_MS
    }
}
