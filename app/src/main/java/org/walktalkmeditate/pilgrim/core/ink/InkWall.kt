// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable
import org.walktalkmeditate.pilgrim.core.emaki.EMAKI_WATER_SLANT
import org.walktalkmeditate.pilgrim.core.emaki.EmakiMonth
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPoint
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRoll
import org.walktalkmeditate.pilgrim.core.emaki.clamp
import org.walktalkmeditate.pilgrim.core.emaki.lakeOutline
import org.walktalkmeditate.pilgrim.core.emaki.mix
import org.walktalkmeditate.pilgrim.domain.WalkMode
import org.walktalkmeditate.pilgrim.ui.theme.seasonal.Hemisphere

// Path as the wallpaper, as plain values: what is painted, and where everything on it is at any moment. Nothing in here draws.
// Only Android has it. No iPhone app may set the wallpaper, and the widget is the iPhone's way.

/**
 * The page on a screen of [wide] by [high] pixels. It is 1000 wide and about
 * a quarter taller than the screen. The lock screen looks at its top, the
 * home screen at its foot.
 */
internal data class InkWallPage(val wide: Int, val high: Int) {
    /** Pixels for each of the page. A little of it lies beyond both edges, for the way along the valley. */
    val unit: Double = wide / (1000 - 2 * SIDE)

    /** How much of the height of the page is on the screen. */
    val seen: Double = high / unit

    /** The screen this page is composed for. Wider ones, unfolded or turned on their side, see a part of it. */
    private val screen = max(SHORTEST, ceil(seen / 10) * 10)
    private val rise = (screen * 0.026).roundToInt() * 10.0

    val room = InkToday.Room(stand = rise + (screen * STAND).roundToInt(), foot = rise + screen, clock = 0.0, moon = (screen * MOON).roundToInt().toDouble(), hasChoices = false)

    /** How tall the painting is. */
    val tall: Int = room.foot.toInt()

    /** The top of the screen on the page, [down] of the way from the sky at 0 to the land at 1. */
    fun top(down: Double): Double = mix(MOON * (screen - seen), room.stand - max(STAND * seen, WAY), down)

    /** How far to the side the ground at [y] is, on page [at] of the home screen, counted from 0 to 1. Mountains stand still, and what is near goes by. */
    fun shift(y: Double, at: Double, horizon: Double): Double = (0.5 - clamp(at)) * 2 * SIDE * clamp((y - horizon) / (room.foot - horizon))

    /** The place on the page under a finger. */
    fun at(x: Double, y: Double, top: Double, page: Double, horizon: Double): EmakiPoint {
        val down = y / unit + top
        return EmakiPoint(x / unit + SIDE - shift(down, page, horizon), down)
    }

    companion object {
        const val SIDE = 20.0
        private const val SHORTEST = 1500.0

        /** Of the screen: how far down the walker comes by evening, and the moon while the phone is locked, below its clock. */
        private const val STAND = 0.74
        private const val MOON = 0.4

        /** On a phone on its side the whole way of a day is still on the screen, from the morning's hat on. */
        private const val WAY = 345.0
    }
}

/**
 * Everything of the land that does not change with the hour. It is kept
 * beside the picture, so that a new process can go on with both.
 *
 * @property weather of the last walk, until [weatherUntil].
 * @property latitude rounded to a degree, as [longitude].
 * @property lanterns walks of other years by their day, as in [InkHomeNote].
 */
