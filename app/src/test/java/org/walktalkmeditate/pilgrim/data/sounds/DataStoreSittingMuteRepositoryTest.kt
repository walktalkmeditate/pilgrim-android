// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.data.sounds

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.di.DataStoreModule
import org.walktalkmeditate.pilgrim.domain.WalkAccumulator
import org.walktalkmeditate.pilgrim.domain.WalkState

/** Against the production store, which `:tracker` reads too. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DataStoreSittingMuteRepositoryTest {

    private val context: Application = ApplicationProvider.getApplicationContext()

    /** One process: its store and repository, gone when [block] returns. */
    private suspend fun inProcess(block: suspend (SittingMuteRepository) -> Unit) {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            block(DataStoreSittingMuteRepository(DataStoreModule.multiProcessPreferences(context, scope), scope))
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
    }

    private suspend fun StateFlow<Long?>.await(sitting: Long?) =
        withTimeout(AWAIT_MS) { first { it == sitting } }

    @Test
    fun `a tap mutes the soundscape and pauses the guide, and the next tap brings both back`() = runBlocking {
        inProcess { mute ->
            mute.toggle(SITTING)
            mute.mutedSoundscape.await(SITTING)
            mute.pausedGuide.await(SITTING)

            mute.toggle(SITTING)
            mute.mutedSoundscape.await(null)
            mute.pausedGuide.await(null)
        }
    }

    @Test
    fun `a mute left from an earlier sitting is replaced, not lifted, by a tap in this one`() = runBlocking {
        inProcess { mute ->
            mute.toggle(SITTING)
            mute.toggle(NEXT_SITTING)

            mute.mutedSoundscape.await(NEXT_SITTING)
            mute.pausedGuide.await(NEXT_SITTING)
        }
    }

    @Test
    fun `picking another soundscape lifts its mute and leaves the guide paused, as iOS does (pilgrim-ios #136)`() = runBlocking {
        inProcess { mute ->
            mute.toggle(SITTING)
            mute.unmuteSoundscape()

            mute.mutedSoundscape.await(null)
            mute.pausedGuide.await(SITTING)
        }
    }

    @Test
    fun `a restarted process finds the sitting still muted`() = runBlocking {
        inProcess { it.toggle(SITTING) }

        inProcess { restarted ->
            restarted.mutedSoundscape.await(SITTING)
            restarted.pausedGuide.await(SITTING)
        }
    }

    @Test
    fun `a sitting is told apart by when it began`() {
        val sitting = WalkState.Meditating(WalkAccumulator(walkId = 1L, startedAt = 0L), meditationStartedAt = SITTING)

        assertTrue(sitting.isSittingFrom(SITTING))
        assertFalse(sitting.isSittingFrom(NEXT_SITTING))
        assertFalse(sitting.isSittingFrom(null))
        assertEquals(false, WalkState.Active(sitting.walk).isSittingFrom(SITTING))
    }

    private companion object {
        const val SITTING = 1_700_000_000_000L
        const val NEXT_SITTING = 1_700_000_900_000L
        const val AWAIT_MS = 10_000L
    }
}
