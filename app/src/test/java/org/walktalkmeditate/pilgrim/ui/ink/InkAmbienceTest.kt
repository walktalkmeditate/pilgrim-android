// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.app.Application
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.core.ink.InkSounds

/** Nobody should find out by their battery, or in a quiet train. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class InkAmbienceTest {
    private val audio = ApplicationProvider.getApplicationContext<Context>().getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private class Player : MediaPlayer() {
        val volumes = mutableListOf<Float>()
        var isGone = false

        override fun setDataSource(path: String) = Unit
        override fun setAudioAttributes(attributes: AudioAttributes) = Unit
        override fun setLooping(isLooping: Boolean) = Unit
        override fun prepareAsync() = Unit
        override fun setVolume(left: Float, right: Float) {
            volumes += left
        }
        override fun release() {
            isGone = true
        }
    }

    private val players = mutableListOf<Player>()
    private var isEnabled = true
    private val isMoving = mutableStateOf(false)
    private var here: InkSounds? = InkSounds.STREAM
    private val silence = InkSilence(ApplicationProvider.getApplicationContext(), audio) { isEnabled }
    private val ambience = InkAmbience(silence, file = { File("a") }, usual = { 0.4f }) {
        Player().also { players += it }
    }

    private fun TestScope.move(isIt: Boolean, millis: Long) {
        isMoving.value = isIt
        Snapshot.sendApplyNotifications()
        runCurrent()
        advanceTimeBy(millis)
    }

    @Test
    fun `it sounds while the land moves and for two seconds after`() = runTest {
        backgroundScope.launch { ambience.run({ isMoving.value }, { false }, { here }) }
        move(false, 1000)
        assertTrue(players.isEmpty())
        move(true, 3000)
        assertTrue(ambience.isPlaying)
        assertEquals(1, players.size)
        assertTrue("${players[0].volumes}", players[0].volumes.last() in 0.03f..0.06f)
        move(false, 2600)
        assertFalse(ambience.isPlaying)
        assertTrue(players[0].isGone)
        assertEquals("the focus is given back", 1, listOfNotNull(shadowOf(audio).lastAbandonedAudioFocusRequest).size)
        move(true, 1000)
        assertEquals(2, players.size)
    }

    @Test
    fun `it keeps to the phone's own silence`() = runTest {
        backgroundScope.launch { ambience.run({ isMoving.value }, { false }, { here }) }
        fun isSilent(why: String) {
            move(true, 1500)
            assertFalse(why, ambience.isPlaying)
            move(false, 3000)
        }
        audio.ringerMode = AudioManager.RINGER_MODE_VIBRATE
        isSilent("the ringer is off")
        audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
        audio.mode = AudioManager.MODE_IN_CALL
        isSilent("on a call")
        audio.mode = AudioManager.MODE_NORMAL
        shadowOf(audio).setIsMusicActive(true)
        isSilent("something else is playing")
        shadowOf(audio).setIsMusicActive(false)
        isEnabled = false
        isSilent("Sounds are off")
        isEnabled = true
        here = null
        isSilent("on Path")
        assertTrue(players.isEmpty())
    }

    @Test
    fun `whatever begins to play silences it`() = runTest {
        backgroundScope.launch { ambience.run({ isMoving.value }, { false }, { here }) }
        move(true, 1500)
        assertTrue(ambience.isPlaying)
        shadowOf(audio).lastAudioFocusRequest.listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)
        advanceTimeBy(300)
        assertFalse(ambience.isPlaying)
    }

    /** A recording was meant for one, and not for the whole train. */
    @Test
    fun `without its headphones it is quiet`() = runTest {
        backgroundScope.launch { ambience.run({ isMoving.value }, { false }, { here }) }
        move(true, 1500)
        assertTrue(ambience.isPlaying)
        ApplicationProvider.getApplicationContext<Context>().sendBroadcast(android.content.Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        advanceTimeBy(300)
        assertFalse(ambience.isPlaying)
    }

    @Test
    fun `it comes back when it may again and the land still moves`() = runTest {
        backgroundScope.launch { ambience.run({ isMoving.value }, { false }, { here }) }
        here = null
        move(true, 1500)
        assertTrue("on Path it is silent", players.isEmpty())
        here = InkSounds.FIRE
        advanceTimeBy(2000)
        assertTrue(ambience.isPlaying)
    }

    @Test
    fun `the focus is kept for as long as one of them sounds`() {
        assertTrue(silence.take("land"))
        assertTrue(silence.take("voice"))
        silence.back("land")
        assertEquals(null, shadowOf(audio).lastAbandonedAudioFocusRequest)
        silence.back("voice")
        assertEquals(1, listOfNotNull(shadowOf(audio).lastAbandonedAudioFocusRequest).size)
    }
}
