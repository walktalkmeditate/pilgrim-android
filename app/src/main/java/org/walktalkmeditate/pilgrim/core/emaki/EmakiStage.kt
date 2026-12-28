// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * How a scene wants its page prepared, in fractions of the page.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiStage.swift:4-15@6b112a5`.
 *
 * @property land replaces the season's own where a scene has its own; so do [foot] and [water].
 * @property isBare paper only. Where a sheet is part of a longer painting its sky is painted by whoever knows the whole.
 */
internal data class EmakiSetting(
    val horizon: Double,
    val isLeft: Boolean? = null,
    val skyDensity: Double = 1.0,
    val glow: Double = 1.0,
    val stars: Double = 1.0,
    val gray: Double = 0.0,
    val skyReach: Double? = null,
    val glowHeight: Double? = null,
    val moonX: Double? = null,
    val moonY: Double = 0.15,
    val moonRadius: Double = 0.085,
    val paleMoon: Boolean = false,
    val isBare: Boolean = false,
    val land: EmakiPigment? = null,
    val foot: EmakiPigment? = null,
    val water: EmakiPigment? = null,
)

/** Where the pilgrim's hat is, for finishes that keep it red. */
internal data class EmakiHat(val x: Double, val y: Double, val reach: Double)

/**
 * One painting under way: the sheet, its pigments, its stream of chance and
 * where the walker stands. Scenes paint onto it from back to front.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiStage.swift:19-142@6b112a5`.
 */
internal class EmakiStage(val month: EmakiMonth, original: EmakiSetting, isWanted: () -> Boolean) {
    val canvas: EmakiCanvas
    var ground: EmakiGround
    val marks = EmakiMarks(month.walks)
    val moon: EmakiMoonDisc
    val horizon: Double
    val isLeft: Boolean

    /** Trees lean this much when any walk of the month was windy. */
    val lean: Double

    /** The stream of chance that everything painted now draws from. */
    var r = EmakiRandom(month.id * 7919)
        private set

    /** Set by whoever paints the pilgrim. */
    var pilgrim: EmakiHat? = null

    /** Where still water shows the moon again. */
    var reflectionY: Double? = null

    val brush: EmakiBrush get() = canvas.brush

    init {
        val setting = if (month.rule == EmakiRule.ECLIPSE) original.copy(skyDensity = 0.1, glow = 0.1, stars = 0.0) else original
        val light = EmakiLight.at(month.sunElevation)
        val season = EmakiGround.on(month.dayOfYear)
        val day = smoothstep(-12.0, -2.0, month.sunElevation)
        isLeft = setting.isLeft ?: (r() < 0.5)
        var low = light.low.blended(season.air, 0.5 * day + 0.1)
        month.turningPigment?.let { (x, y, z) -> low = low.blended(EmakiPigment(x, y, z), 0.65) }
        low = EmakiInk.clean(low)
        val high = light.high.blended(season.high, 0.45 * day).blended(EmakiPigment.SLATE, setting.gray)
        val warmth = clamp((month.temperature - 5) / 25)
        val paper = EmakiPigment(0.945, 0.942, 0.92).blended(EmakiPigment(0.965, 0.936, 0.882), warmth)
        val sky = EmakiSky(
            high = high, low = low, density = light.density * setting.skyDensity * (if (month.winterSolstice) 1.18 else 1.0),
            reach = setting.skyReach ?: (light.reach * setting.horizon / 0.475),
            glow = light.glow * setting.glow, glowHeight = setting.glowHeight ?: (setting.horizon * 0.5),
        )
        val moonX = setting.moonX ?: if (isLeft) mix(0.22, 0.34, r()) else mix(0.66, 0.78, r())
        val isTinted = month.sunElevation > -8 && !setting.paleMoon
        moon = EmakiMoonDisc(
            x = moonX, y = setting.moonY, radius = setting.moonRadius * (if (month.supermoon) 1.2 else 1.0),
            tint = if (isTinted) low.blended(EmakiPigment.OCHRE, 0.35) else null,
        )
        val element = when (month.element) {
            EmakiElement.FIRE -> EmakiPigment.RUST
            EmakiElement.EARTH -> EmakiPigment.OCHRE
            EmakiElement.AIR -> EmakiPigment.MIZU
            EmakiElement.WATER -> EmakiPigment.INDIGO
            null -> null
        }
        fun tinted(pigment: EmakiPigment) = if (element == null) pigment else pigment.blended(element, 0.16)
        ground = season.copy(
            land = tinted(setting.land ?: season.land), foot = tinted(setting.foot ?: season.foot),
            water = setting.water ?: season.water, leaf = tinted(season.leaf),
        )
        canvas = EmakiCanvas(paper, isWanted)
        canvas.damp = mix(0.92, 1.12, clamp((month.humidity - 40) / 50))
        horizon = setting.horizon
        val isWindy = month.walks.any { it.condition == EmakiWeather.WIND }
        lean = if (!isWindy) 0.0 else if (isLeft) 0.35 else -0.35
        if (!setting.isBare) {
            canvas.paintSky(sky, moon)
            if (light.stars > 0) paintStars(light.stars * setting.stars)
            paintSign()
        }
    }