@Serializable
internal data class InkWallLand(
    val dayOfYear: Double,
    val water: EmakiMonth.Walk? = null,
    val marks: List<InkHomeScene.Land.Mark> = emptyList(),
    val landHeight: Double = 0.0,
    val passes: List<InkPage.Pass> = emptyList(),
    val weather: InkToday.Weather? = null,
    val weatherUntil: Long = 0,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val isSouthern: Boolean = false,
    val lanterns: Map<String, String> = emptyMap(),
) {
    /** What the painting shows of an hour. */
    @Serializable
    data class Hour(val light: InkHomeLight, val lit: Double, val isRightSide: Boolean, val weather: InkToday.Weather?)

    fun hour(now: Instant, zone: ZoneId = ZoneId.systemDefault()): Hour {
        val moon = InkToday.moon(now, isSouthern)
        val sun = InkToday.sun(now, latitude, longitude, zone)
        return Hour(checkNotNull(InkHomeLight.closest(sun)), moon.lit, moon.isRightSide, weather?.takeIf { now.toEpochMilli() < weatherUntil })
    }

    /** Path at that hour, on another page and without the choices. */
    fun today(room: InkToday.Room, paper: InkPaper, hour: Hour) = InkToday(
        paper = paper, mode = WalkMode.Wander, room = room, dayOfYear = dayOfYear, sunElevation = hour.light.sun, moon = InkToday.Moon(hour.lit, hour.isRightSide),
        water = water, marks = marks.map { InkToday.Mark(it.trace, it.seed) }, landHeight = landHeight, passes = passes, weather = hour.weather,
    )

    /** The walker, the lantern and the sun follow the same day as on the widget. */
    fun moment(now: Instant, walkingSince: Instant?, zone: ZoneId = ZoneId.systemDefault()): InkHomeMoment = InkHomeMoment.of(
        now, InkHomeNote(latitude = latitude, longitude = longitude, isSouthern = isSouthern, walkingSince = walkingSince?.toEpochMilli(), lanterns = lanterns), zone,
    )

    /** When something is different, and that is within the hour. */
    fun next(now: Instant, zone: ZoneId = ZoneId.systemDefault()): Instant {
        fun seen(at: Instant) = hour(at, zone) to (moment(at, null, zone).walker == InkHomeMoment.Walker.Sitting)
        val here = seen(now)
        val minute = now.truncatedTo(ChronoUnit.MINUTES)
        return (1L..60).map { minute.plus(it, ChronoUnit.MINUTES) }.first { it.atZone(zone).minute == 0 || seen(it) != here }
    }

    companion object {
        /** The same water and the same marks as on Path, and the still pond before a moon has any. Without [roll] it is bare land. */
        fun of(roll: EmakiRoll?, land: InkLand?, now: Instant, zone: ZoneId = ZoneId.systemDefault()): InkWallLand {
            val today = InkToday.of(roll, land?.takeIf { it.places.isNotEmpty() }, InkPaper.LIGHT, WalkMode.Wander, InkToday.Room(1000.0, 2174.0, 0.0), now, zone)
            val walks = roll?.book?.walks.orEmpty()
            val last = walks.lastOrNull { it.latitude != null }
            return InkWallLand(
                dayOfYear = today.dayOfYear, water = today.water ?: roll?.let { InkSitting.still() }, marks = today.marks.map { InkHomeScene.Land.Mark(it.trace, it.seed) }, landHeight = today.landHeight,
                passes = today.passes, weather = today.weather, weatherUntil = walks.lastOrNull()?.end?.plus(Duration.ofDays(1))?.toEpochMilli() ?: 0,
                latitude = last?.latitude?.roundToInt()?.toDouble(), longitude = last?.longitude?.roundToInt()?.toDouble(),
                isSouthern = last?.latitude?.let { it < 0 } ?: (roll?.book?.wishes?.hemisphere == Hemisphere.Southern), lanterns = InkHomeKeeper.lanterns(walks, now, zone),
            )
        }
    }
}

/** Where everybody is on this page. The ground they stand on is at the lower edge of what they are. */
internal class InkWallPlaces(private val today: InkToday) {
    private val stand = today.room.stand

    /** Everything grows out of one point far away, as on Path. */
    private fun height(y: Double) = 165 * (y - stand + FAR) / FAR

    fun at(y: Double) = InkHomeSize.Place(today.trail(y), y, height(y))

    /** How far down the trail the hour puts the walker. */
    fun feet(part: Double): Double = stand - DAY * (1 - (part - InkHomeMoment.FIRST) / (InkHomeMoment.LAST - InkHomeMoment.FIRST))

    /** A few steps, for somebody there. */
    fun steps(y: Double): Double = height(y) * 0.36

    /** They look where the trail goes. */
    fun isTurned(y: Double): Boolean = today.trail(y + 8) < today.trail(y - 8)

    /** Beside the water after dark, and the light that is lit there while the phone is plugged in. */
    val seat: InkHomeSize.Place = InkHomeSize.Place(560.0, stand - 150, 128.0)
    val light: InkHomeSize.Place = InkHomeSize.Place(seat.x + seat.height * 0.98, seat.y + 3, seat.height * 0.42)

    companion object {
        private const val FAR = 400.0

        /** From morning to evening. */
        private const val DAY = 270.0
    }
}

/** The water for whoever touches it. Null where there is none. */
internal class InkWallWater private constructor(val outline: List<EmakiPoint>, val halfWidth: Double?) {
    val middle = EmakiPoint((outline.minOf { it.x } + outline.maxOf { it.x }) / 2, (outline.minOf { it.y } + outline.maxOf { it.y }) / 2)

