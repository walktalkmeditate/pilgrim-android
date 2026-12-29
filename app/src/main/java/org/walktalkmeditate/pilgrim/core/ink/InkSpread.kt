// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import org.walktalkmeditate.pilgrim.core.emaki.EmakiNoise
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPoint
import org.walktalkmeditate.pilgrim.core.emaki.clamp
import org.walktalkmeditate.pilgrim.core.emaki.smoothstep

/**
 * Ink that runs out through wet paper. For each spot of a small picture of the
 * page it knows when the ink arrives, from 0 to 1, so that a frame only has to
 * look at the clock.
 *
 * Ported from `Pilgrim/Models/Ink/InkSpread.swift`.
 */
internal class InkSpread private constructor(val width: Int, val height: Int, seed: Int, arrival: (column: Double, row: Double) -> Double) {
    val arrivals: FloatArray

    init {
        val turn = (seed % 251).toDouble()
        val scale = 200.0 / width
        val times = FloatArray(width * height) { place ->
            val column = (place % width).toDouble()
            val row = (place / width).toDouble()
            val x = column * scale
            val y = row * scale
            val time = arrival(column, row)
            // Paper drinks unevenly, and more so the farther the ink has come.
            val uneven = (EmakiNoise.fractal(x * 0.022 + turn, y * 0.022 + turn, 2) - 0.5) * 0.3 +
                (EmakiNoise.fractal(x * 0.11, y * 0.11 + turn, 2) - 0.5) * 0.05
            max(0.0, time + uneven * smoothstep(0.0, 0.35, time)).toFloat()
        }
        val last = max(0.0001f, times.max())
        // A hair less, or rounding would leave the last spot not quite covered.
        arrivals = FloatArray(times.size) { times[it] / last * (0.999f - SOAKING) }
    }

    /** How far each spot is covered at [time], from 0 to 255, or how far it is not. As alpha for a picture without color. */
    fun covered(time: Double, colors: IntArray, isInside: Boolean = true) {
        val now = time.toFloat()
        for (place in arrivals.indices) {
            val amount = (255 * min(1f, max(0f, (now - arrivals[place]) / SOAKING))).toInt()
            colors[place] = (if (isInside) amount else 255 - amount) shl 24
        }
    }

    /** The wet rim that runs ahead of it, where the pigment gathers. */
    fun rim(time: Double, colors: IntArray) {
        val now = time.toFloat()
        for (place in arrivals.indices) {
            val since = (now - arrivals[place]) / SOAKING
            val wet = if (since <= 0 || since >= 2.4f) 0f else (if (since < 1) since else (2.4f - since) / 1.4f) * 0.6f
            colors[place] = ((255 * wet).toInt() shl 24) or RIM
        }
    }

    companion object {
        /** Wide enough for an edge that looks brushed once it is enlarged, and small enough to work through in every frame. */
        const val WIDTH = 200

        /** How long a spot takes from the first wetness until it is covered. */
        private const val SOAKING = 0.07f
        private const val RIM = 0x293854

        /** From where a finger touched the page, in the measures of this picture. */
        fun from(x: Double, y: Double, height: Int, width: Int = WIDTH, seed: Int = 0): InkSpread {
            val far = max(1.0, hypot(max(x, width - x), max(y, height - y)))
            return InkSpread(width, height, seed) { column, row -> hypot(column - x, row - y) / far }
        }

        /** Along the way somebody walked, and from there into the paper. */
        fun along(route: List<EmakiPoint>, height: Int, width: Int = WIDTH, seed: Int = 0): InkSpread {
            val way = route.filterIndexed { index, _ -> index % max(1, route.size / 90) == 0 }
            // A lake is walked once around, and only then the ink runs on over the rest of the page.
            val last = max(1, way.size - 1).toDouble()
            return InkSpread(width, height, seed) { column, row ->
                var first = Double.MAX_VALUE
                for (index in way.indices) {
                    val away = hypot(column - way[index].x, row - way[index].y)
                    first = min(first, 0.6 * index / last + 0.62 * sqrt(max(0.0, away - 0.8) / width))
                }
                first
            }
        }

        /** Quick out of the brush, and slower the farther it has to go. */
        fun eased(time: Double): Double = (1 - clamp(time)).let { 1 - it * it }
    }
}
