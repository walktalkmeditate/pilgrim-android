// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.audio.soundscape

import android.os.Handler
import android.os.SystemClock

/**
 * The soundscape's volume, decided on [handler]'s looper: the walker's
 * level, the dip under another consumer's may-duck request, the duck
 * under a Way voice or a guide prompt ([WayVoiceSoundscapeDuck]), and the
 * mute over them all. With neither speaking it does what the player always
 * did: the walker's level, dipped at once to [DUCK_FRACTION] of it and
 * restored at once.
 *
 * The voice's and the prompt's duck is iOS's: an absolute level ramped over
 * [DUCK_RAMP_MS] and held, while may-duck changes only record themselves
 * (the speaker's own focus request causes one). A may-duck change during
 * a ramp re-aims the ramp instead of jumping, so the regain that follows
 * the speaker giving up its focus never cuts a restore short.
 */
internal class SoundscapeLevel(
    private val handler: Handler,
    private val knob: Knob,
) {

    /** The player's volume, when there is a player. Called on [handler]'s looper. */
    interface Knob {
        fun get(): Float?

        fun set(volume: Float)
    }

    /** The walker's level, from the soundscape volume preference. */
    @Volatile
    var userVolume: Float = FULL_VOLUME
        private set

    /** iOS `targetVolume`: the walker's level, or a held duck or its restore. */
    @Volatile
    var targetVolume: Float = FULL_VOLUME
        private set

    private var muted = false
    private var mayDucked = false
    private var duckHeld = false
    private var ramp: Ramp? = null

    /** Any thread. As before, it lands at once and ignores a may-duck dip in force. */
    fun setUserVolume(volume: Float) {
        userVolume = volume
        targetVolume = volume
        handler.post {
            if (muted) return@post
            cancelRamp()
            knob.set(volume)
        }
    }

    /**
     * A soundscape starts, at the walker's level: iOS `play(_:volume:)`
     * overwrites the target whatever duck is held (iOS C-D4,
     * pilgrim-ios #104, `SoundscapePlayer.swift:68-70@7c200bf`).
     */
    fun onPlay() {
        targetVolume = userVolume
        duckHeld = false
        cancelRamp()
        knob.set(if (muted) 0f else userVolume)
    }

    /** The focus was granted afresh or given up: no other consumer's duck is in force. */
    fun onFocusReset() {
        mayDucked = false
    }

    /** Another consumer's may-duck request began, or ended with the regain. */
    fun onMayDuck(ducked: Boolean) {
        mayDucked = ducked
        if (muted || duckHeld) return
        val level = levelFor(targetVolume)
        if (ramp != null) rampTo(level) else knob.set(level)
    }

    /** Any thread. With no player, only [targetVolume] changes, as on iOS. */
    fun holdDuck(level: Float) {
        targetVolume = level
        handler.post {
            duckHeld = true
            if (!muted) rampTo(levelFor(level))
        }
    }

    /** Any thread. */
    fun releaseDuck(level: Float) {
        targetVolume = level
        handler.post {
            duckHeld = false
            if (!muted) rampTo(levelFor(level))
        }
    }

    /**
     * Any thread. iOS `toggleMute`: fades to silence, or back to
     * [targetVolume], over [MUTE_RAMP_MS]. While muted, levels and ducks
     * only record themselves, as iOS's `setVolume` does.
     */
    fun setMuted(on: Boolean) {
        handler.post {
            if (muted == on) return@post
            muted = on
            rampTo(levelFor(targetVolume), MUTE_RAMP_MS)
        }
    }

    fun cancelRamp() {
        ramp?.let(handler::removeCallbacks)
        ramp = null
    }

    private fun levelFor(target: Float): Float = when {
        muted -> 0f
        mayDucked && !duckHeld -> (target * DUCK_FRACTION).coerceIn(0f, 1f)
        else -> target
    }

    /** From wherever the volume is now, as iOS's `setVolume(_:fadeDuration:)` replacing a fade does. */
    private fun rampTo(level: Float, durationMs: Long = DUCK_RAMP_MS) {
        cancelRamp()
        val from = knob.get() ?: return
        val next = Ramp(from = from, to = level, startedAt = SystemClock.uptimeMillis(), durationMs = durationMs)
        ramp = next
        handler.postDelayed(next, RAMP_STEP_MS)
    }

    private inner class Ramp(
        val from: Float,
        val to: Float,
        val startedAt: Long,
        val durationMs: Long,
    ) : Runnable {
        override fun run() {
            if (ramp !== this) return
            val progress = ((SystemClock.uptimeMillis() - startedAt).toFloat() / durationMs).coerceIn(0f, 1f)
            knob.set(from + (to - from) * progress)
            if (progress < 1f) {
                handler.postDelayed(this, RAMP_STEP_MS)
            } else {
                ramp = null
            }
        }
    }

    companion object {
        /**
         * The walker's level before the orchestrator applies the
         * preference (0.4 by default, iOS parity) ahead of the first play.
         */
        const val FULL_VOLUME = 1.0f

        /**
         * The dip under another consumer's `GAIN_TRANSIENT_MAY_DUCK` (a
         * whisper, another app, and with the release flag off the voice
         * guide), relative to the walker's level so a quiet soundscape
         * isn't whip-sawed up first.
         */
        const val DUCK_FRACTION = 0.3f

        /** iOS `setVolume(_, animated: true)` fades over 0.5 s (`SoundscapePlayer.swift:117-125@7c200bf`). */
        const val DUCK_RAMP_MS = 500L

        /** iOS `toggleMute` fades over 1.5 s (`SoundscapePlayer.swift:127-135@09e1979`). */
        const val MUTE_RAMP_MS = 1_500L

        const val RAMP_STEP_MS = 20L
    }
}