    fun holds(x: Double, y: Double): Boolean {
        val half = halfWidth ?: return InkSitting.holds(outline, x, y)
        return outline.zipWithNext().any { (a, b) ->
            val dx = b.x - a.x
            val dy = (b.y - a.y) * EMAKI_WATER_SLANT
            val px = x - a.x
            val py = (y - a.y) * EMAKI_WATER_SLANT
            val length = dx * dx + dy * dy
            val part = if (length == 0.0) 0.0 else clamp((px * dx + py * dy) / length)
            hypot(px - part * dx, py - part * dy) < half
        }
    }

    /** Where the ring begins for a finger at [x], [y]. Fingers are large and the water is far away, so close by is on it. */
    fun touched(x: Double, y: Double): EmakiPoint? {
        if (holds(x, y)) return EmakiPoint(x, y)
        val nearest = (0..20).asSequence().flatMap { row -> (0..40).asSequence().map { column -> inside(column / 40.0, row / 20.0) } }
            .filter { holds(it.x, it.y) }.minByOrNull { hypot(it.x - x, it.y - y) } ?: return null
        return nearest.takeIf { hypot(it.x - x, it.y - y) < FINGER }
    }

    private fun inside(across: Double, down: Double): EmakiPoint {
        val more = halfWidth ?: 0.0
        val left = outline.minOf { it.x } - more
        val top = outline.minOf { it.y } - more / EMAKI_WATER_SLANT
        return EmakiPoint(mix(left, outline.maxOf { it.x } + more, across), mix(top, outline.maxOf { it.y } + more / EMAKI_WATER_SLANT, down))
    }

    companion object {
        private const val FINGER = 60.0

        fun of(today: InkToday): InkWallWater? {
            val walk = today.water?.takeIf { it.route.isNotEmpty() } ?: return null
            val (outline, halfWidth) = lakeOutline(walk, InkToday.WATER_X, today.waterY, InkToday.WATER_WIDTH, today.waterTilt)
            return InkWallWater(outline, halfWidth)
        }
    }
}

/** From one value to another. Times are in seconds, by the clock that draws it. */
internal data class InkSpan(val from: Double, val to: Double, val began: Double = 0.0, val lasts: Double = 0.0) {
    val end: Double get() = began + lasts
    fun at(time: Double): Double = if (time >= end) to else mix(from, to, clamp((time - began) / lasts))
}

/**
 * All that ever moves on the wallpaper. Whoever draws asks [isMoving], and
 * once it says no there is nothing to draw until something happens.
 */
internal class InkWallMotion {
    /** Which screens this is behind. */
    enum class Behind { BOTH, HOME, LOCK }

    class Ring(val from: EmakiPoint, val began: Double)

    /** The phone saves its battery, or its animations are removed. Everything is at its end then. */
    var isStill = false
        set(value) {
            field = value
            // For good, or it would be there again all at once when the phone is plugged in.
            if (value) air = NOTHING
        }

    /** Whether anything has steps to take or water to float on. After dark and during a walk mostly nothing does. */
    var isLively = true

    /** Whether the painting that is shown has anything in its air. Between the seasons it is clear. */
    var hasAir = false

    /** The phone is locked, and nobody has come in yet. */
    var isWaiting = false
        private set
    private var behind = Behind.BOTH
    private var ride = InkSpan(1.0, 1.0)
    private var walk = InkSpan(1.0, 1.0)
    private var fade = InkSpan(1.0, 1.0)
    private var light = InkSpan(0.0, 0.0)
    private var air = NOTHING
    private var touched: Ring? = null

    /** When they stood still last. */
    private var rested = Double.NEGATIVE_INFINITY

    /**
     * The wallpaper can be seen from now on.
     *
     * @param hasSlept the screen was off since it was seen last.
     */
    fun show(time: Double, isLocked: Boolean, hasSlept: Boolean, behind: Behind, isPreview: Boolean = false) {
        this.behind = behind
        isWaiting = isLocked && !isPreview
        ride = when {
            behind == Behind.HOME -> LAND
            behind == Behind.LOCK || isWaiting -> SKY
            // Whoever is choosing it sees where the moon is, and then the way down.
            isPreview -> InkSpan(0.0, 1.0, time + PREVIEW, RIDE)
            hasSlept -> InkSpan(0.0, 1.0, time, RIDE)
            else -> LAND
        }
        // Coming back from an app every few seconds they are not on their way every time, and the air is not moved every time.
        val isFresh = hasSlept || isPreview || time - rested > PATIENCE
        if (isWaiting) walk = InkSpan(0.0, 0.0) else if (isFresh) step(if (isPreview) time + PREVIEW else time)
        if (isFresh) blow(time)
    }

