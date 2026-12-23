// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.pow
import kotlin.math.sin
import org.walktalkmeditate.pilgrim.core.emaki.EmakiSpots.Gold
import org.walktalkmeditate.pilgrim.core.emaki.EmakiSpots.Place

/**
 * Bridge in rain: rainy walks. Slanting rain and a small bridge.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiScene+Rain.swift:5-149@6b112a5`.
 */
internal fun paintRain(month: EmakiMonth, isWanted: () -> Boolean): EmakiStage {
    val setting = EmakiSetting(
        horizon = 0.44, skyDensity = 1.25, glow = 0.35, gray = 0.75, skyReach = 0.36, moonY = 0.16, moonRadius = 0.052,
        land = EmakiPigment.INDIGO.blended(EmakiPigment.SUMI, 0.35), foot = EmakiPigment.SLATE,
        water = EmakiPigment.INDIGO.blended(EmakiPigment.SLATE, 0.3),
    )
    val stage = EmakiStage(month, setting, isWanted)
    val facing = if (stage.isLeft) 1.0 else -1.0
    paintRainyDistance(stage)
    // Rain is already the subject here, so the far distance keeps only the other weather.
    stage.paintAir(horizon = 0.45, marks = EmakiMarks(month.walks.filter { it.condition != EmakiWeather.RAIN }))
    stage.place(
        EmakiSpots(
            gate = Place(stage.across(0.28), 0.512, 82.0),
            grove = Place(stage.across(0.1), 0.47, 0.6),
            red = Place(stage.across(-0.16), 0.474, 0.078),
            bloom = Place(stage.across(-0.3), 0.474, 0.07),
            birds = Place(stage.across(0.12), 0.3, 0.2),
            gold = Gold(0.375, facing),
        ),
    )
    stage.shared(month.walks) { paintBridge(stage, facing) }
    paintRainyBank(stage)
    paintRainfall(stage, facing)
    return stage
}

private fun paintRainyDistance(stage: EmakiStage) {
    val r = stage.r
    val width = EmakiCanvas.W
    val height = EmakiCanvas.H
    stage.wash(EmakiPigment.SUMI) { x, y ->
        val low = y / height + (EmakiNoise.fractal(x * 0.004, y * 0.012, 3) - 0.5) * 0.16
        0.85 * (1 - smoothstep(0.0, 0.2, low)).pow(1.2)
    }
    stage.paintReleasedRange(0.43)
    repeat(26) {
        val x = r() * width
        val tall = height * (0.035 + r() * 0.045)
        stage.canvas.sketchPine(x, height * 0.462, tall, r, lean = 0.0)
    }
    stage.canvas.press(EmakiPigment.SLATE, 0.62)
    stage.canvas.paintRidge(
        EmakiRidge(
            x = width * 0.5, width = width * 0.8, height = 14.0, base = height * 0.47, seed = 2.0, tone = 0.5,
            pigment = EmakiPigment.SLATE, foot = EmakiPigment.SLATE, sharp = 0.1, mist = 0.5,
        ),
    )
    val shore = height * 0.475
    stage.wash(stage.ground.water) { x, y ->
        if (y < shore) return@wash 0.0
        val below = y - shore
        val ripple = smoothstep(0.55, 0.75, EmakiNoise.fractal(x * 0.006, y * 0.11, 3)) * 0.22
        smoothstep(0.0, 16.0, below) * (0.34 + 0.3 * below / (height - shore) + ripple)
    }
}

private class Bridge(val level: Double, val start: Double, val end: Double, val rise: Double, val slope: Double) {
    fun deck(x: Double): Double {
        val arch = rise * sin(PI * clamp((x - start) / (end - start)))
        return level - arch + (x - EmakiCanvas.W / 2) * 0.055 * slope
    }

    fun pier(index: Int): Double = mix(start, end, (index + 0.5) / 6)
}

