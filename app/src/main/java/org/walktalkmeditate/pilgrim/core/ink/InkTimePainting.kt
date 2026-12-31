// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import org.walktalkmeditate.pilgrim.core.emaki.EmakiAlmanac
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.emaki.EmakiGround
import org.walktalkmeditate.pilgrim.core.emaki.EmakiNoise
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPigment
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPoint
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRidge
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRiverPoint
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRule
import org.walktalkmeditate.pilgrim.core.emaki.EmakiShape
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStage
import org.walktalkmeditate.pilgrim.core.emaki.clamp
import org.walktalkmeditate.pilgrim.core.emaki.curve
import org.walktalkmeditate.pilgrim.core.emaki.mix
import org.walktalkmeditate.pilgrim.core.emaki.paintRidge
import org.walktalkmeditate.pilgrim.core.emaki.paintVeil
import org.walktalkmeditate.pilgrim.core.emaki.smoothstep
import org.walktalkmeditate.pilgrim.core.emaki.span
import org.walktalkmeditate.pilgrim.core.emaki.taper
import org.walktalkmeditate.pilgrim.core.emaki.veiled

// Where the land begins, and what time and rare moons do to it.
// Ported from `Pilgrim/Models/Ink/InkPainter+Time.swift`.

/** The last of the trail, from beside the house around to its door. */
internal fun bend(door: InkPage.Door?, page: InkPage): List<EmakiRiverPoint> {
    if (door == null || page.trailFrom > door.bend) return emptyList()
    val x = page.trail(door.bend)
    val slope = page.trail(door.bend + 9) - x
    val from = EmakiPoint(x, page.top - door.bend)
    val to = EmakiPoint(door.x + 4, page.top - door.up + 9)
    val first = EmakiPoint(x - slope * 7, from.y + 78)
    val second = EmakiPoint(mix(x, door.x, 0.72), to.y + 62)
    return (1..30).map { step ->
        val t = step / 30.0
        val u = 1 - t
        val a = u * u * u
        val b = 3 * u * u * t
        val c = 3 * u * t * t
        val d = t * t * t
        EmakiRiverPoint(
            from.x * a + first.x * b + second.x * c + to.x * d, from.y * a + first.y * b + second.y * c + to.y * d,
            halfWidth = 8.5 * (0.7 + 0.7 * EmakiNoise(step * 0.08, 4.0)),
        )
    }
}

internal fun EmakiStage.paintDoorstep(door: InkPage.Door, page: InkPage) {
    val isNight = page.paper != InkPaper.LIGHT
    val y = page.top - door.up
    if (y <= -80 || y - 260 >= EmakiCanvas.H) return
    ground = EmakiGround.on(door.dayOfYear)
    veiled(if (isNight) InkPainter.NIGHT_WATER else InkPainter.PAPER) {
        veiled(InkPainter.land(page.paper)) {
            canvas.paintRidge(
                EmakiRidge(
                    x = door.x, width = 210.0, height = 40.0, base = y + 10, seed = 4.7, tone = 0.55, pigment = ground.land, foot = ground.foot,
                    rough = 1.4, sharp = 0.1, mist = 0.7,
                ),
            )
        }
        paintHouse(door.x, y, 168.0, isNight)
    }
}

