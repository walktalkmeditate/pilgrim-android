// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.walk

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.walktalkmeditate.pilgrim.data.recovery.WalkRecoveryRepository
import org.walktalkmeditate.pilgrim.domain.isInProgress
import org.walktalkmeditate.pilgrim.service.WalkTrackingService

/**
 * Ends the walks nobody records any more: those the system killed (swipe
 * from Recents, force stop, low memory) without a Finish. iOS does the
 * same at launch (`WalkSessionGuard.recoverIfNeeded`).
 *
 * Only for somebody who opens the app. The wallpaper, the widget, an
 * alarm and a broadcast start this process as well, and often right after
 * the system killed both processes in the middle of a walk, while the
 * tracker is still on its way back. What looks abandoned then may be a
 * walk that goes on.
 */
class WalkRecovery internal constructor(
    private val controller: WalkController, private val recovered: WalkRecoveryRepository, private val isTrackerExpected: () -> Boolean,
) {
    @Inject constructor(@ApplicationContext context: Context, controller: WalkController, recovered: WalkRecoveryRepository) :
        this(controller, recovered, { WalkTrackingService.isExpected(context) })

    /**
     * Blocks, because the banner and the walk's end must be there before
     * the first screen reads them. It is one SELECT and mostly nothing more.
     */
    fun recover() {
        if (isTrackerExpected()) {
            Log.i(TAG, "the tracker is there or on its way, no walk is ended")
            return
        }
        try {
            val walkId = runBlocking {
                controller.recoverStaleWalks()?.also {
                    // The state follows the database. A screen that still finds the walk going would open it.
                    withTimeoutOrNull(SETTLE_MILLIS) { controller.state.first { state -> !state.isInProgress } }
                }
            } ?: return
            recovered.markRecoveredBlocking(walkId)
            Log.i(TAG, "ended walk=$walkId, which nobody records any more")
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            Log.w(TAG, "recovery failed", t)
        }
    }

    private companion object {
        const val TAG = "WalkRecovery"
        const val SETTLE_MILLIS = 1_000L
    }
}
