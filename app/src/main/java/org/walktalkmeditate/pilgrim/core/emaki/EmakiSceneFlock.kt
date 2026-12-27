// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import org.walktalkmeditate.pilgrim.core.emaki.EmakiSpots.Gold
import org.walktalkmeditate.pilgrim.core.emaki.EmakiSpots.Place

/**
 * The great flock: much talking. A huge sky and birds turning together.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiScene+Flock.swift:5-107@6b112a5`.
 */
internal fun paintFlock(month: EmakiMonth, isWanted: () -> Boolean): EmakiStage {
    val setting = EmakiSetting(
        horizon = 0.82, glow = 1.25, skyReach = 0.8, glowHeight = 0.7, moonX = if (month.id % 2 != 0) 0.68 else 0.3, moonY = 0.3,
        moonRadius = 0.095,
    )
    val stage = EmakiStage(month, setting, isWanted)
    // Here the moon's place decides the sides, not the stream of chance.
    val isLeft = stage.moon.x < 0.5
    val side = if (isLeft) 1.0 else -1.0
    fun across(distance: Double) = 0.5 + side * distance
    stage.shared(month.walks.filter { it.talkMinutes > 0 }) { stage.apart(29) { paintTurningFlock(stage, isLeft) } }
    stage.paintFarHills(5) { index, count, rise ->
        val along = index.toDouble() / (count - 1)
        EmakiRidge(
            x = EmakiCanvas.W * (0.02 + along), width = EmakiCanvas.W * 0.28,
            height = EmakiCanvas.H * mix(0.02, 0.05, stage.r()) * rise,
            base = EmakiCanvas.H * (0.825 + 0.016 * along), seed = index * 5.1, tone = 0.5,
            pigment = stage.ground.land, foot = stage.ground.foot, sharp = 0.5,
        )
    }
    stage.paintAir(horizon = 0.825)
    stage.place(
        EmakiSpots(
            gate = Place(across(0.02), 0.872, 66.0),
            grove = Place(across(-0.42), 0.862, 0.55),
            red = Place(across(-0.24), 0.866, 0.08),
            bloom = Place(across(-0.38), 0.868, 0.07),
            gold = Gold(0.775, -side),
        ),
    )
    paintFlockWater(stage, isLeft)
    stage.shared(month.walks) { paintFlockShore(stage, shore = if (isLeft) 0.82 else 0.18, side = side) }
    return stage
}

private fun paintFlockWater(stage: EmakiStage, isLeft: Boolean) {
    val home = stage.returningWalk
    val first = stage.month.walks.firstOrNull()
    if (home != null) {
        val x = EmakiCanvas.W * (if (isLeft) 0.36 else 0.64)
        stage.owned(home) { stage.paintReturningLake(home, x, EmakiCanvas.H * 0.925, EmakiCanvas.W * 0.5, tilt = 0.17) }
    } else if (first != null) {
        val shape = EmakiRiverShape(sway = 0.26, power = 1.4, nearWidth = 60.0)
        val stream = riverPoints(first, far = EmakiCanvas.H * 0.845, near = EmakiCanvas.H * 1.01, shape = shape)
        stage.owned(first) { stage.paintFlow(stream) }
    }
}

private fun paintFlockShore(stage: EmakiStage, shore: Double, side: Double) {
    val r = stage.r
    val width = EmakiCanvas.W
    val height = EmakiCanvas.H
    stage.canvas.paintRidge(
        EmakiRidge(
            x = shore * width, width = width * 0.36, height = 26.0, base = height * 0.915, seed = 6.0, tone = 0.95,
            pigment = stage.ground.land, foot = stage.ground.foot, sharp = 0.1, mist = 0.6,
        ),
    )
    for (place in -1..1) {
        val tall = height * (0.1 + r() * 0.035)
        val tilt = (r() - 0.5) * 0.6
        stage.canvas.sketchPine(width * (shore + place * 0.075), height * 0.902, tall, r, tilt)
    }
    stage.canvas.press(stage.ground.land, 1.3)
    stage.place(EmakiSpots(stones = Place(shore + side * 0.1, 0.925, 0.8), flowers = Place(shore - side * 0.1, 0.93, 0.9)))
    stage.paintPilgrim(width * (shore - side * 0.2), height * 0.912, height = 52.0, facing = -side)
}

