// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import org.walktalkmeditate.pilgrim.core.emaki.EmakiMonth
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPoint
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRandom
import org.walktalkmeditate.pilgrim.core.emaki.clamp
import org.walktalkmeditate.pilgrim.core.emaki.middleLine
import org.walktalkmeditate.pilgrim.core.emaki.shore
import org.walktalkmeditate.pilgrim.core.emaki.smoothstep

/**
 * What is in the air over a season. Every place comes from the time and a
 * number alone, so nothing is kept and nothing grows, however long somebody
 * looks.
 *
 * Ported from `Pilgrim/Models/Ink/InkAir.swift`.
 */
internal enum class InkAir(val count: Int) {
    SNOW(26), PETALS(9), DRAGONFLIES(2), FIREFLIES(9), LEAVES(7), RAIN(34);

    /** Can be asked for again and again, so that nothing is left behind with every frame. */
    class Mote {
        var x = 0.0
            private set
        var y = 0.0
            private set
        var size = 0.0
            private set
        var turn = 0.0
            private set
        var alpha = 0.0
            private set

        fun set(x: Double, y: Double, size: Double, turn: Double, alpha: Double): Mote {
            this.x = x
            this.y = y
            this.size = size
            this.turn = turn
            this.alpha = alpha
            return this
        }
    }

    /** Three numbers of its own for each of them. */
    private val own = DoubleArray(count * 3).also { all ->
        for (index in 0 until count) {
            val random = EmakiRandom(index * 977 + 31)
            for (place in 0 until 3) all[index * 3 + place] = random()
        }
    }

    /**
     * One of them at [time] seconds, on a page 1000 wide. [top] is how far the
     * land has been moved up and [height] the height of the screen. It has a
     * place on the land, so that a finger moves it together with everything
     * else, and only comes back at the other end once it is out of sight.
     */
    fun mote(index: Int, time: Double, top: Double, height: Double, into: Mote = Mote()): Mote {
        val first = own[index * 3]
        val second = own[index * 3 + 1]
        val third = own[index * 3 + 2]
        val span = height + 2 * MARGIN
        val fall = when (this) {
            SNOW -> 16 + 20 * second
            PETALS -> 20 + 12 * second
            LEAVES -> 24 + 14 * second
            RAIN -> 760 + 260 * second
            FIREFLIES -> 5 * sin(time * 0.21 + second * 6)
            DRAGONFLIES -> 0.0
        }
        val sway = when (this) {
            SNOW -> 26 * sin(time * 0.32 + index)
            PETALS -> 44 * sin(time * 0.5 + first * 6)
            LEAVES -> 60 * sin(time * 0.6 + first * 6)
            RAIN -> 0.0
            FIREFLIES -> 46 * sin(time * 0.27 + first * 6)
            DRAGONFLIES -> 90 * sin(time * 0.4 + first * 6) + 8 * sin(time * 2.3 + second * 6)
        }
        val drift = when (this) {
            SNOW -> time * 5 * second
            PETALS -> time * 9
            LEAVES -> time * 4
            // Slanting, as it is painted.
            RAIN -> -time * (152 + 52 * second)
            FIREFLIES, DRAGONFLIES -> 0.0
        }
        // Fireflies and dragonflies stay near a place. The others fall through all of them.
        val isFalling = this != FIREFLIES && this != DRAGONFLIES
        val land = first * span * 7 + (if (isFalling) fall * time else 6 * fall + 26 * cos(time * 0.7 + third * 6))
        val y = wrapped(land - top, span) - MARGIN
        val edge = smoothstep(-MARGIN, 90.0, y) * (1 - smoothstep(height - 60, height + MARGIN, y))
        val light = when (this) {
            SNOW -> 0.45 + 0.4 * second
            PETALS, LEAVES -> 0.8
            RAIN -> 0.3 + 0.3 * second
            DRAGONFLIES -> 0.75
            // They light up one after the other, and most of the time they do not.
            FIREFLIES -> max(0.0, sin(time * (0.5 + 0.25 * second) + third * 6.28)).pow(3)
        }
        val turn = when (this) {
            SNOW, FIREFLIES -> 0.0
            RAIN -> 0.197
            PETALS, LEAVES -> 1.1 * sin(time * 0.9 + first * 9) + third * 3
            DRAGONFLIES -> 0.22 * sin(time * 0.9 + first * 9)
        }
        return into.set(x = wrapped(third * 1000 + sway + drift, 1000.0), y = y + top, size = LARGEST - 0.6 * (1 - second), turn = turn, alpha = edge * light)
    }

