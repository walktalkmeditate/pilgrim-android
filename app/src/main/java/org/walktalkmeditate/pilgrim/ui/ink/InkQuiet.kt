// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.util.Log
import java.io.File
import java.io.IOException

/**
 * Whether the land may make a sound of its own accord just now: not when the
 * ringer is off, on a call, or when something else is playing.
 *
 * Ported from `Pilgrim/Scenes/Ink/InkQuietVoice.swift`.
 */
internal fun AudioManager.isQuietWelcome(): Boolean =
    ringerMode == AudioManager.RINGER_MODE_NORMAL && mode == AudioManager.MODE_NORMAL && !isMusicActive

/** One recording at a time, half as loud as on its own page. Whoever starts it also fades and stops it. */
internal class InkQuietVoice(private val make: () -> MediaPlayer = ::MediaPlayer) {
    private var player: MediaPlayer? = null
    val isPlaying: Boolean get() = player != null

    fun say(file: File) {
        stop()
        val player = make()
        this.player = player
        try {
            player.setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            player.setDataSource(file.path)
            player.setVolume(0f, 0f)
            player.setOnPreparedListener { if (this.player === it) it.start() }
            player.setOnErrorListener { failed, _, _ ->
                if (this.player === failed) stop()
                true
            }
            player.prepareAsync()
        } catch (e: IOException) {
            Log.w("InkQuietVoice", "Could not play", e)
            stop()
        }
    }

    /** [strength] from 0 to 1. */
    fun loudness(strength: Float) {
        val volume = strength.coerceIn(0f, 1f) * LOUDNESS
        player?.setVolume(volume, volume)
    }

    fun stop() {
        player?.release()
        player = null
    }

    private companion object { const val LOUDNESS = 0.5f }
}
