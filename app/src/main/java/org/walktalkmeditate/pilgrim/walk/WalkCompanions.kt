// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.walk

import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.transformLatest

/**
 * What goes along with a walk in the UI process: bells, voice guide, Seek
 * and the walk audio gates. They come with the first screen, and without
 * one only for a walk that is really being recorded. The wallpaper and the
 * hourly widget start this process too, and an unfinished walk that nobody
 * records any more must not make the voice guide speak.
 */
internal class WalkCompanions(private val start: () -> Unit) {
    private val isStarted = AtomicBoolean(false)

    /** Once per process. False when they are there already. */
    fun start(): Boolean = isStarted.compareAndSet(false, true).also { if (it) start.invoke() }

    /**
     * Returns once a walk is being recorded. The tracker may come back a
     * while after this process, and a walk under way writes to its row, so
     * each change is a reason to look again. In between it looks a few
     * times by itself, for a walker who sits and takes no steps.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun awaitRecording(walks: Flow<Any?>, isRecording: () -> Boolean) {
        walks.transformLatest { walk ->
            if (walk != null) repeat(LOOKS) {
                if (isRecording()) emit(Unit)
                delay(LOOK_MILLIS)
            }
        }.first()
    }

    companion object {
        const val LOOKS = 20
        const val LOOK_MILLIS = 30_000L
    }
}
