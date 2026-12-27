// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.walk.honor

import java.io.File
import kotlinx.coroutines.flow.StateFlow

/*
 * What the Honor session drives, implemented in U18 (the walk audio arbiter,
 * the Way voice player, the haptics). The session calls every port from its
 * own dispatcher, in the order it persists and then performs each engine
 * event; an implementation hops to its player's thread itself.
 */

/**
 * How one play handed to [WayVoicePort] ended, and the pause the platform
 * made in it. [onFinished] and [onFailed] come at most once per play
 * between them. Called from any thread.
 */
interface WayVoiceListener {

    /** The file played to its end: iOS's `onFinished` after a natural end. */
    fun onFinished()

    /**
     * The file would not open, decode, or start, before or during playback:
     * iOS's `finish(notify: true)` (`WayVoicePlayer.swift:166-178@7c200bf`).
     * [atHandOff] when the player refused it the moment it was handed over,
     * before any sound and with no prompt to wait behind: iOS's failure
     * inside `start()`, which returns before `startVoice` raises the card.
     */
    fun onFailed(atHandOff: Boolean)

    /**
     * The headphones went and the player paused the play (owner decision
     * 2): the walker's pause from here on, which only a resume undoes.
     */
    fun onPausedForRoute()
}

/**
 * The one player of Way voices and the walker's replies (iOS `WayVoicePlaying`,
 * `WayVoicePlayer.swift:5-16@7c200bf`). One play at a time: a new [play] or
 * [playReply] replaces the current one without calling its listener, and
 * [stop] never calls it either. The player may hold a play behind a guide
 * prompt before its first sound (parity spec C §2).
 */
interface WayVoicePort {

    /**
     * [gain] is relative to the Way voice's level: 1 for a spoken voice, 0.5
     * for ambience (iOS `voiceVolume(for:)`, `ActiveWalkViewModel+Honor.swift:342-345@7c200bf`).
     */
    fun play(file: File, gain: Float, listener: WayVoiceListener)

    /** The walker's own earlier reply, at the full voice level (`ActiveWalkViewModel+Replies.swift:74@7c200bf`). */
    fun playReply(file: File, listener: WayVoiceListener)

    fun pause()

    fun resume()

    fun stop()

    /** To [fraction] of the current file, clamped by the player to `0…0.999` (`WayVoicePlayer.swift:115-119@7c200bf`). */
    fun seek(fraction: Double)

    /**
     * Applies to the current play and every later one for the life of the
     * process, so the session sets its own rate at each walk's start.
     */
    fun setRate(rate: Float)
}

/**
 * The soundscape under a Way voice (parity spec C §6, correction 12). The
 * session calls [duckForWayVoice] when it hands the player a voice or a
 * reply while nothing was held, and [restoreAfterWayVoice] on every exit
 * that leaves the player empty: a natural end, a failure, a skip, a drop, a
 * stop, and teardown. A voice replacing another keeps the duck. The level,
 * the 0.5 s ramps, and waiting while a voice is parked behind a prompt are
 * the implementation's.
 */
interface SoundscapeDuckPort {

    fun duckForWayVoice()

    fun restoreAfterWayVoice()
}

/** The four Honor haptics (parity spec C §13, correction 13); none waits for a voice. Water ahead is stage-only. */
interface HonorHapticsPort {

    /** A place, rest, sitting, photo, or waypoint reached: iOS `.waypointDropped`, a light impact. */
    fun momentReached()

    /** iOS `.honorOffWay`, a soft impact. */
    fun softTap()

    /** iOS `.honorWaterAhead`, one soft tap at the whisper's intensity, after the notice's rows commit. */
    fun waterAhead()

    /** Seek's three rising taps, after arrival's rows commit. */
    fun arrival()

    /**
     * How long [arrival]'s taps play, from the first onset to the last
     * tap's end. Android's vibrator cuts a pattern still playing when the
     * next one starts, where iOS's haptic engine layers the two.
     */
    val arrivalMillis: Long
}

/**
 * The two engine gates that live outside the walk's own state (parity
 * spec D §3.4): a recording in the UI process, and a community whisper
 * actually playing. Pause and sitting come from the walk state itself.
 *
 * [wayVoiceHeld] is no gate: the voice handed over is silent but not
 * paused, parked behind a guide prompt or held by one or by a call. Its
 * clock stops where the voice stands while the chip still reads
 * "listening", as iOS's player clock stops in `pause()` and a parked voice
 * reads 0:00 (`WayVoicePlayer.swift:58-73@7c200bf`).
 *
 * [onCall] says a call, not a prompt, is what holds it. A call can last a
 * mile, so voices left far behind meanwhile are dropped, as on iOS. No gate
 * either: the player itself waits for the audio back.
 */
data class HonorExternalGates(
    val recording: Boolean = false,
    val externalAudio: Boolean = false,
    val wayVoiceHeld: Boolean = false,
    val onCall: Boolean = false,
)

/**
 * U18's gate model publishes these; after a revival it reports both held
 * until the UI re-sends its gates for the bumped generation, or a short
 * wait passes.
 */
interface HonorGatePort {

    val gates: StateFlow<HonorExternalGates>
}