    /** Somebody has come in. Heard of in several ways, and only the first counts. */
    fun unlock(time: Double) {
        if (!isWaiting) return
        isWaiting = false
        if (behind == Behind.BOTH) ride = InkSpan(0.0, 1.0, time, RIDE)
        step(time)
        if (!goes(air, time)) blow(time)
    }

    fun lock() {
        if (isWaiting) return
        isWaiting = true
        if (behind == Behind.BOTH) ride = SKY
        walk = InkSpan(0.0, 0.0)
        touched = null
    }

    /** Where it is behind may change while it is shown. */
    fun move(behind: Behind) {
        if (behind == this.behind) return
        this.behind = behind
        ride = if (behind == Behind.LOCK || behind == Behind.BOTH && isWaiting) SKY else LAND
    }

    /** They take their steps. */
    fun step(time: Double) {
        walk = InkSpan(0.0, 1.0, time, WALK)
        rested = walk.end
    }

    private fun blow(time: Double) {
        if (!isStill) air = InkSpan(0.0, AIR, time, AIR)
    }

    fun touch(at: EmakiPoint, time: Double) {
        if (!isStill && !isWaiting) touched = Ring(at, time)
    }

    /** Another painting comes up through the one before, or out of the paper. */
    fun come(time: Double, isFirst: Boolean) {
        fade = InkSpan(0.0, 1.0, time, if (isFirst) FIRST else FADE)
        // Until now there was nothing for it to move over.
        if (isFirst && goes(air, time)) blow(time)
    }

    fun light(isLit: Boolean, time: Double) {
        val to = if (isLit) 1.0 else 0.0
        if (light.to != to) light = InkSpan(light.at(time), to, time, LIGHT)
    }

    /** Nobody sees it any more. */
    fun hide() {
        ride = if (behind == Behind.LOCK) SKY else LAND
        walk = InkSpan(1.0, 1.0)
        fade = LAND
        light = InkSpan(light.to, light.to)
        air = NOTHING
        touched = null
    }

    /** From the sky at 0 down to the land at 1. */
    fun down(time: Double): Double = if (isStill) ride.to else InkWay.eased(ride.at(time))

    /** How much of their few steps is behind them. */
    fun steps(time: Double): Double = if (isStill) 1.0 else walk.at(time)

    /** 0 while they stand, and then the pictures of walking. */
    fun picture(time: Double): Int = if (isStill || time < walk.began || time >= walk.end) 0 else 1 + (walk.at(time) * PICTURES).toInt() % InkWalker.STEPS

    fun shown(time: Double): Double = if (isStill) 1.0 else fade.at(time)
    fun lit(time: Double): Double = if (isStill) light.to else light.at(time)
    fun ring(time: Double): Pair<EmakiPoint, InkBreath.Ring>? = touched?.takeUnless { isStill }?.let { ring -> InkBreath.Ring.at((time - ring.began) / RING)?.let { ring.from to it } }

    /** How much whatever floats goes up and down. It comes to rest with everything else. */
    fun unrest(time: Double): Double = if (isStill) 0.0 else max(0.0, min(1.0, min(time - walk.began, walk.end - time) * 2))

    /** How much of the air of the season is to be seen, from nothing at 0 to all of it at 1. */
    fun air(time: Double): Double = if (goes(air, time)) clamp(min(air.at(time), (air.end - time) / 2)) else 0.0

    fun isRiding(time: Double): Boolean = !isStill && goes(ride, time)

    fun isMoving(time: Double): Boolean = isBusy(time) || hasAir && goes(air, time)

    /** Something other than the air is on its way. */
    fun isBusy(time: Double): Boolean =
        !isStill && (goes(ride, time) || isLively && goes(walk, time) || goes(fade, time) || goes(light, time) || touched?.let { time < it.began + RING } == true)

    private fun goes(span: InkSpan, time: Double) = span.lasts > 0 && time < span.end

    companion object {
        /** A little longer than the way between Path and the Journal, because it begins before anybody looks. */
        const val RIDE = 1.1
        const val WALK = 1.9
        const val RING = 3.0
        const val PREVIEW = 1.0
        const val FADE = 1.5
        const val FIRST = 0.4
        const val LIGHT = 0.8

        /** A second to come in, and two to go. */
        const val AIR = 8.0

        /** Four steps. */
        private const val PICTURES = 16
        private const val PATIENCE = 60.0
        private val SKY = InkSpan(0.0, 0.0)
        private val LAND = InkSpan(1.0, 1.0)
        private val NOTHING = InkSpan(0.0, 0.0)
    }
}
