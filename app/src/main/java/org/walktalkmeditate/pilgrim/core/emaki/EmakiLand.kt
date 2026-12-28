// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

internal data class EmakiSky(
    val high: EmakiPigment,
    val low: EmakiPigment,
    val density: Double,
    val reach: Double,
    val glow: Double,
    val glowHeight: Double,
)

internal data class EmakiMoonDisc(val x: Double, val y: Double, val radius: Double, val tint: EmakiPigment?)

/** @property profile height along the ridge, 0 at its left end and 1 at its right. */
internal data class EmakiRidge(
    val x: Double,
    val width: Double,
    val height: Double,
    val base: Double,
    val seed: Double,
    val tone: Double,
    val pigment: EmakiPigment,
    val foot: EmakiPigment,
    val snow: Double = 0.0,
    val rough: Double = 1.0,
    val sharp: Double = 1.0,
    val mist: Double = 1.0,
    val profile: ((Double) -> Double)? = null,
)

/** Ported from `Pilgrim/Models/Emaki/EmakiCanvas+Land.swift:22-156@6b112a5`. */
internal fun EmakiCanvas.paintSky(sky: EmakiSky, moon: EmakiMoonDisc) {
    val mx = moon.x * EmakiCanvas.W
    val my = moon.y * EmakiCanvas.H
    val radius = moon.radius * EmakiCanvas.W
    rows(0 until EmakiCanvas.HEIGHT) { row ->
        val y = row.toDouble()
        for (column in 0 until EmakiCanvas.WIDTH) {
            val x = column.toDouble()
            val index = row * EmakiCanvas.WIDTH + column
            val drift = EmakiNoise.fractal(x * 0.0028, y * 0.0075) - 0.5
            val at = y / EmakiCanvas.H + drift * 0.13
            val streak = 0.86 + 0.28 * EmakiNoise(x * 0.006, y * 0.05)
            var wash = sky.density * (1 - smoothstep(0.0, sky.reach, at)).pow(1.35) * streak
            val offGlow = (at - sky.glowHeight) / 0.075
            var glow = sky.glow * exp(-offGlow * offGlow)
            val distance = sqrt((x - mx) * (x - mx) + (y - my) * (y - my))
            val edge = radius + (EmakiNoise(x * 0.05, y * 0.05) - 0.5) * 1.6
            val inside = 1 - smoothstep(edge - 1.4, edge + 1.4, distance)
            val halo = exp(-max(0.0, distance - radius) / (radius * 1.1)) * 0.5
            wash *= 1 - halo
            glow *= 1 - halo * 0.4
            if (inside > 0) {
                val sea = smoothstep(0.46, 0.72, EmakiNoise.fractal(x * 0.017 + 3, y * 0.017 + 9)) * 0.085
                wash = mix(wash, 0.015 + sea, inside)
                glow *= 1 - inside
                if (moon.tint != null) ink(index, inside * 0.24 * (0.85 + 0.3 * EmakiNoise(x * 0.03, y * 0.03)), moon.tint)
            }
            ink(index, wash, sky.high)
            if (glow > 0.002) ink(index, glow, sky.low)
        }
    }
}

/** How high the ridge stands above its base in every column. */
private fun ridgeLine(ridge: EmakiRidge, x0: Int, x1: Int): DoubleArray {
    val seed = ridge.seed
    val half = ridge.sharp * 0.5
    val steep = mix(1.05, 1.9, half)
    val plain = mix(0.8, 0.42, half)
    val jagged = mix(0.24, 0.66, half)
    val stretch = sqrt(ridge.width / 300)
    return DoubleArray(x1 - x0 + 1) { place ->
        val x = (x0 + place).toDouble()
        val u = (x - ridge.x) / ridge.width
        // Beyond the half width the study got NaN here and drew nothing.
        val envelope = max(0.0, 1 - abs(u).pow(1.25)).pow(steep)
        val shape = ridge.profile?.invoke(clamp((u + 1) / 2)) ?: 1.0
        val fold = 1 - abs(2 * EmakiNoise.fractal(x * 0.0105 / stretch + seed, seed * 1.7, 5) - 1)
        val fine = (EmakiNoise.fractal(x * 0.055 + seed * 3, seed) - 0.5) * 0.11 * ridge.rough
        val rise = envelope * (plain + jagged * fold) * shape + fine * envelope
        (ridge.height * clamp(rise, 0.0, 1.4)).toFloat().toDouble()
    }
}

