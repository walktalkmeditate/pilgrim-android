// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import kotlin.math.max
import kotlin.math.min
import org.walktalkmeditate.pilgrim.core.emaki.EmakiSpots.Gold
import org.walktalkmeditate.pilgrim.core.emaki.EmakiSpots.Place

/**
 * Still water: much meditation. A low horizon and its reflection.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiScene+Still.swift:5-81@6b112a5`.
 */
internal fun paintStill(month: EmakiMonth, isWanted: () -> Boolean): EmakiStage {
    val setting = EmakiSetting(horizon = 0.5, glow = 0.62, skyReach = 0.46, glowHeight = 0.4, moonY = 0.235, moonRadius = 0.105)
    val stage = EmakiStage(month, setting, isWanted)
    val facing = if (stage.isLeft) 1.0 else -1.0
    stage.paintReleasedRange(0.485)
    stage.shared(month.walks) { paintFarShore(stage) }
    stage.paintAir(horizon = 0.485)
    stage.place(
        EmakiSpots(
            gate = Place(stage.across(-0.12), 0.505, 74.0),
            grove = Place(stage.across(0.4), 0.497, 0.7),
            red = Place(stage.across(0.02), 0.5, 0.085),
            bloom = Place(stage.across(0.1), 0.5, 0.075),
            birds = Place(stage.across(-0.05), 0.345, 0.2),
            gold = Gold(0.418, -facing),
        ),
    )
    reflect(stage)
    stage.shared(month.walks) { paintNearShore(stage) }
    stage.place(EmakiSpots(stones = Place(stage.across(0.27), 0.902, 0.9), flowers = Place(stage.across(0.2), 0.905, 1.0)))
    stage.paintPilgrim(EmakiCanvas.W * (if (stage.isLeft) 0.66 else 0.34), EmakiCanvas.H * 0.893, height = 64.0, facing = -facing)
    return stage
}

private fun paintFarShore(stage: EmakiStage) {
    val r = stage.r
    val x = if (stage.isLeft) 0.8 else 0.2
    val inward = if (stage.isLeft) -1 else 1
    stage.canvas.paintRidge(
        EmakiRidge(
            x = x * EmakiCanvas.W, width = EmakiCanvas.W * 0.4, height = EmakiCanvas.H * 0.028, base = EmakiCanvas.H * 0.505,
            seed = 4.0, tone = 0.85, pigment = stage.ground.land, foot = stage.ground.foot, sharp = 0.1, mist = 0.6,
        ),
    )
    for (place in 0 until 4) {
        val height = EmakiCanvas.H * (0.115 - 0.017 * place + r() * 0.02)
        val tilt = (r() - 0.5) * 0.5
        stage.canvas.sketchPine(EmakiCanvas.W * (x + (place - 1.5) * 0.07 * inward), EmakiCanvas.H * 0.493, height, r, tilt)
    }
    stage.canvas.press(stage.ground.land, 1.15)
}

/** Everything above the shoreline again, upside down. The longer you sat, the clearer it holds. */
private fun reflect(stage: EmakiStage) {
    val canvas = stage.canvas
    val paper = canvas.paper
    val water = stage.ground.water
    val width = EmakiCanvas.WIDTH
    val shore = (EmakiCanvas.H * 0.507).toInt()
    val depth = EmakiCanvas.H - shore
    val sat = clamp(stage.month.walks.sumOf { it.sitMinutes } / 120)
    val above = canvas.pixels.copyOf((shore + 1) * width * 3)
    canvas.rows(shore until EmakiCanvas.HEIGHT) { row ->
        val y = row.toDouble()
        val d = y - shore
        val q = d / depth
        val restless = (2 + 60 * q) * mix(1.6, 0.55, sat)
        val clarity = mix(0.88, 0.42, q)
        for (column in 0 until width) {
            val x = column.toDouble()
            val ripple = (EmakiNoise.fractal(x * 0.01, y * 0.22, 2) - 0.5) * restless
            val wave = (EmakiNoise(x * 0.015, y * 0.6) - 0.5) * (2 + 14 * q)
            val fromRow = max(0, min(shore - 1, (shore - 1 - d * 0.985 + wave).toInt()))
            val from = (fromRow * width + max(0, min(width - 1, (x + ripple).toInt()))) * 3
            val index = row * width + column
            for (channel in 0 until 3) {
                canvas.pixels[index * 3 + channel] = mix(paper[channel], above[from + channel].toDouble(), clarity).toFloat()
            }
            val streak = smoothstep(0.64, 0.8, EmakiNoise.fractal(x * 0.004, y * 0.2, 3)) * 0.15
            canvas.ink(index, 0.07 + 0.1 * q + streak * smoothstep(0.02, 0.3, q), water)
        }
    }
    stage.reflectionY = shore + (shore - stage.moon.y * EmakiCanvas.H) / 0.985
    canvas.paintMist(shore + 1.0, height = 9.0, amount = 0.55, seed = 2.0)
}

private fun paintNearShore(stage: EmakiStage) = stage.veiled(EmakiPigment(0.8, 0.84, 0.87)) {
    for (place in 0 until 3) {
        val middle = if (place == 1) 1 else 0
        stage.canvas.paintRidge(
            EmakiRidge(
                x = EmakiCanvas.W * ((if (stage.isLeft) 0.2 else 0.8) + (place - 1) * 0.055), width = 34.0 + 16 * middle,
                height = 20.0 + 18 * middle, base = EmakiCanvas.H * (0.815 + 0.012 * place), seed = place * 3.0 + stage.month.id,
                tone = 1.05, pigment = stage.ground.land, foot = stage.ground.land, sharp = 0.2, mist = 0.35,
            ),
        )
    }
    stage.canvas.paintRidge(
        EmakiRidge(
            x = EmakiCanvas.W * (if (stage.isLeft) 0.74 else 0.26), width = EmakiCanvas.W * 0.3, height = 22.0,
            base = EmakiCanvas.H * 0.905, seed = 8.0, tone = 0.95, pigment = stage.ground.land, foot = stage.ground.foot,
            rough = 2.0, sharp = 0.1, mist = 0.5,
        ),
    )
}