private fun paintBridge(stage: EmakiStage, facing: Double) {
    val r = stage.r
    val brush = stage.brush
    val canvas = stage.canvas
    val isLeft = stage.isLeft
    val bridge = Bridge(
        level = EmakiCanvas.H * (0.68 + r() * 0.06), start = -40 - r() * 260 * (if (isLeft) 1 else 0),
        end = EmakiCanvas.W + 40 + r() * 260 * (if (isLeft) 0 else 1), rise = EmakiCanvas.H * (0.075 + r() * 0.065),
        slope = facing,
    )
    paintPiers(bridge, stage)

    val steps = generateSequence(bridge.start) { it + 12 }.takeWhile { it <= bridge.end }.toList()
    fun band(offset: Double, thickness: Double, alpha: Double) {
        brush.alpha = alpha
        brush.polygon(
            steps.map { EmakiPoint(it, bridge.deck(it) + offset) } +
                steps.asReversed().map { EmakiPoint(it, bridge.deck(it) + offset + thickness) },
        )
        brush.fill()
    }
    band(-6.0, 34.0, 1.0)
    canvas.wipe(EmakiPigment(0.86, 0.78, 0.66), 0.92)
    band(-6.0, 34.0, 0.42)
    canvas.press(EmakiPigment.OCHRE.blended(EmakiPigment.RUST, 0.45), 0.9)
    band(22.0, 9.0, 1.0)
    band(-6.0, 4.0, 1.0)
    canvas.press(EmakiPigment.SUMI, 1.3)
    val walker = EmakiCanvas.W * (if (isLeft) 0.6 else 0.4)
    stage.paintPilgrim(walker, bridge.deck(walker) - 2, height = 96.0, facing = -facing)
    // The rail comes last, so the walker stands behind it.
    band(-44.0, 7.0, 1.0)
    var post = bridge.start
    while (post < bridge.end) {
        brush.fillRect(post, bridge.deck(post) - 52, width = 8.0, height = 52.0)
        post += 74
    }
    canvas.press(EmakiPigment.SUMI.blended(EmakiPigment.RUST, 0.3), 1.2)
}

private fun paintPiers(bridge: Bridge, stage: EmakiStage) {
    val r = stage.r
    val brush = stage.brush
    fun line(x0: Double, y0: Double, x1: Double, y1: Double, width: Double) {
        brush.lineWidth = width
        brush.stroke(EmakiPoint(x0, y0), EmakiPoint(x1, y1))
    }
    brush.alpha = 1.0
    brush.isRound = false
    for (index in 0 until 6) {
        val x = bridge.pier(index)
        for (side in -1..1 step 2) line(x + side * 17, bridge.deck(x), x + side * 25, bridge.level + 108, width = 12.0)
        line(x - 34, bridge.level + 20, x + 34, bridge.level + 14, width = 8.0)
    }
    stage.canvas.press(EmakiPigment.SUMI.blended(EmakiPigment.RUST, 0.25), 1.15)
    for (index in 0 until 6) {
        val x = bridge.pier(index)
        for (step in 0 until 8) {
            val y = bridge.level + 116 + step * 15
            brush.alpha = 0.5 * (1 - step / 8.0)
            val left = x - 32 + r() * 10
            val right = x + 30 - r() * 10
            line(left, y, right, y, width = 6.0)
        }
    }
    stage.canvas.press(EmakiPigment.SUMI, 0.7)
}

/** A near bank, only when there is something to stand on it. */
private fun paintRainyBank(stage: EmakiStage) {
    if (stage.marks.waypoints == 0 && stage.marks.photos.isEmpty()) return
    stage.canvas.paintRidge(
        EmakiRidge(
            x = EmakiCanvas.W * stage.across(-0.36), width = EmakiCanvas.W * 0.3, height = 38.0, base = EmakiCanvas.H * 0.985,
            seed = 7.0, tone = 1.1, pigment = stage.ground.land, foot = stage.ground.land, sharp = 0.1, mist = 0.3,
        ),
    )
    stage.place(EmakiSpots(stones = Place(stage.across(-0.38), 0.968, 1.0), flowers = Place(stage.across(-0.27), 0.975, 1.1)))
}

private class RainSheet(val count: Int, val strength: Double, val slant: Double, val pigment: EmakiPigment)

private val rainSheets = listOf(RainSheet(330, 0.62, 0.2, EmakiPigment.SUMI), RainSheet(230, 0.5, 0.27, EmakiPigment.SLATE))

private fun paintRainfall(stage: EmakiStage, facing: Double) {
    val r = stage.r
    val brush = stage.brush
    val heaviness = clamp(stage.month.seatCount / 6.0, 0.4, 1.0)
    brush.isRound = true
    for (sheet in rainSheets) {
        repeat(ceil(sheet.count * heaviness).toInt()) {
            val x = r() * EmakiCanvas.W * 1.3 - EmakiCanvas.W * 0.15
            val y = r() * EmakiCanvas.H * 1.1 - 120
            val length = 150 + r() * 280
            brush.alpha = 0.22 + r() * 0.4
            brush.lineWidth = 0.7 + r() * 0.9
            brush.stroke(EmakiPoint(x, y), EmakiPoint(x - facing * length * sheet.slant, y + length))
        }
        stage.canvas.press(sheet.pigment, sheet.strength)
    }
}