    companion object {
        /** How far above and below the screen they come and go. */
        const val MARGIN = 40.0

        /** The size of the largest of them. */
        const val LARGEST = 1.3

        /** [day] is the northern day of the year. Between the seasons the air is clear. */
        fun of(day: Double, isDark: Boolean): InkAir? = when {
            day < 60 || day >= 335 -> SNOW
            day >= 75 && day < 140 -> PETALS
            day >= 150 && day < 250 -> if (isDark) FIREFLIES else DRAGONFLIES
            day >= 265 -> LEAVES
            else -> null
        }

        private fun wrapped(value: Double, span: Double) = value.mod(span)
    }
}

/** A short stroke of light on water, there for a moment and then somewhere else. */
internal data class InkGlint(val x: Double, val y: Double, val length: Double, val alpha: Double) {
    companion object {
        const val COUNT = 4

        /** [spots] lie on the water, on a page 1000 wide. A lake shows them over its whole width, a stream only where it runs. */
        fun at(time: Double, number: Int, spots: List<EmakiPoint>, width: Double, seed: Int): InkGlint {
            if (spots.isEmpty()) return InkGlint(0.0, 0.0, 0.0, 0.0)
            val clock = time * 0.16 + number * 0.37 + seed % 97 * 0.13
            val turn = floor(clock)
            val within = clock - turn
            val own = EmakiRandom(turn.toInt() * 31 + number * 7 + seed)
            val spot = spots[min(spots.size - 1, (own() * spots.size).toInt())]
            val light = sin(within * PI)
            return InkGlint(x = spot.x + within * 10 - 5, y = spot.y, length = width * (0.08 + 0.1 * own()), alpha = light * light)
        }

        /** Places on a lake or a stream that lies like this. */
        fun spots(walk: EmakiMonth.Walk, x: Double, y: Double, width: Double, tilt: Double): List<EmakiPoint> {
            if (walk.route.isEmpty()) return emptyList()
            val line = if (walk.isLoop) shore(walk.route, x, y, width, tilt) else middleLine(walk.route, x, y, width * 0.88, tilt)
            return (line.indices step max(1, line.size / 24)).mapIndexed { number, index ->
                // Well inside the shore, at every distance from the middle.
                val inward = if (walk.isLoop) 0.15 + 0.55 * (number * 5 % 8) / 8 else 1.0
                EmakiPoint(x + (line[index].x - x) * inward, y + (line[index].y - y) * inward)
            }
        }
    }
}

/** How the walker stands, sits down and gets up. */
internal class InkRest {
    /** From standing to sitting. */
    var depth = 0.0
        private set
    private var waited = 0.0

    /** Before they sit down for the first time in a visit, they look back once. It says that they can be spoken to. */
    private var hasLookedBack = false
    var isLookingBack = false
        private set

    /** Somebody opens the Journal. */
    fun visit() {
        hasLookedBack = false
    }

    /** On Path they are about to set out, and do not sit. */
    fun pass(seconds: Double, isMoving: Boolean, isOnPath: Boolean) {
        waited = if (!isMoving && !isOnPath) waited + seconds else 0.0
        if (waited >= 1.6 && !hasLookedBack) {
            hasLookedBack = true
            isLookingBack = true
        }
        if (waited == 0.0 || waited > 3) isLookingBack = false
        depth = clamp(depth + seconds * (if (waited > PATIENCE) 1.6 else -5.0))
    }

    /** 0 while they stand, and then the pictures of sitting down. */
    val picture: Int get() = if (depth == 0.0) 0 else min(InkWalker.SEATS, 1 + (depth * InkWalker.SEATS).toInt())

    private companion object { const val PATIENCE = 4.0 }
}
