// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import java.time.LocalDate
import kotlin.math.max
import kotlin.math.min
import org.walktalkmeditate.pilgrim.core.emaki.clamp
import org.walktalkmeditate.pilgrim.core.emaki.mix
import org.walktalkmeditate.pilgrim.core.emaki.smoothstep

/**
 * The walker's way up through the picture of a year, from its first moon to
 * its last. Everything comes from the time alone, so the screen and the file
 * show the same.
 *
 * Ported from `Pilgrim/Models/Ink/InkFilm.swift`.
 */
internal class InkFilm(val year: InkYear) {
    /**
     * @property left what is seen of the picture, with [bottom], [width] and [height], on a page 1000 wide.
     * @property up where the walker stands, with [x], and [figure] which of their pictures it is.
     * @property opening how clear the year is written at the beginning, and [closing] in the mist at the end.
     * @property day the season's day where the walker is.
     */
    data class Moment(
        val left: Double, val bottom: Double, val width: Double, val height: Double,
        val x: Double, val up: Double, val figure: Int, val isTurned: Boolean,
        val opening: Double, val closing: Double, val day: Double,
    )

    val height: Double = year.height
    private val feet = year.moons.indices.map(year::foot)

    /** Where the way begins, and where it ends. */
    val from: Double = max(90.0, (feet.firstOrNull() ?: 0.0) - 40)
    val to: Double = height - 480

    /** A whole year takes about half a minute, and nobody waits less than for a short song's first lines. */
    val seconds: Double = min(31.0, max(12.0, 5.5 + 2 * year.moons.size))

    fun at(time: Double): Moment {
        val way = eased((time - BEFORE) / (seconds - BEFORE - AFTER))
        val up = mix(from, to, way)
        val passes = year.passes
        val x = InkPage.trail(up, passes)
        val slope = InkPage.trail(up + 8, passes) - InkPage.trail(up - 8, passes)
        // A short year is not as tall as a phone, and is seen from nearer.
        val tall = min(height, 1000.0 * TALL / WIDE)
        val wide = tall * WIDE / TALL
        val greeting = clamp((time - (seconds - 3.4)) * 1.4)
        val figure = when {
            greeting > 0 -> InkWalker.STEPS + InkWalker.SEATS + min(InkWalker.GREETINGS, 1 + (greeting * InkWalker.GREETINGS).toInt())
            way > 0 && way < 1 -> 1 + ((up - from) / 34).toInt() % InkWalker.STEPS
            else -> 0
        }
        return Moment(
            left = clamp(x - wide / 2, 0.0, 1000 - wide), bottom = clamp(up - tall * 0.4, 0.0, height - tall), width = wide, height = tall, x = x, up = up,
            figure = figure, isTurned = figure in 1..InkWalker.STEPS && slope < 0,
            // From the first picture on, because that one stands for the film wherever it is sent.
            opening = 1 - smoothstep(2.4, 3.2, time), closing = smoothstep(seconds - 3, seconds - 2, time),
            day = year.moons[feet.indexOfLast { it <= up + 60 }.coerceAtLeast(0)].dayOfYear,
        )
    }

    companion object {
        const val WIDE = 1080
        const val TALL = 1920
        const val RATE = 30

        /** Before the walker sets out, and after they have come. */
        private const val BEFORE = 2.0
        private const val AFTER = 4.2

        /** Sets off gently and arrives gently, and is even in between. */
        fun eased(part: Double): Double {
            val k = clamp(part)
            val soft = 0.08
            val way = if (k < soft) k * k / (2 * soft) else if (k > 1 - soft) 1 - soft - (1 - k) * (1 - k) / (2 * soft) else k - soft / 2
            return way / (1 - soft)
        }

        /** What it sounds like in the app. The film that is shared has no sound, so that anybody can add their own. */
        fun sound(day: Double): InkSounds = when {
            day >= 60 && day < 150 -> InkSounds.BIRDS
            day >= 150 && day < 244 -> InkSounds.STREAM
            day >= 244 && day < 274 -> InkSounds.CRICKETS
            else -> InkSounds.FOREST
        }

        /** Around the turn of the year there is light in the window of the house, where the years are. */
        fun isSeason(date: LocalDate): Boolean = date.monthValue == 12 && date.dayOfMonth >= 21 || date.monthValue == 1 && date.dayOfMonth <= 6
    }
}
