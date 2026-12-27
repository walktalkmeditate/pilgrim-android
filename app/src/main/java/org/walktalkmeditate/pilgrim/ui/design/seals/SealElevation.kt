// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.design.seals

import androidx.compose.runtime.Immutable
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The walk's hills, bent around the seal in place of its third ring.
 * Port of iOS `drawElevationRing` (`SealRenderer.swift:166-216@6089500`).
 * [line] holds `x, y` pairs in the seal's unit square, closed, thinned as
 * [SealWatermark]'s lines are; it is null for level ground, where iOS
 * leaves the third ring out and draws nothing in its place.
 */
@Immutable
class SealElevation private constructor(val line: FloatArray?) {

    override fun equals(other: Any?): Boolean =
        this === other || (other is SealElevation && line.contentEquals(other.line))

    override fun hashCode(): Int = line.contentHashCode()

    companion object {
        /** The ring the hills replace. */
        internal const val RING_INDEX = 2

        private const val MIN_SAMPLES = 11
        private const val AMPLITUDE = 0.03

        /** Null when the walk has too few altitudes to draw. */
        internal fun of(altitudes: List<Double>, geometry: SealGeometry): SealElevation? {
            if (altitudes.size < MIN_SAMPLES) return null
            val ring = geometry.rings.getOrNull(RING_INDEX) ?: return null
            val lowest = altitudes.min()
            val range = altitudes.max() - lowest
            if (!(range > 0)) return SealElevation(null)
            val radius = ring.radius / SealGeometry.SIZE
            val count = altitudes.size
            val line = FloatArray((count + 1) * 2)
            for (i in 0..count) {
                val height = (altitudes[i % count] - lowest) / range
                val r = radius + (height - 0.5) * 2 * AMPLITUDE
                val angle = i.toDouble() / count * 2 * PI - PI / 2
                line[i * 2] = (0.5 + cos(angle) * r).toFloat()
                line[i * 2 + 1] = (0.5 + sin(angle) * r).toFloat()
            }
            return SealElevation(SealWatermark.simplified(line))
        }
    }
}
