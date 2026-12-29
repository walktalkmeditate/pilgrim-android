// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.walktalkmeditate.pilgrim.audio.FakeVoicePlaybackController
import org.walktalkmeditate.pilgrim.data.entity.VoiceRecording

/** `UnitTests/Ink/InkVoicesTests.swift` */
@OptIn(ExperimentalCoroutinesApi::class)
class InkVoicesTest {
    private val player = FakeVoicePlaybackController()

    private fun recording(id: Long, words: String? = null, path: String = "recordings/$id.wav") = VoiceRecording(
        id = id, walkId = 1, startTimestamp = id, endTimestamp = id + 60_000, durationMillis = 60_000, fileRelativePath = path, transcription = words,
    )

    private fun test(recordings: List<VoiceRecording>, work: (InkVoices) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        work(InkVoices(recordings, player, backgroundScope) { "gone" !in it })
    }

    @Test
    fun `one follows the other and then it is quiet`() =
        test(listOf(recording(1), recording(2, path = "recordings/gone.wav"), recording(3, " Hello "))) { voices ->
            assertEquals("Hello", voices.words)
            assertEquals(120L, voices.seconds)
            voices.toggle()
            assertTrue(voices.isPlaying.value)
            player.completePlayback()
            assertTrue(voices.isPlaying.value)
            player.completePlayback()
            assertFalse(voices.isPlaying.value)
            assertEquals("a file that is gone is passed over", listOf(1L, 3L), player.playCalls)
            voices.toggle()
            assertEquals("and it can be heard again", listOf(1L, 3L, 1L), player.playCalls)
        }

    @Test
    fun `a pause goes on where it was`() = test(listOf(recording(1), recording(2))) { voices ->
        voices.toggle()
        voices.toggle()
        assertFalse(voices.isPlaying.value)
        voices.toggle()
        assertTrue(voices.isPlaying.value)
        assertEquals(listOf(1L, 1L), player.playCalls)
        voices.stop()
        assertFalse(voices.isPlaying.value)
        assertEquals(1, player.stopCalls.get())
    }

    @Test
    fun `it leaves the player alone when something else plays`() = test(listOf(recording(1))) { voices ->
        voices.toggle()
        player.play(recording(9))
        assertFalse(voices.isPlaying.value)
        voices.stop()
        assertEquals(0, player.stopCalls.get())
    }

    @Test
    fun `with nothing to hear`() = test(listOf(recording(1, VoiceRecording.NO_SPEECH_PLACEHOLDER, path = ""))) { voices ->
        assertTrue(voices.isEmpty)
        assertEquals(null, voices.words)
        voices.toggle()
        assertFalse(voices.isPlaying.value)
    }

    @Test
    fun `long words are cut between words`() {
        val beginning = InkVoices.beginning("walking ".repeat(40))
        assertTrue(beginning.endsWith("walking…"))
        assertTrue(beginning.length < 162)
        assertEquals("Short.", InkVoices.beginning("Short."))
    }
}
