// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.graphics.Bitmap
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.emaki.EmakiGround
import org.walktalkmeditate.pilgrim.core.emaki.EmakiNoise
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPigment
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRandom
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRiverPoint
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStage
import org.walktalkmeditate.pilgrim.core.emaki.mix
import org.walktalkmeditate.pilgrim.core.emaki.paintBlossom
import org.walktalkmeditate.pilgrim.core.emaki.paintFlow
import org.walktalkmeditate.pilgrim.core.emaki.paintGate
import org.walktalkmeditate.pilgrim.core.emaki.paintLake
import org.walktalkmeditate.pilgrim.core.emaki.smoothstep
import org.walktalkmeditate.pilgrim.core.emaki.veiled
import org.walktalkmeditate.pilgrim.core.ink.InkTile.Kind
import org.walktalkmeditate.pilgrim.domain.WalkMode

// Ported from `Pilgrim/Models/Ink/InkPainter+Scroll.swift`.

/**
 * One scene of the scroll in one light, without the walker. It knows nothing
 * of anybody's walks, because everyone can see a locked screen.
 *
 * @property isMisty the clearing before anybody has found it.
 */
internal data class InkScrollScene(
    val kind: Kind, val paper: InkPaper, val light: InkHomeLight, val dayOfYear: Double, val moon: InkToday.Moon, val isMisty: Boolean = false,
) {
    /** For its sky, which is that of Path. */
    val today: InkToday by lazy {
        InkToday(
            paper = paper, mode = WalkMode.Wander, room = InkToday.Room(stand = HORIZON + 400, foot = 2174.0, clock = 0.0), dayOfYear = dayOfYear,
            sunElevation = light.sun, moon = moon, water = null, marks = emptyList(), landHeight = 0.0, passes = emptyList(),
        )
    }

    companion object {
        const val TALL = 431
        const val HORIZON = 205.0
    }
}

/** Slow enough that callers must stay off the main thread. Null when it is no longer wanted. */
internal fun InkPainter.paint(scene: InkScrollScene, isWanted: () -> Boolean = { true }): Bitmap? {
    val stage = stage(isWanted)
    val today = scene.today
    val canvas = stage.canvas
    val isNight = today.paper != InkPaper.LIGHT || today.night > 0.5
    val land = ground(today)
    val light = if (isNight) NIGHT_WATER else land
    canvas.paper = PAPER
    canvas.damp = 1.0
    canvas.isWindow = true
    canvas.fill(PAPER)
    stage.ground = EmakiGround.on(today.dayOfYear)
    canvas.paintSky(today)
    stage.paintRange(scene, snow = if (hasSnow(today)) 0.75 else 0.0, isLow = today.paper != InkPaper.LIGHT)
    canvas.darken(today)
    stage.paintThings(scene, land, light, isNight)
    stage.veiled(if (isNight) NIGHT_TRAIL else land) { stage.paintTrail(scene, today.night, tone = if (isNight) 0.5 else 0.8) }
    stage.veiled(light) {
        if (scene.kind == Kind.HOME) stage.paintHouse(200.0, 308.0, 118.0, isNight)
        if (scene.kind == Kind.GATE) stage.paintGate(InkTile.GATE.toDouble(), 362.0, 190.0, tone = 0.95)
    }
    canvas.paintMist(scene, land)
    val whole = canvas.image()
    stage.brush.recycle()
    return whole?.let { image -> Bitmap.createBitmap(image, 0, 0, EmakiCanvas.WIDTH, InkScrollScene.TALL).also { image.recycle() } }
}

/** Other mountains in every scene. On dark paper all that is within the moon stays as light as it is, so there they are low beneath it. */
private fun EmakiStage.paintRange(scene: InkScrollScene, snow: Double, isLow: Boolean) {
    val far = InkScrollScene.HORIZON
    val n = scene.kind.ordinal.toDouble()
    paintRidge(120 + n * 47, 330.0, 105 + n * 7, far + 8, seed = 8.7 + n * 3.1, tone = 0.34, sharp = 1.3, mist = 1.2, snow = snow)
    paintRidge(880 - n * 40, 360.0, if (isLow) 34.0 else 118 - n * 7, far + 10, seed = 2.1 + n * 2.3, tone = 0.38, sharp = 1.7, mist = 1.2, snow = snow)
    paintRidge(500 + n * 20, 300.0, 54.0, far + 12, seed = 5.4 + n, tone = 0.36, sharp = 1.3, mist = 1.2, snow = snow)
    paintRidge(40 + n * 50, 330.0, 78.0, far + 44, seed = 21.3 + n * 4, tone = 0.62, snow = snow * 0.6)
    paintRidge(960 - n * 45, 330.0, 70.0, far + 50, seed = 33.7 + n * 5, tone = 0.62, snow = snow * 0.6)
}

