// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import org.walktalkmeditate.pilgrim.core.emaki.EmakiSpots.Gold
import org.walktalkmeditate.pilgrim.core.emaki.EmakiSpots.Place

/**
 * Night of lanterns: each walk after dark sets a paper lantern on the water.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiScene+Lanterns.swift:5-107@6b112a5`.
 */
internal fun paintLanterns(month: EmakiMonth, isWanted: () -> Boolean): EmakiStage {
    val setting = EmakiSetting(
        horizon = 0.56, skyDensity = 0.92, glow = 0.8, skyReach = 0.92, glowHeight = 0.5, moonY = 0.13, moonRadius = 0.056,
    )
    val stage = EmakiStage(month, setting, isWanted)
    val canvas = stage.canvas
    val facing = if (stage.isLeft) 1.0 else -1.0
    // At night mist and water lift toward moonlight instead of paper.
    canvas.paper = EmakiPigment(0.4, 0.5, 0.68)
    stage.paintReleasedRange(0.545)
    paintNightWater(stage)
    stage.place(
        EmakiSpots(
            gate = Place(stage.across(-0.27), 0.668, 92.0, tone = 1.0),
            birds = Place(stage.across(-0.02), 0.33, 0.2),
            gold = Gold(0.535, -facing),
        ),
    )
    for (walk in month.walks) stage.owned(walk) { float(walk, month.seatCount, stage) }

    val shore = if (stage.isLeft) 0.8 else 0.2
    canvas.paintRidge(
        EmakiRidge(
            x = shore * EmakiCanvas.W, width = EmakiCanvas.W * 0.34, height = 34.0, base = EmakiCanvas.H * 0.99, seed = 3.0,
            tone = 1.5, pigment = EmakiPigment.SUMI, foot = EmakiPigment.SUMI, sharp = 0.1, mist = 0.3,
        ),
    )
    canvas.paper = EmakiPigment(0.62, 0.68, 0.8)
    stage.place(
        EmakiSpots(
            grove = Place(shore + facing * 0.14, 0.975, 0.8),
            red = Place(shore + facing * 0.13, 0.975, 0.115),
            bloom = Place(shore + facing * 0.13, 0.975, 0.115),
            stones = Place(shore - facing * 0.12, 0.985, 0.9),
            flowers = Place(shore + facing * 0.06, 0.985, 1.1),
        ),
    )
    canvas.paper = EmakiPigment(0.945, 0.942, 0.92)
    stage.paintPilgrim(shore * EmakiCanvas.W, EmakiCanvas.H * 0.972, height = 74.0, facing = -facing)
    return stage
}

private fun paintNightWater(stage: EmakiStage) {
    val canvas = stage.canvas
    val width = EmakiCanvas.W
    val height = EmakiCanvas.H
    val seed = stage.month.id.toDouble()
    canvas.paintRidge(
        EmakiRidge(
            x = width * (if (stage.isLeft) 0.92 else 0.08), width = width * 0.62, height = height * 0.17, base = height * 0.6,
            seed = seed, tone = 1.1, pigment = EmakiPigment.INDIGO, foot = EmakiPigment.INDIGO, sharp = 0.6, mist = 0.7,
        ),
    )
    canvas.paintRidge(
        EmakiRidge(
            x = width * (if (stage.isLeft) 0.1 else 0.9), width = width * 0.46, height = height * 0.09, base = height * 0.605,
            seed = seed + 5, tone = 1.2, pigment = EmakiPigment.INDIGO, foot = EmakiPigment.INDIGO, sharp = 0.4, mist = 0.7,
        ),
    )
    val shore = height * 0.606
    val moonlit = EmakiPigment(0.8, 0.84, 0.88)
    canvas.rows(shore.toInt() until EmakiCanvas.HEIGHT) { row ->
        for (column in 0 until EmakiCanvas.WIDTH) {
            val index = row * EmakiCanvas.WIDTH + column
            val below = index / width - shore
            if (below >= 0) canvas.lift(index, smoothstep(0.0, 10.0, below), moonlit)
        }
    }
    stage.wash(EmakiPigment.INDIGO) { x, y ->
        if (y < shore) return@wash 0.0
        val below = y - shore
        val streak = 0.88 + 0.24 * EmakiNoise(x * 0.006, y * 0.07)
        val deep = (0.85 + 0.55 * below / (height - shore)) * streak * smoothstep(0.0, 14.0, below)
        val ripple = smoothstep(0.6, 0.78, EmakiNoise.fractal(x * 0.005, y * 0.15, 3)) * 0.22
        deep + ripple * smoothstep(0.0, 60.0, below)
    }
}

/** Lanterns drift out in a loose spiral, nearer ones larger. */
private fun float(walk: EmakiMonth.Walk, count: Int, stage: EmakiStage) {
    val seat = walk.seat ?: walk.index
    stage.apart(200 + seat) {
        val near = ((seat + 0.5) / count).pow(1.25)
        val spread = mix(0.4, 0.34, near) * sqrt(0.35 + 0.65 * stage.r())
        val x = clamp(0.5 + cos(seat * 2.399) * spread, 0.07, 0.93) * EmakiCanvas.W
        stage.paintPaperLantern(x, mix(EmakiCanvas.H * 0.632, EmakiCanvas.H * 0.93, near), radius = mix(7.0, 34.0, near))
    }
}

/** A lit paper lantern on the water, over its broken reflection. */
private fun EmakiStage.paintPaperLantern(x: Double, y: Double, radius: Double) {
    val glow = EmakiPigment(1.0, 0.76, 0.4)
    for (k in 0 until 9) {
        val top = y + radius * (1.5 + k * 1.05)
        val amount = 0.62 * (1 - k / 9.0).pow(1.3)
        val half = radius * (0.8 + r() * 0.8) * (1 + k * 0.1)
        val tall = radius * 0.42
        for (row in span(top, top + tall, EmakiCanvas.HEIGHT)) {
            val swell = sin(PI * clamp((row - top) / tall))
            for (column in span(x - half, x + half, EmakiCanvas.WIDTH)) {
                val soft = 1 - smoothstep(0.5, 1.0, abs(column - x) / half)
                canvas.lift(row * EmakiCanvas.WIDTH + column, amount * soft * swell, glow)
            }
        }
    }
    paintLantern(x, y, radius * 2.1)
    val box = EmakiCanvas.Box(x - radius * 2, y - radius * 2, x + radius * 2, y + radius * 2)
    fun fill(dx: Double, dy: Double, width: Double, height: Double, corner: Double = 0.0) =
        brush.fillRect(x + dx * radius, y + dy * radius, width * radius, height * radius, corner * radius)
    brush.alpha = 1.0
    fill(-0.52, -0.78, 1.04, 1.5, corner = 0.16)
    canvas.wipe(EmakiPigment(1.0, 0.87, 0.58), 0.96, box)
    fill(-0.58, -0.86, 1.16, 0.1)
    fill(-0.66, 0.72, 1.32, 0.13)
    brush.alpha = 0.35
    fill(-0.02, -0.78, 0.05, 1.5)
    canvas.press(EmakiPigment.SUMI, 1.4, box)
}
