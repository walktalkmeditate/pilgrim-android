// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.emaki.EmakiGround
import org.walktalkmeditate.pilgrim.core.emaki.EmakiInk
import org.walktalkmeditate.pilgrim.core.emaki.EmakiLight
import org.walktalkmeditate.pilgrim.core.emaki.EmakiNoise
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPigment
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRandom
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStage
import org.walktalkmeditate.pilgrim.core.emaki.mix
import org.walktalkmeditate.pilgrim.core.emaki.paintDot
import org.walktalkmeditate.pilgrim.core.emaki.smoothstep
import org.walktalkmeditate.pilgrim.core.emaki.span

// A moon's sky is a clearing on one side of the page. On the other the trail goes over the mountain.
// Ported from `Pilgrim/Models/Ink/InkSky.swift`.

private const val REACH = 520.0
private val COPPER = EmakiPigment(0.2, 0.92, 1.5)
internal const val MOON_RADIUS = 88.0

/** Where the moon hangs, and how far its clearing opens. */
internal class InkMoon(sky: InkPage.Sky, val start: Double) {
    private val isLeft = sky.isMoonLeft
    val x = if (isLeft) 178.0 else 822.0
    val y = start + 250
    private val pass = if (isLeft) 742.0 else 262.0

    fun distance(x: Double, y: Double) = sqrt((x - this.x) * (x - this.x) + (y - this.y) * (y - this.y))

    /** How far from the trail toward the moon. */
    fun beyondTrail(x: Double) = if (isLeft) pass - x else x - pass

    fun clearing(x: Double, below: Double, world: Double): Double {
        val edge = beyondTrail(x) + (EmakiNoise.fractal(x * 0.0045, world * 0.006) - 0.5) * 330 - 90 * cos(below / 95)
        val head = below - 30 + (EmakiNoise.fractal(x * 0.005 + 9, world * 0.004, 3) - 0.5) * 190
        return smoothstep(-20.0, 210.0, edge) * smoothstep(0.0, 170.0, head)
    }
}

internal fun EmakiCanvas.paintSky(sky: InkPage.Sky, page: InkPage) {
    val start = page.top - sky.top
    val range = span(start, start + REACH * 1.3, EmakiCanvas.HEIGHT)
    if (range.isEmpty()) return
    val light = EmakiLight.at(sky.sunElevation)
    val ground = EmakiGround.on(sky.dayOfYear)
    val day = smoothstep(-12.0, -2.0, sky.sunElevation)
    val high = light.high.blended(ground.high, 0.45 * day)
    val low = EmakiInk.clean(light.low.blended(ground.air, 0.5 * day + 0.1))
    val moon = InkMoon(sky, start)
    rows(range) { row ->
        val y = row.toDouble()
        val world = y + top
        val below = y - start
        for (column in 0 until EmakiCanvas.WIDTH) {
            val x = column.toDouble()
            val open = moon.clearing(x, below, world)
            if (open <= 0) continue
            val index = row * EmakiCanvas.WIDTH + column
            val at = below / REACH + (EmakiNoise.fractal(x * 0.0024, world * 0.0065) - 0.5) * 0.24
            val streak = 0.86 + 0.28 * EmakiNoise(x * 0.005, world * 0.045)
            var wash = light.density * smoothstep(0.0, 0.32, at) * (1 - smoothstep(0.25, 1.02, at)).pow(1.25) * streak * open
            val offGlow = (at - 0.8) / 0.17
            var glow = light.glow * 0.5 * exp(-offGlow * offGlow) * open
            val away = moon.distance(x, y)
            val halo = exp(-max(0.0, away - MOON_RADIUS) / (MOON_RADIUS * 1.1)) * 0.5
            val inside = 1 - smoothstep(MOON_RADIUS - 1.4, MOON_RADIUS + 1.4, away)
            wash *= 1 - halo
            glow *= 1 - halo * 0.4
            if (inside > 0) {
                val sea = smoothstep(0.46, 0.72, EmakiNoise.fractal(x * 0.02 + 3, world * 0.02 + 9)) * 0.085
                wash = mix(wash, 0.015 + sea, inside)
                glow *= 1 - inside
            }
            ink(index, wash, high)
            if (sky.isEclipsed && inside > 0) {
                // The shadow of the earth lies deeper on one side.
                val deep = smoothstep(-MOON_RADIUS, MOON_RADIUS, (x - moon.x) * 0.7 + (y - moon.y) * 0.7)
                ink(index, inside * (0.75 + 0.55 * deep), COPPER)
            }
            if (glow > 0.002) ink(index, glow, low)
        }
    }
    if (sky.sunElevation < -8) paintStars(sky, moon)
}

private fun EmakiCanvas.paintStars(sky: InkPage.Sky, moon: InkMoon) {
    val r = EmakiRandom(sky.moon + 5)
    repeat(170) {
        val x = r() * EmakiCanvas.W
        val y = moon.start + 90 + r().pow(1.3) * 370
        val radius = 0.5 + r() * r() * r() * 2.6
        val amount = 0.35 + r() * 0.6
        if (moon.distance(x, y) > MOON_RADIUS * 1.4 && moon.clearing(x, y - moon.start, y + top) > 0.8) {
            paintDot(x, y, radius, amount, EmakiStage.STARLIGHT)
        }
    }
}

internal fun shade(paper: InkPaper) = if (paper == InkPaper.CONSTELLATION) EmakiPigment(1.55, 1.5, 0.95) else EmakiPigment(1.12, 1.08, 1.04)

/** The same land by moonlight. Moons and their skies keep more of their light. */
internal fun EmakiCanvas.dim(page: InkPage) {
    val shade = shade(page.paper)
    val moons = page.skies.map { InkMoon(it, page.top - it.top) }
    rows(0 until EmakiCanvas.HEIGHT) { row ->
        val y = row.toDouble()
        for (column in 0 until EmakiCanvas.WIDTH) {
            val x = column.toDouble()
            val index = row * EmakiCanvas.WIDTH + column
            var glow = 0.0
            var sky = 0.0
            for (moon in moons) {
                val away = moon.distance(x, y)
                val below = y - moon.start
                glow = max(glow, if (away < MOON_RADIUS) 0.9 else if (away < 700) 0.4 * exp(-(away - MOON_RADIUS) / 150) else 0.0)
                val band = smoothstep(20.0, 240.0, below) * (1 - smoothstep(300.0, 700.0, below))
                sky = max(sky, band * smoothstep(120.0, 380.0, moon.beyondTrail(x)))
            }
            val cloud = 0.7 + 0.2 * EmakiNoise.fractal(x * 0.004, (y + top) * 0.012, 3)
            ink(index, cloud * (1 - glow) * (1 - 0.5 * sky), shade)
            ink(index, 0.62 * (1 - glow) * (1 - sky), EmakiPigment.INDIGO)
        }
    }
    if (page.paper != InkPaper.CONSTELLATION) return
    val r = EmakiRandom(page.number * 7 + 15)
    repeat(235) {
        val x = r() * EmakiCanvas.W
        // Whole stars only, because the next page has its own.
        val y = 4 + r() * (EmakiCanvas.H - 8)
        val radius = 0.5 + r() * r() * r() * 2.6
        paintDot(x, y, radius, amount = 0.2 + r() * 0.5, color = EmakiPigment(0.93, 0.9, 1.0))
    }
}

internal fun EmakiCanvas.fill(color: EmakiPigment) {
    for (index in 0 until EmakiCanvas.WIDTH * EmakiCanvas.HEIGHT) lift(index, 1.0, color)
}
