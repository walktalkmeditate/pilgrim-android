// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRandom
import org.walktalkmeditate.pilgrim.core.emaki.mix

/**
 * The hills of one moon, from back to front. They depend only on the
 * moon, on how high it has grown and on the words between them, and are
 * counted from its foot, so a new walk adds hills above and leaves the ones
 * farther down.
 *
 * Ported from `Pilgrim/Models/Ink/InkHills.swift`.
 */
internal object InkHills {
    fun of(moon: InkLand.Moon, words: List<InkLand.Words> = emptyList()): List<InkPage.Hill> =
        (if (moon.hasSky) range(moon) else emptyList()) + low(moon).mapNotNull { clear(it, words) }.sortedByDescending { it.base }

    /**
     * Moves a hill by as little as it takes to leave the words on bare paper.
     * Between large words only a low one has room, or none.
     */
    private fun clear(hill: InkPage.Hill, words: List<InkLand.Words>): InkPage.Hill? =
        listOf(1.0, 0.75, 0.5, 0.3).firstNotNullOfOrNull { size -> moved(hill.copy(height = hill.height * size), words) }

    private fun moved(hill: InkPage.Hill, words: List<InkLand.Words>): InkPage.Hill? {
        val near = words.filter { it.top > hill.base - FARTHEST && it.bottom < hill.base + hill.height * 1.1 + FARTHEST }
            .mapNotNull { word -> hill.crest(word.left..word.right)?.let { it to word } }
        fun isFree(step: Int) = near.none { (crest, word) -> crest.start + step <= word.top && crest.endInclusive + step >= word.bottom }
        for (step in 0..FARTHEST step 8) {
            val free = listOf(-step, step).firstOrNull(::isFree) ?: continue
            return hill.copy(base = hill.base + free)
        }
        return null
    }

    private const val FARTHEST = 200

    private class Shape(val x: Double, val width: Double, val height: Double, val below: Double, val tone: Double, val sharp: Double)

    /** The shoulder that carries the trail, and the mountains under the sky. */
    private val shapes = listOf(
        Shape(52.0, 380.0, 170.0, 60.0, 0.38, 1.5),
        Shape(202.0, 300.0, 90.0, 165.0, 0.43, 0.5),
        Shape(12.0, 430.0, 200.0, 300.0, 0.48, 1.2),
        Shape(242.0, 330.0, 100.0, 395.0, 0.53, 0.6),
        Shape(860.0, 350.0, 240.0, 520.0, 0.4, 1.3),
        Shape(150.0, 360.0, 270.0, 526.0, 0.44, 1.7),
        Shape(500.0, 300.0, 120.0, 534.0, 0.42, 1.3),
        Shape(970.0, 300.0, 150.0, 600.0, 0.66, 1.3),
        Shape(20.0, 300.0, 170.0, 610.0, 0.66, 1.3),
    )

    private fun isWinter(moon: InkLand.Moon) = moon.dayOfYear > 335 || moon.dayOfYear < 60

    private fun range(moon: InkLand.Moon): List<InkPage.Hill> {
        val snow = if (isWinter(moon)) 0.7 else 0.0
        return shapes.mapIndexed { index, shape ->
            InkPage.Hill(
                x = if (moon.isMoonLeft) 1000 - shape.x else shape.x, base = moon.top - shape.below, width = shape.width, height = shape.height,
                seed = (moon.index % 97) * 17.0 + (index + 1) * 7.3, tone = shape.tone, sharp = shape.sharp, mist = 1.1,
                snow = if (shape.sharp > 1) snow else snow * 0.5, dayOfYear = moon.dayOfYear,
            )
        }
    }

    /** Low land between the walks, larger toward the edges. */
    private fun low(moon: InkLand.Moon): List<InkPage.Hill> {
        val reach = moon.top - moon.foot - (if (moon.hasSky) 760 else 60)
        return List(max(0, (reach / 135).toInt())) { index ->
            val r = EmakiRandom(moon.index * 131 + index)
            val isLeft = (index + moon.index) % 2 == 0
            val isMiddle = index % 4 == 2
            val far = r() * 150
            val height = if (isMiddle) 55 + 25 * r() else 90 + 70 * r()
            InkPage.Hill(
                x = if (isMiddle) 380 + 240 * r() else if (isLeft) 20 + far else 980 - far,
                base = moon.foot + 70 + index * 135 + r() * 40, width = 370 + 60 * r(), height = height,
                seed = (moon.index % 97) * 17.0 + 90 + index * 7.3, tone = if (isMiddle) 0.34 else 0.42 + 0.14 * r(), sharp = 0.45, mist = 1.05,
                snow = if (isWinter(moon)) 0.35 else 0.0, dayOfYear = moon.dayOfYear,
            )
        }.asReversed()
    }
}

/** How high the dark part of the ridge reaches over this stretch of the page. Null where the hill has run out. */
internal fun InkPage.Hill.crest(span: ClosedFloatingPointRange<Double>): ClosedFloatingPointRange<Double>? {
    val away = abs(x.coerceIn(span) - x) / width
    if (away >= 1) return null
    val most = height * (1 - away.pow(1.25)).pow(mix(1.05, 1.9, sharp * 0.5)) * 1.1
    return if (most < 12) null else base + most * 0.25..base + most
}
