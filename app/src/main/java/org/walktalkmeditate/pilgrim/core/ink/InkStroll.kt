// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import kotlin.math.max
import kotlin.math.min
import org.walktalkmeditate.pilgrim.core.emaki.clamp

// Ported from `Pilgrim/Models/Ink/InkStroll.swift`.

/** How the walker notices that somebody holds them: the staff is set down and the hat comes off. */
internal class InkGreeting {
    var amount = 0.0
        private set
    val isUnderstood: Boolean get() = amount >= UNDERSTOOD

    /** 0 while they stand as always. */
    val picture: Int get() = if (amount == 0.0) 0 else min(InkWalker.GREETINGS, 1 + (amount * InkWalker.GREETINGS).toInt())

    /** True in the moment they understand. */
    fun pass(seconds: Double, isHeld: Boolean): Boolean {
        val before = isUnderstood
        amount = clamp(amount + seconds * (if (isHeld) 2.6 else -4.0))
        return isUnderstood && !before
    }

    companion object {
        /** So long that a finger resting on the land for a moment means nothing. */
        const val PATIENCE = 250L

        /** From here on the walker has understood, and letting go sends them off. */
        const val UNDERSTOOD = 0.8
    }
}

/** A walk into the past, on a page 1000 wide. Nobody needs to look after it: it ends by itself. */
internal class InkStroll {
    var speed = 0.0
        private set
    var seconds = 0.0
        private set
    val isOver: Boolean get() = seconds >= LIMIT

    /** How far they get. They slow down where they once talked. */
    fun step(seconds: Double, isListening: Boolean): Double {
        this.seconds += seconds
        speed += ((if (isListening) LISTENING else PACE) - speed) * min(1.0, seconds * 1.4)
        return speed * seconds
    }

    companion object {
        const val PACE = 78.0
        const val LISTENING = 16.0

        /** Somebody may have put the phone down with the walker still on their way. */
        const val LIMIT = 1800.0

        /** Where nothing may glide, the land goes from walk to walk, and stays this long at each. */
        const val STAY = 4.0

        /** The walk the walker comes by at [up], where something was said. */
        fun said(up: Double, land: InkLand): InkLand.Place? =
            land.places.lastOrNull { it.up < up + 40 && it.up > up - 90 && it.walk.talkMinutes > 0 && !it.walk.isReleased }

        /** The next walk further down. */
        fun older(up: Double, land: InkLand): InkLand.Place? = land.places.lastOrNull { it.up < up - 30 }
    }
}

/** What is heard, and read, of a walk that is passed. Nobody asked for just this one, so it is never long. */
internal data class InkPassing(val path: String?, val words: String?, val seconds: Double) {
    data class Recording(val path: String, val seconds: Double, val words: String?)

    companion object {
        const val LONGEST = 20.0
        const val FADE = 1.4

        /** The first recording that has something to give, null when there is none. */
        fun of(recordings: List<Recording>, isHeard: Boolean, beginning: (String) -> String, hasSound: (String) -> Boolean): InkPassing? =
            recordings.firstNotNullOfOrNull { recording ->
                val text = recording.words?.trim().orEmpty()
                val sound = isHeard && recording.path.isNotEmpty() && recording.seconds > 0.5 && hasSound(recording.path)
                if (!sound && text.isEmpty()) return@firstNotNullOfOrNull null
                val words = text.takeIf { it.isNotEmpty() }?.let(beginning)
                val reading = 1.4 + (words?.length ?: 0) * 0.062
                InkPassing(recording.path.takeIf { sound }, words, min(LONGEST, max(reading, if (sound) recording.seconds + 0.6 else 0.0)))
            }
    }
}
