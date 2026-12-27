// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Paper = 1. A pigment says how strongly each channel is absorbed, so washes
 * darken one another the way ink does: paper * exp(-density * pigment).
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiMath.swift:1-85@6b112a5`.
 */
internal data class EmakiPigment(val x: Double, val y: Double, val z: Double) {
    operator fun get(channel: Int): Double = when (channel) {
        0 -> x
        1 -> y
        else -> z
    }

    operator fun plus(other: EmakiPigment) = EmakiPigment(x + other.x, y + other.y, z + other.z)
    operator fun minus(other: EmakiPigment) = EmakiPigment(x - other.x, y - other.y, z - other.z)
    operator fun times(amount: Double) = EmakiPigment(x * amount, y * amount, z * amount)

    fun blended(other: EmakiPigment, amount: Double) = this + (other - this) * amount

    companion object {
        val SUMI = EmakiPigment(1.0, 0.97, 0.9)
        val INDIGO = EmakiPigment(1.35, 0.88, 0.5)
        val RUST = EmakiPigment(0.3, 0.92, 1.35)
        val MOSS = EmakiPigment(0.98, 0.58, 1.05)
        val ROSE = EmakiPigment(0.1, 0.72, 0.46)
        val OCHRE = EmakiPigment(0.16, 0.48, 1.25)
        val SLATE = EmakiPigment(1.12, 0.92, 0.7)
        val PLUM = EmakiPigment(0.7, 1.05, 0.62)
        val MIZU = EmakiPigment(1.05, 0.42, 0.36)
        val MATSU = EmakiPigment(1.12, 0.58, 0.86)
        val GATE_RED = EmakiPigment(0.16, 1.22, 1.5)
        val LEAF_RED = EmakiPigment(0.1, 0.86, 0.98)
        val BLOSSOM_PINK = EmakiPigment(0.05, 0.44, 0.27)
        val HAT_RED = EmakiPigment(0.14, 1.3, 1.45)
        val RUST_FUR = RUST.blended(OCHRE, 0.45)
        val FAWN = RUST.blended(SUMI, 0.35)
        val POND_GREEN = MOSS.blended(SUMI, 0.25)
    }
}

internal data class EmakiPoint(val x: Double, val y: Double)

internal fun clamp(x: Double, low: Double = 0.0, high: Double = 1.0): Double = if (x < low) low else if (x > high) high else x

internal fun smoothstep(from: Double, to: Double, x: Double): Double {
    val t = clamp((x - from) / (to - from))
    return t * t * (3 - 2 * t)
}

internal fun mix(a: Double, b: Double, t: Double): Double = a + (b - a) * t

/** Whole pixels from [from] up to [to], kept between 0 and [limit]. Empty when they do not meet. */
internal fun span(from: Double, to: Double, limit: Int): IntRange = max(0, from.toInt()) until min(limit, ceil(to).toInt())

/**
 * Mulberry32. A class, because a scene hands one stream of chance to many
 * helpers and each must continue where the last one stopped.
 */
internal class EmakiRandom(seed: Int) {
    private var state = seed

    operator fun invoke(): Double {
        state += 0x6D2B79F5
        var t = (state xor (state ushr 15)) * (1 or state)
        t = (t + ((t xor (t ushr 7)) * (61 or t))) xor t
        return ((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL) / 4_294_967_296.0
    }
}

/** Value noise on a fixed 256 x 256 lattice. Never written after it is built, so bands of one painting can share it. */
internal object EmakiNoise {
    private val lattice = EmakiRandom(7).let { random -> FloatArray(65_536) { random().toFloat() } }

    fun cell(index: Int): Double = lattice[index and 65_535].toDouble()

    operator fun invoke(x: Double, y: Double): Double {
        val left = floor(x)
        val top = floor(y)
        val column = left.toInt()
        val row = top.toInt()
        var fx = x - left
        var fy = y - top
        fx = fx * fx * (3 - 2 * fx)
        fy = fy * fy * (3 - 2 * fy)
        val a = column and 255
        val b = (column + 1) and 255
        val c = (row and 255) shl 8
        val d = ((row + 1) and 255) shl 8
        val lattice = lattice
        val upper = lattice[a + c] * (1 - fx) + lattice[b + c] * fx
        val lower = lattice[a + d] * (1 - fx) + lattice[b + d] * fx
        return upper * (1 - fy) + lower * fy
    }

    fun fractal(startX: Double, startY: Double, octaves: Int = 4): Double {
        var x = startX
        var y = startY
        var sum = 0.0
        var amplitude = 0.5
        var total = 0.0
        repeat(octaves) {
            sum += amplitude * this(x, y)
            total += amplitude
            amplitude *= 0.5
            x = x * 2.03 + 17.1
            y = y * 2.01 + 5.3
        }
        return sum / total
    }
}