/** A small house under a deep roof, with the door open and light in it. */
internal fun EmakiStage.paintHouse(x: Double, y: Double, h: Double, isNight: Boolean) {
    val box = EmakiCanvas.Box(x - h * 1.3, y - h * 1.6, x + h * 1.3, y + h * 0.4)
    fun at(u: Double, v: Double) = EmakiPoint(x + u * h, y - v * h)
    if (isNight) paintVeil(x, y - h * 0.5, radiusX = h * 0.9, radiusY = h * 0.6, amount = 0.4)
    val walls = EmakiShape().apply { rect(x - 0.44 * h, y - 0.46 * h, 0.88 * h, 0.46 * h) }
    paintSolid(walls, EmakiPigment.RUST.blended(EmakiPigment.SUMI, 0.35), 0.4, edge = h * 0.014, box)
    // Light in the door and in the window, and a little of it on the ground.
    brush.alpha = 1.0
    brush.fillRect(x - 0.1 * h, y - 0.36 * h, 0.21 * h, 0.36 * h)
    brush.fillRect(x + 0.2 * h, y - 0.31 * h, 0.16 * h, 0.15 * h)
    canvas.wipe(EmakiPigment(1.0, 0.84, 0.52), 1.0, box)
    brush.alpha = 0.5
    brush.ellipse(x, y + h * 0.05, h * 0.2, h * 0.055)
    canvas.wipe(EmakiPigment(1.0, 0.87, 0.6), 0.8, box)
    for (u in listOf(-0.44, -0.1, 0.11, 0.44)) taper(listOf(at(u, 0.0), at(u, 0.46)), from = h * 0.024, to = h * 0.024)
    taper(listOf(at(0.28, 0.16), at(0.28, 0.31)), from = h * 0.014, to = h * 0.014)
    taper(listOf(at(0.2, 0.235), at(0.36, 0.235)), from = h * 0.014, to = h * 0.014)
    taper(listOf(at(-0.1, 0.36), at(0.11, 0.36)), from = h * 0.018, to = h * 0.018)
    taper(listOf(at(-0.5, 0.005), at(-0.1, 0.005)), from = h * 0.04, to = h * 0.04)
    taper(listOf(at(0.11, 0.005), at(0.5, 0.005)), from = h * 0.04, to = h * 0.04)
    canvas.press(EmakiPigment.SUMI.blended(EmakiPigment.RUST, 0.35), 1.2, box, grain = 0.2)
    val roof = EmakiShape().move(at(-0.7, 0.38)).curve(at(-0.12, 1.0), control = at(-0.34, 0.62)).curve(at(0.12, 1.0), control = at(0.0, 1.03))
        .curve(at(0.7, 0.38), control = at(0.34, 0.62)).curve(at(-0.7, 0.38), control = at(0.0, 0.5)).close()
    paintSolid(roof, EmakiPigment.RUST.blended(EmakiPigment.SUMI, 0.6), 0.95, edge = h * 0.018, box)
    // Straw, laid from the ridge down.
    brush.alpha = 0.4
    for (step in -6..6) {
        if (step == 0) continue
        val u = step / 6.0
        taper(curve(at(u * 0.1, 0.96), at(u * 0.3, 0.66), at(u * 0.6, 0.44 + 0.03 * (1 - abs(u)))), from = h * 0.006, to = h * 0.014)
    }
    canvas.press(EmakiPigment.SUMI, 0.7, box, grain = 0.3)
}

/** The whole land of a moon in other inks. It stays as light or dark as it was, or the words on it could not be read. */
internal fun EmakiCanvas.retint(rare: InkPage.Rare, page: InkPage) {
    val isLight = page.paper == InkPaper.LIGHT
    val isBlue = rare.rule == EmakiRule.BLUE_MOON
    val moons = page.skies.filter { it.isEclipsed }.map { InkMoon(it, page.top - it.top) }
    val thin = if (isBlue) EmakiPigment(1.75, 1.02, 0.42) else EmakiPigment(0.62, 0.95, 1.9)
    val glow = if (isBlue) EmakiPigment(0.62, 0.98, 1.6) else EmakiPigment(1.28, 1.0, 0.56)
    val paper = InkPainter.PAPER
    rows(span(page.top - rare.top - RARE_EDGE * 2, page.top - rare.foot + RARE_EDGE * 2, EmakiCanvas.HEIGHT)) { row ->
        val y = row.toDouble()
        for (column in 0 until EmakiCanvas.WIDTH) {
            val x = column.toDouble()
            val index = row * EmakiCanvas.WIDTH + column
            val up = page.top - y + (EmakiNoise.fractal(x * 0.004, (y + top) * 0.006) - 0.5) * 320
            var amount = smoothstep(rare.foot - RARE_EDGE, rare.foot + RARE_EDGE, up) * (1 - smoothstep(rare.top - RARE_EDGE, rare.top + RARE_EDGE, up))
            if (amount <= 0.003) continue
            val red = pixels[index * 3].toDouble()
            val green = pixels[index * 3 + 1].toDouble()
            val blue = pixels[index * 3 + 2].toDouble()
            // The copper of the moon stays, and so does the light in a window.
            for (moon in moons) if (moon.distance(x, y) < MOON_RADIUS + 2) amount *= 1 - smoothstep(0.08, 0.2, red - green)
            amount *= 1 - smoothstep(0.26, 0.4, red - blue) * smoothstep(0.84, 0.94, red)
            if (isLight) {
                val light = red / paper.x * 0.36 + green / paper.y * 0.44 + blue / paper.z * 0.2
                var density = -ln(clamp(light, 0.03, 1.0))
                // Black behind the copper moon, and no brown.
                if (!isBlue) density += max(0.0, density - 0.75) * 1.8
                lift(index, amount, EmakiPigment(paper.x * exp(-density * thin.x), paper.y * exp(-density * thin.y), paper.z * exp(-density * thin.z)))
            } else {
                val light = red * 0.3 + green * 0.59 + blue * 0.11
                lift(index, amount * 0.6, EmakiPigment(glow.x * light, glow.y * light, glow.z * light))
            }
        }
    }
}