/** Dark crest, washed body with fold marks, foot lost in mist. */
internal fun EmakiCanvas.paintRidge(ridge: EmakiRidge) {
    val seed = ridge.seed
    val h = ridge.height
    val paper = this.paper
    val mist = ridge.mist * damp
    val x0 = max(0, (ridge.x - ridge.width).toInt())
    val x1 = min(EmakiCanvas.WIDTH - 1, (ridge.x + ridge.width).toInt())
    if (x1 < x0) return
    val peaks = ridgeLine(ridge, x0, x1)
    val foot = ridge.base + h * 0.1
    val tail = 26 + h * 0.42
    val highest = ridge.base - peaks.max()
    val firstRow = max(0, floor(highest - 1).toInt())
    val lastRow = min(EmakiCanvas.HEIGHT - 1, (foot + tail).toInt())
    rows(firstRow..lastRow) { row ->
        val y = row.toDouble()
        for (column in x0..x1) {
            val place = column - x0
            val crestY = ridge.base - peaks[place]
            if (y < floor(crestY - 1)) continue
            val x = column.toDouble()
            val v = y - crestY
            val index = row * EmakiCanvas.WIDTH + column
            val side = 1 - smoothstep(0.7, 1.0, abs((x - ridge.x) / ridge.width))
            val cover = smoothstep(-1.0, 1.2, v) * side
            if (cover <= 0) continue
            val slope = if (column > x0 + 6 && column < x1 - 6) (peaks[place + 6] - peaks[place - 6]) / 12 else 0.0
            val f = clamp(v / max(30.0, h * 1.02))
            val whole = foot - crestY
            val q = v / whole
            val drift = EmakiNoise.fractal(x * 0.0045 + seed, (y + top) * 0.013, 3)
            val fade = 1 - smoothstep(0.2 + 0.42 * drift, 0.6 + 0.52 * drift, f * mist)
            val gone = 1 - smoothstep(0.92, 1 + tail / whole, q + (drift - 0.5) * 0.5)
            lift(index, cover * gone, paper)
            if (q >= 1) continue
            val sx = x + v * slope * 0.55 + (EmakiNoise.fractal(x * 0.02, (y + top) * 0.012, 2) - 0.5) * 34
            val crease = 1 - abs(2 * EmakiNoise.fractal(sx * 0.021 + seed * 5, v * 0.0055 + seed) - 1)
            val stroke = smoothstep(0.7, 0.97, crease) * (0.35 + 0.65 * EmakiNoise(sx * 0.16, v * 0.035))
            val dry = 0.72 + 0.56 * EmakiNoise(x * 0.33, (y + top) * 0.11 + seed)
            val lit = clamp(0.62 + slope * 0.55, 0.22, 1.15)
            var crest = exp(-v / (2.2 + h * 0.01)) * (0.45 + 0.8 * EmakiNoise(x * 0.035 + seed, 3.0))
            var body = (0.2 + 0.3 * lit) * exp(-v / (h * 0.55)) + stroke * 0.62 * lit
            if (ridge.snow > 0) {
                val line = ridge.snow * h * (0.26 + 0.42 * EmakiNoise.fractal(x * 0.018 + seed, v * 0.012, 3))
                val bare = smoothstep(line * 0.72, line * 1.12, v)
                body = body * bare + stroke * 0.16 * (1 - bare) * lit
                crest *= 0.34
            }
            val sunk = 1 - smoothstep(0.45, 0.97, q + (drift - 0.5) * 0.35)
            val density = ridge.tone * (crest * 1.25 + body) * dry * fade * cover * sunk
            val turn = smoothstep(0.12, 0.75, f)
            ink(index, density * (1 - turn * 0.72), ridge.pigment)
            ink(index, density * turn * 1.05, ridge.foot)
        }
    }
    claimMiddles(EmakiCanvas.Box(x0.toDouble(), highest, x1.toDouble(), ridge.base)) { x, y ->
        val place = x.toInt() - x0
        place in peaks.indices && y >= ridge.base - peaks[place] && y <= ridge.base
    }
}

internal fun EmakiCanvas.paintMist(y: Double, height: Double, amount: Double, seed: Double = 0.0) {
    val paper = this.paper
    val to = min(EmakiCanvas.HEIGHT, ceil(y + height * 2.4).toInt())
    rows(max(0, (y - height * 2.4).toInt()) until to) { row ->
        for (column in 0 until EmakiCanvas.WIDTH) {
            val drift = EmakiNoise.fractal(column * 0.004 + seed, (row + top) * 0.011, 3) - 0.5
            val q = (row - y) / height + drift * 1.7
            lift(row * EmakiCanvas.WIDTH + column, amount * exp(-q * q * 1.5), paper)
        }
    }
}

internal fun EmakiCanvas.paintDot(x: Double, y: Double, radius: Double, amount: Double, color: EmakiPigment) {
    var row = max(0, (y - radius - 1).toInt())
    while (row < min(EmakiCanvas.H, y + radius + 2)) {
        var column = max(0, (x - radius - 1).toInt())
        while (column < min(EmakiCanvas.W, x + radius + 2)) {
            val dx = column - x
            val dy = row - y
            val edge = smoothstep(radius - 0.8, radius + 0.8, sqrt(dx * dx + dy * dy))
            lift(row * EmakiCanvas.WIDTH + column, amount * (1 - edge), color)
            column += 1
        }
        row += 1
    }
}
