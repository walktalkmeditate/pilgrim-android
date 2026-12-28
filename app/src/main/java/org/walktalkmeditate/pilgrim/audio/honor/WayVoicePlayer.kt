// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.audio.honor

import java.io.File
import org.walktalkmeditate.pilgrim.audio.SharedFocusPlayer

/**
 * How one play handed to [WayVoicePlayer] ended, and the pauses the
 * platform made in it, on the main thread. [onEnded] and [onFailed] come
 * at most once between them.
 */
interface WayVoicePlaybackListener {

    /** The file played to its end, or the player gave the voice up to another app for good. */
    fun onEnded()

    /** The file would not open, decode, or start ([beforeSound]), or it broke off during playback. */
    fun onFailed(beforeSound: Boolean)

    /**
     * A call took the audio and paused the play, or kept it from starting:
     * it sounds when the call ends ([held]). False once it does, or once a
     * pause from the caller, or the headphones going, means it won't.
     */
    fun onHeld(held: Boolean)

    /** The headphones went and the play paused; only a resume starts it again. */
    fun onPausedForRoute()
}

/**
 * The one player of Way voices and the walker's replies, without iOS's
 * priority rules (those live in
 * [org.walktalkmeditate.pilgrim.audio.walk.WalkAudioArbiter]): iOS
 * `WayVoicePlayer`'s `AVAudioPlayer` handling (`WayVoicePlayer.swift:58-178@7c200bf`)
 * plus Android's platform handlers. A process singleton.
 *
 * Call it from the main thread only.
 */
interface WayVoicePlayer : SharedFocusPlayer {

    /**
     * The rate every play starts at: the last [setRate], for the life of the
     * process. The session sets it at each walk's start.
     */
    val rate: Float

    /** A play is loaded and sounding, as iOS's `player?.isPlaying`: false while paused by anyone. */
    val isPlaying: Boolean

    /**
     * Starts [file] at [volume], replacing the current play without
     * reporting it. The audio focus held for the replaced play carries over,
     * as iOS's `start()` keeps its session consumer across one run.
     */
    fun play(file: File, volume: Float, listener: WayVoicePlaybackListener)

    fun pause()

    fun resume()

    /** Stops the current play without reporting it, and gives up the audio focus. */
    fun stop()

    /** To [fraction] of the current file, clamped to `0…0.999` so a scrub never lands on its end. */
    fun seek(fraction: Double)

    fun setRate(rate: Float)

    /** Where the current play is in its file, for the offsets a revival restores; 0 with none loaded. */
    fun positionMillis(): Long
}