/** What stands behind the trail. */
private fun EmakiStage.paintThings(scene: InkScrollScene, land: EmakiPigment, light: EmakiPigment, isNight: Boolean) {
    fun mark(kind: InkTrace.Kind, x: Double, y: Double, height: Double, seed: Int) {
        val mark = InkPage.Mark(x = x, base = 0.0, height = height, trace = InkTrace(kind), dayOfYear = scene.dayOfYear, seed = seed)
        veiled(light) { paint(mark, y, land, isNight) }
    }
    fun tree(pigment: EmakiPigment, x: Double, height: Double, seed: Int) = veiled(light) { paintBlossom(x, 320.0, height, EmakiRandom(seed), pigment) }
    when (scene.kind) {
        Kind.HOME -> mark(InkTrace.Kind.PINES, 720.0, 306.0, 170.0, 12)
        Kind.WATER -> {
            veiled(light) { paintLake(InkSitting.still(), x = 640.0, y = 292.0, width = 470.0, tilt = 0.13, depth = 0.55, tone = if (isNight) 0.75 else 0.95) }
            tree(leaves(scene.dayOfYear), 232.0, 135.0, 31)
        }
        Kind.TREE -> tree(leaves(scene.dayOfYear), 330.0, 160.0, 7)
        Kind.PINES -> mark(InkTrace.Kind.PINES, 330.0, 312.0, 180.0, 41)
        Kind.LANTERN -> mark(InkTrace.Kind.LANTERN, 850.0, 334.0, 165.0, 5)
        Kind.GATE -> mark(InkTrace.Kind.PINES, 210.0, 312.0, 160.0, 41)
        Kind.CLEARING -> tree(EmakiPigment.ROSE, 730.0, 165.0, 31)
    }
}

/** Blossoms, summer green, autumn red, and in winter a camellia. */
private fun leaves(day: Double): EmakiPigment = when {
    day >= 60 && day < 130 -> EmakiPigment.BLOSSOM_PINK
    day >= 130 && day < 258 -> EmakiPigment(0.78, 0.36, 0.86)
    day >= 258 && day < 290 -> EmakiPigment(0.14, 0.44, 1.2)
    else -> EmakiPigment.LEAF_RED
}

private fun EmakiStage.paintTrail(scene: InkScrollScene, night: Double, tone: Double) {
    val before = ground
    val isHome = scene.kind == Kind.HOME
    ground = before.copy(water = EmakiPigment.OCHRE.blended(EmakiPigment.SLATE, mix(0.4, 0.7, night)), land = EmakiGround.on(300.0).land)
    paintFlow(
        generateSequence(if (isHome) 205.0 else -30.0) { it + 7 }.takeWhile { it <= 1030 }.map { x ->
            val wide = if (isHome) mix(3.0, 7.5, smoothstep(205.0, 420.0, x)) else 7.5
            EmakiRiverPoint(x, InkTile.trail(x, scene.kind), halfWidth = wide * (0.85 + 0.3 * EmakiNoise(x * 0.012, 4.0)))
        }.toList(),
        tone,
    )
    ground = before
}

/** Bands of mist divide the scenes, as in an old scroll, so that one can follow another without a seam. */
private fun EmakiCanvas.paintMist(scene: InkScrollScene, land: EmakiPigment) {
    val far = InkScrollScene.HORIZON
    val number = scene.kind.ordinal
    rows(0 until InkScrollScene.TALL) { row ->
        val y = row.toDouble()
        val below = smoothstep(far - 165, far - 85, y)
        for (column in 0 until EmakiCanvas.WIDTH) {
            val x = column.toDouble()
            val wave = (EmakiNoise.fractal(x * 0.004 + number, y * 0.02) - 0.5) * 150
            var amount = 0.97 * below * (1 - smoothstep(10.0, 105.0, min(x, EmakiCanvas.W - x) + min(0.0, wave)))
            if (scene.isMisty) {
                val reach = hypot((x - 730) / 380, (y - 255) / 150) + wave / 600
                amount = max(amount, 0.95 * (1 - smoothstep(0.72, 1.2, reach)))
            }
            if (amount > 0) lift(row * EmakiCanvas.WIDTH + column, amount, land)
        }
        // The sky ends on the right as it begins on the left.
        val start = row * EmakiCanvas.WIDTH
        fun mean(channel: Int) = (0 until 8).sumOf { pixels[(start + it) * 3 + channel] / 8.0 }
        val edge = EmakiPigment(mean(0), mean(1), mean(2))
        for (column in 900 until EmakiCanvas.WIDTH) lift(start + column, smoothstep(900.0, 996.0, column.toDouble()), edge)
    }
}
