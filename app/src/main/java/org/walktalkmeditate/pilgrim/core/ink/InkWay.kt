// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import org.walktalkmeditate.pilgrim.core.emaki.clamp
import org.walktalkmeditate.pilgrim.core.emaki.mix
import org.walktalkmeditate.pilgrim.core.emaki.smoothstep

/**
 * The way between Path and the Journal. There is one number for all of it: how
 * far the land has been moved up, on a page 1000 wide. Whether a finger moves
 * it or a tab was touched makes no difference to anything here.
 *
 * Ported from `Pilgrim/Models/Ink/InkWay.swift`.
 *
 * @property last the doorstep. Nobody goes on below it.
 * @property end how far the land can be moved up.
 */
internal data class InkWay(val room: InkToday.Room, val last: Double, val end: Double = Double.POSITIVE_INFINITY) {
    /** Where the Journal begins: one screen down. */
    val journal: Double get() = room.foot

    /** How far down the screen the walker is in the Journal. */
    private val middle get() = room.foot * 0.41

    /**
     * Where the walker stands, counted from the top of Path. They set off
     * slowly and reach their place on the Journal's screen just as the Journal
     * does, so nothing changes speed there.
     */
    fun walker(position: Double): Double {
        if (position >= journal) {
            // Where the land ends the walker goes on alone, to the house.
            val from = max(journal, end - 1300)
            val alone = if (end > from && end.isFinite()) smoothstep(from, end, position) else 0.0
            return min(position + middle + (if (alone > 0) alone * max(0.0, last - end - middle) else 0.0), last)
        }
        val way = journal + middle - room.stand
        return room.stand + way * clamp(position / journal).pow(journal / way)
    }

    /** Where the land has to be for the walker to stand at [y], counted from the top of Path. */
    fun position(y: Double): Double = max(journal, min(y - middle, end))

    /** Where on the land somebody looks, as far down the screen as the walker usually is. */
    fun looked(position: Double): Double = position + middle

    /** Nearer on Path, and smaller on the land. */
    fun walkerHeight(position: Double): Double = mix(165.0, 118.0, clamp(position / journal))

    /** Quote and choices are gone after the first quarter, and back as early on the way home. */
    fun strength(position: Double): Double = 1 - smoothstep(0.0, 0.25, position / journal)

    /** What belongs to the Journal alone comes at the end of the way. */
    fun arrived(position: Double): Double = smoothstep(0.55, 1.0, position / journal)

    /**
     * Where the land comes to rest when a finger lets go at [position] and it
     * would run on to [target]. Between the two places there is none to stop,
     * and a throw through the Journal ends at its top.
     */
    fun rest(target: Double, position: Double): Double = when {
        position >= journal -> max(target, journal)
        target >= journal -> target
        else -> if (target < journal / 2) 0.0 else journal
    }

    /** From far down there is no long ride home. */
    fun isRide(position: Double): Boolean = position <= journal * 1.5

    companion object {
        const val MILLIS = 1000

        /** Sets off gently and arrives gently. */
        fun eased(time: Double): Double = clamp(time).let { it * it * it * (it * (6 * it - 15) + 10) }
    }
}