    /** A place across the page, mirrored when the moon hangs on the right. */
    fun across(distance: Double): Double = if (isLeft) 0.5 + distance else 0.5 - distance

    /** A stream of chance of its own, so a mark can come or go without moving anything else. */
    fun chance(stream: Int) = EmakiRandom(month.id * 31 + stream)

    /** Everything in here draws from a stream of its own, so what comes after stays where it is when this changes. */
    fun <T> apart(stream: Int, paint: () -> T): T {
        val before = r
        r = chance(stream)
        return try {
            paint()
        } finally {
            r = before
        }
    }

    private fun isNearMoon(x: Double, y: Double, radii: Double): Boolean {
        val dx = x - moon.x * EmakiCanvas.W
        val dy = y - moon.y * EmakiCanvas.H
        return sqrt(dx * dx + dy * dy) < moon.radius * EmakiCanvas.W * radii
    }

    private fun paintStars(amount: Double) {
        var count = 0
        while (count < 230 * amount) {
            count += 1
            val x = r() * EmakiCanvas.W
            val y = r().pow(1.5) * EmakiCanvas.H * 0.36
            val radius = 0.5 + r() * r() * r() * 2.6
            if (isNearMoon(x, y, 1.5)) continue
            canvas.paintDot(x, y, radius, amount = 0.35 + r() * 0.6, color = STARLIGHT)
        }
        if (month.meteors) paintMeteors()
    }

    private fun paintMeteors() {
        repeat(5) {
            val x = r() * EmakiCanvas.W
            val y = r() * EmakiCanvas.H * 0.22
            val length = 60 + r() * 130
            if (isNearMoon(x, y, 2.0)) return@repeat
            var k = 0.0
            while (k < length) {
                val left = 1 - k / length
                canvas.paintDot(
                    x - k * 0.86, y + k * 0.5, radius = 0.3 + 1.1 * left * 0.8, amount = 0.55 * left.pow(1.5), color = STARLIGHT,
                )
                k += 0.5
            }
        }
    }

    /** The full moon's zodiac sign, as unlabeled stars in a night sky. */
    private fun paintSign() {
        val sign = month.sign ?: return
        if (month.sunElevation > -6) return
        val x0 = 0.5 + (if (isLeft) 1 else -1) * 0.19
        val y0 = min(0.09, horizon * 0.2)
        val size = 0.22
        sign.stars.forEachIndexed { index, star ->
            val x = (x0 + (star.x - 0.5) * size * 1.5) * EmakiCanvas.W
            val y = (y0 + star.y * size * 0.62) * EmakiCanvas.H
            canvas.paintDot(x, y, radius = 6.0, amount = 0.16, color = EmakiPigment(0.8, 0.88, 0.99))
            canvas.paintDot(x, y, radius = 2.1 + index % 3 * 0.5, amount = 0.95, color = EmakiPigment(0.99, 0.98, 0.93))
        }
    }

    /** Whatever is painted here is this walk's (`EmakiOwnerMap.swift:88-111@6b112a5`). */
    fun <T> owned(walk: EmakiMonth.Walk?, paint: () -> T): T =
        claimed(walk?.let { listOf(EmakiOwner.Walk(it.index)) }.orEmpty(), paint)

    /** Whatever is painted here belongs to these walks together, each to a stretch of it. */
    fun <T> shared(walks: List<EmakiMonth.Walk>, paint: () -> T): T = claimed(walks.map { EmakiOwner.Walk(it.index) }, paint)

    /** Whose turn it is for one mark of several: every walk gets a mark, or shares one when there are not enough. */
    fun walksAt(mark: Int, marks: Int): List<EmakiMonth.Walk> = turn(mark, marks, month.walks)

    fun <T> claimed(claimants: List<EmakiOwner>, paint: () -> T): T {
        val before = canvas.claimants
        canvas.claimants = claimants
        return try {
            paint()
        } finally {
            canvas.claimants = before
        }
    }

    companion object {
        val STARLIGHT = EmakiPigment(0.99, 0.97, 0.9)

        fun turn(mark: Int, marks: Int, walks: List<EmakiMonth.Walk>): List<EmakiMonth.Walk> = when {
            walks.isEmpty() -> emptyList()
            walks.size <= marks -> listOf(walks[mark % walks.size])
            else -> (mark until walks.size step max(1, marks)).map { walks[it] }
        }
    }
}
