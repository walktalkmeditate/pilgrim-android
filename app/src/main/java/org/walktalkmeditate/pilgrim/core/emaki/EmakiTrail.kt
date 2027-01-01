// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import java.io.DataInputStream
import java.io.DataOutputStream
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * The ground a walk covered, in squares of about 50 meters.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiTrail.swift:4-65@6b112a5`.
 *
 * @property nearby [covered] and everything within about 50 meters of it.
 */
internal data class EmakiTrail(
    private val covered: Set<Square>,
    private val nearby: Set<Square>,
    private val south: Double,
    private val north: Double,
) {
    data class Square(val row: Int, val column: Int)

    fun write(file: DataOutputStream) {
        for (squares in listOf(covered, nearby)) {
            file.writeInt(squares.size)
            for (square in squares) {
                file.writeInt(square.row)
                file.writeInt(square.column)
            }
        }
        file.writeDouble(south)
        file.writeDouble(north)
    }

    /** The part of each walk that lies along the other, whichever is less. From 0 to 1. */
    fun shared(other: EmakiTrail): Double {
        if (covered.isEmpty() || other.covered.isEmpty()) return 0.0
        if (south > other.north + 0.001 || other.south > north + 0.001) return 0.0
        val mine = covered.count { it in other.nearby }.toDouble() / covered.size
        if (mine < 0.6) return mine
        return min(mine, other.covered.count { it in nearby }.toDouble() / other.covered.size)
    }

    companion object {
        const val METERS_PER_DEGREE = 111_320.0
        private const val SIZE = 50.0

        fun of(fixes: List<EmakiFix>): EmakiTrail {
            val covered = HashSet<Square>()
            val nearby = HashSet<Square>()
            var south = 90.0
            var north = -90.0

            fun cover(latitude: Double, longitude: Double) {
                if (!covered.add(square(latitude, longitude))) return
                south = min(south, latitude)
                north = max(north, latitude)
                val up = SIZE / METERS_PER_DEGREE
                val across = up / max(0.01, cos(Math.toRadians(latitude)))
                for (row in -1..1) for (column in -1..1) nearby += square(latitude + row * up, longitude + column * across)
            }

            for ((a, b) in fixes.zipWithNext()) {
                var east = b.longitude - a.longitude
                if (abs(east) > 180) east -= if (east > 0) 360 else -360
                val up = b.latitude - a.latitude
                val meters = hypot(up, east * cos(Math.toRadians(a.latitude))) * METERS_PER_DEGREE
                // Fixes far apart are joined, but a lost signal must not draw a thousand squares.
                val steps = min(200.0, max(1.0, ceil(meters / 25))).toInt()
                for (step in 0 until steps) {
                    val share = step.toDouble() / steps
                    cover(a.latitude + up * share, a.longitude + east * share)
                }
            }
            return EmakiTrail(covered, nearby, south, north)
        }

        fun read(file: DataInputStream): EmakiTrail {
            fun squares() = HashSet<Square>().apply { repeat(file.readInt()) { add(Square(file.readInt(), file.readInt())) } }
            return EmakiTrail(squares(), squares(), file.readDouble(), file.readDouble())
        }

        /** Each row measures its own width, so two walks always use the same squares. */
        private fun square(latitude: Double, longitude: Double): Square {
            val row = floor(latitude * METERS_PER_DEGREE / SIZE)
            val width = max(0.01, cos(Math.toRadians(row * SIZE / METERS_PER_DEGREE)))
            return Square(row.toInt(), floor(longitude * METERS_PER_DEGREE * width / SIZE).toInt())
        }
    }
}
