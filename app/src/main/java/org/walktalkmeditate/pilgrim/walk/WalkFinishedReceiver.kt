// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.walk

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Tells the UI process that `:tracker` finished a walk. The counter, the
 * widget and transcription all run in the UI process. If that process dies
 * during a walk the system restarts it, usually within a second but later
 * when memory is short, and a walk finished from the notification before
 * then ended with nothing there to see it. The system starts the process
 * to deliver this.
 *
 * Only an app-internal, explicit broadcast reaches it (not exported).
 */
@AndroidEntryPoint
class WalkFinishedReceiver : BroadcastReceiver() {

    @Inject lateinit var finalizationObserver: WalkFinalizationObserver
    @Inject internal lateinit var homecoming: InkHomecoming

    override fun onReceive(context: Context, intent: Intent) {
        val walkId = intent.getLongExtra(EXTRA_WALK_ID, NO_WALK)
        if (walkId == NO_WALK) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            launch { homecoming.arrive(walkId) }
            try {
                // In a live process the observer sees the walk end for
                // itself, and the recorder has a last take to save first.
                delay(LIVE_OBSERVER_HEAD_START_MS)
                withTimeoutOrNull(HOLD_PROCESS_MS) { finalizationObserver.finalizeIfMissed(walkId).join() }
                    ?: Log.w(TAG, "walk $walkId is still finalizing; letting go of the process")
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val TAG = "WalkFinishedReceiver"
        private const val NO_WALK = -1L
        private const val LIVE_OBSERVER_HEAD_START_MS = 3_000L

        /** Room for the counter's POST and the read after it; the system allows a background receiver 60 s. */
        private const val HOLD_PROCESS_MS = 25_000L

        internal const val EXTRA_WALK_ID = "org.walktalkmeditate.pilgrim.walk.EXTRA_FINISHED_WALK_ID"

        fun announce(context: Context, walkId: Long) {
            context.sendBroadcast(
                Intent(context, WalkFinishedReceiver::class.java).putExtra(EXTRA_WALK_ID, walkId),
            )
        }
    }
}
