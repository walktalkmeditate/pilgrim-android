// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.walktalkmeditate.pilgrim.audio.PlaybackState
import org.walktalkmeditate.pilgrim.audio.VoicePlaybackController
import org.walktalkmeditate.pilgrim.data.entity.VoiceRecording

/**
 * Everything that was said on one walk, played one recording after another.
 * The player is shared with the rest of the app, so it is left alone when
 * something else plays.
 *
 * Ported from `Pilgrim/Scenes/Ink/InkVoices.swift`.
 */
internal class InkVoices(
    recordings: List<VoiceRecording>,
    private val player: VoicePlaybackController,
    private val scope: CoroutineScope,
    hasFile: (String) -> Boolean,
) {
    private val heard = recordings.filter { it.fileRelativePath.isNotEmpty() && hasFile(it.fileRelativePath) }
    val seconds: Long = heard.sumOf { it.durationMillis } / 1000
    val isEmpty: Boolean = heard.isEmpty()

    /** The beginning of what was said, once it was written down. */
    val words: String? = recordings.firstNotNullOfOrNull { recording ->
        recording.transcription?.trim()?.takeIf { it.isNotEmpty() && it != VoiceRecording.NO_SPEECH_PLACEHOLDER }
    }?.let(::beginning)

    private val mutable = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = mutable.asStateFlow()
    private var current: Int? = null

    /** The player answers a moment later, and until then its silence means nothing. */
    private var hasBegun = false
    private var listening: Job? = null

    fun toggle() {
        val index = current
        when {
            isEmpty -> return
            mutable.value -> {
                mutable.value = false
                player.pause()
            }
            index != null && player.state.value == PlaybackState.Paused(heard[index].id) -> {
                mutable.value = true
                player.play(heard[index])
            }
            else -> {
                mutable.value = true
                listen()
                play(0)
            }
        }
    }

    fun stop() {
        listening?.cancel()
        mutable.value = false
        val index = current ?: return
        current = null
        val state = player.state.value
        if (state == PlaybackState.Playing(heard[index].id) || state == PlaybackState.Paused(heard[index].id) || !hasBegun) player.stop()
    }

    private fun play(index: Int) {
        if (index >= heard.size) return end()
        current = index
        hasBegun = false
        player.play(heard[index])
    }

    private fun end() {
        current = null
        mutable.value = false
        listening?.cancel()
    }

    private fun listen() {
        listening?.cancel()
        listening = scope.launch {
            player.state.collect { state ->
                val index = current ?: return@collect
                val id = heard[index].id
                when (state) {
                    is PlaybackState.Playing -> if (state.recordingId == id) hasBegun = true else if (hasBegun) end()
                    is PlaybackState.Paused -> if (state.recordingId == id) mutable.value = false
                    is PlaybackState.Error -> if (state.recordingId == id) play(index + 1)
                    PlaybackState.Idle -> if (hasBegun) play(index + 1)
                }
            }
        }
    }

    companion object {
        private const val MOST = 160

        /** Enough to remember it by, and never half a word. */
        fun beginning(text: String): String {
            if (text.length <= MOST) return text
            val cut = text.take(MOST)
            val end = cut.indexOfLast { it.isWhitespace() }
            return (if (end < 0) cut else cut.take(end)).trimEnd { it.isWhitespace() || !it.isLetterOrDigit() } + "…"
        }
    }
}