/** One bird for every few seconds of talk, strung along a turning path. */
private fun paintTurningFlock(stage: EmakiStage, isLeft: Boolean) {
    val r = stage.r
    val brush = stage.brush
    val minutes = stage.month.walks.sumOf { it.talkMinutes }
    val turn = flightPath(r, isLeft)
    brush.isRound = true
    repeat(min(3200, (minutes * 8).toInt())) {
        val t = r()
        val here = turn(t)
        val next = turn(min(1.0, t + 0.02))
        val a = atan2(next.y - here.y, next.x - here.x)
        val swell = sin(PI * clamp(t * 1.04)).pow(1.3)
        val band = 26 + 110 * swell * (0.55 + 0.9 * EmakiNoise(t * 7 + stage.month.id, 2.0))
        val out = (r() + r() + r() - 1.5) / 1.5 * band * 1.35
        val along = (r() - 0.5) * 60
        val x = here.x - sin(a) * out + cos(a) * along
        val y = here.y + cos(a) * out * 0.8 + sin(a) * along
        val k = (2.6 + 3.6 * r()) * mix(0.75, 1.35, t)
        val tilt = a * 0.25
        brush.lineWidth = k * 0.3
        for (side in -1..1 step 2) {
            brush.alpha = 0.65 + r() * 0.35
            stage.strokeCurve(
                from = EmakiPoint(x, y), control = EmakiPoint(x + side * k * 0.5, y - k * 0.65),
                to = EmakiPoint(x + side * k * cos(tilt), y - k * 0.05 + side * k * sin(tilt)),
            )
        }
    }
    stage.canvas.press(EmakiPigment.SUMI, 1.2)
}

private val flightShapes = listOf(
    listOf(0.92 to 0.13, 0.55 to 0.2, 0.7 to 0.4, 0.36 to 0.55, 0.16 to 0.62),
    listOf(0.6 to 0.1, 0.88 to 0.22, 0.62 to 0.36, 0.78 to 0.52, 0.42 to 0.64),
    listOf(0.2 to 0.6, 0.46 to 0.66, 0.84 to 0.52, 0.8 to 0.28, 0.52 to 0.13),
)

/** A smooth curve through five loose places, one of three shapes. */
private fun flightPath(r: EmakiRandom, isLeft: Boolean): (Double) -> EmakiPoint {
    // All three are drawn before one is chosen, so the choice never shifts the chance that follows.
    val shapes = flightShapes.map { shape ->
        shape.map { (x, y) ->
            val px = clamp((if (isLeft) x else 1 - x) + (r() - 0.5) * 0.1 * 1.6, 0.06, 0.94)
            EmakiPoint(px * EmakiCanvas.W, (y + (r() - 0.5) * 0.1) * EmakiCanvas.H)
        }
    }
    val path = shapes[(r() * 3).toInt()]
    fun spline(a: Double, b: Double, c: Double, d: Double, f: Double): Double {
        val linear = (c - a) * f
        val square = (2 * a - 5 * b + 4 * c - d) * f * f
        val cube = (3 * b - a - 3 * c + d) * f * f * f
        return 0.5 * (2 * b + linear + square + cube)
    }
    return { t ->
        val u = t * 4
        val index = min(3, u.toInt())
        val f = u - index
        val a = path[max(0, index - 1)]
        val b = path[index]
        val c = path[index + 1]
        val d = path[min(4, index + 2)]
        EmakiPoint(spline(a.x, b.x, c.x, d.x, f), spline(a.y, b.y, c.y, d.y, f))
    }
}