private const val RARE_EDGE = 150.0

/** Half a disc at the edge, and light that widens on its way across the trail. */
internal fun EmakiCanvas.paintSun(sun: InkPage.Sun, page: InkPage) {
    val color = EmakiAlmanac.turningColor(sun.turning) ?: return
    val y0 = page.top - sun.up
    val isLight = page.paper == InkPaper.LIGHT
    // Exactly the app's color on white paper. A cleaner pigment would be too loud here.
    val pigment = color.map { -ln(it / 255) }.let { (red, green, blue) -> EmakiPigment(red, green, blue) }
    val glow = EmakiPigment(color[0], color[1], color[2]) * (0.72 / 255) + EmakiPigment(0.28, 0.28, 0.25)
    val inward = if (sun.x > 500) -1.0 else 1.0
    val fall = (sun.up - sun.reach) / 750
    rows(span(y0 - InkPage.Sun.LIGHT, y0 + InkPage.Sun.LIGHT, EmakiCanvas.HEIGHT)) { row ->
        val y = row.toDouble()
        val down = y - y0
        for (column in 0 until EmakiCanvas.WIDTH) {
            val x = column.toDouble()
            val index = row * EmakiCanvas.WIDTH + column
            val away = (x - sun.x) * inward
            val distance = sqrt(away * away + down * down)
            val disc = 1 - smoothstep(SUN - 1.6, SUN + 1.6, distance)
            val halo = exp(-max(0.0, distance - SUN) / 46) * 0.5
            // One broad light, broken into rays by the mist.
            val across = (down - away * fall) / (44 + away * 0.17)
            val rays = 0.25 + 1.5 * smoothstep(0.3, 0.72, EmakiNoise.fractal(across * 1.9 + 7, away * 0.0011, 3))
            val beam = exp(-across * across * 0.9) * rays * (1 - smoothstep(380.0, 980.0, away)) * 0.4
            val light = min(1.0, max(halo, beam) * (1 - disc))
            if (isLight) ink(index, light * 0.7 + disc, pigment) else lift(index, light * 0.55 + disc * 0.88, glow)
        }
    }
}

private const val SUN = 56.0

/** Paper grows warmer and paler with the years. */
internal fun EmakiCanvas.grow(page: InkPage) {
    if (page.years == 0 && page.turns.isEmpty()) return
    val isLight = page.paper == InkPaper.LIGHT
    val pale = if (isLight) EmakiPigment(0.965, 0.915, 0.8) else EmakiPigment(0.42, 0.37, 0.33)
    rows(0 until EmakiCanvas.HEIGHT) { row ->
        val y = row.toDouble()
        for (column in 0 until EmakiCanvas.WIDTH) {
            val x = column.toDouble()
            val age = page.age(page.top - y + (EmakiNoise.fractal(x * 0.003, (y + top) * 0.003) - 0.5) * 300)
            if (age <= 0) continue
            val index = row * EmakiCanvas.WIDTH + column
            // Never evenly, as paper does not.
            val spots = 0.8 + 0.4 * EmakiNoise.fractal(x * 0.006 + 40, (y + top) * 0.006, 3)
            lift(index, age * 0.03 * spots, pale)
            if (isLight) ink(index, age * 0.024 * spots, YELLOWED)
        }
    }
}

private val YELLOWED = EmakiPigment(0.05, 0.35, 1.1)
