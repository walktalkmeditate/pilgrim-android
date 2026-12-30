// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import org.walktalkmeditate.pilgrim.core.emaki.clamp
import org.walktalkmeditate.pilgrim.data.weather.WeatherCondition

/**
 * What the land sounds like, by where somebody is on it.
 *
 * Ported from `Pilgrim/Models/Ink/InkSounds.swift`.
 *
 * @property id of the soundscape the app has already.
 */
internal enum class InkSounds(val id: String) {
    STREAM("gentle-stream"), BIRDS("morning-birds"), CRICKETS("evening-crickets"), RAIN("rain-forest"), FOREST("deep-forest"), FIRE("crackling-fire");

    companion object {
        /** An eighth of what the walker has set for a soundscape. It should hardly be noticed. */
        const val LOUDNESS = 0.13f

        private val WET = setOf(WeatherCondition.LIGHT_RAIN, WeatherCondition.HEAVY_RAIN, WeatherCondition.THUNDERSTORM)

        /** The one that is nearest at [up]. Between places it is the forest. */
        fun at(up: Double, land: InkLand, zone: ZoneId = ZoneId.systemDefault()): InkSounds {
            val amounts = DoubleArray(entries.size)
            fun add(sound: InkSounds, amount: Double) {
                amounts[sound.ordinal] = max(amounts[sound.ordinal], amount)
            }
            add(FOREST, 0.12)
            val near = land.places.filter { abs(it.up - up) < 460 }
            for (place in near) {
                val far = abs(place.up - up)
                if (place.hasWater) add(STREAM, 1 - far / 270)
                if (place.trace?.kind == InkTrace.Kind.TEAHOUSE) add(FIRE, 1.3 - far / 320)
            }
            near.minByOrNull { abs(it.up - up) }?.takeIf { !it.walk.isReleased }?.let { place ->
                val close = 1.15 - abs(place.up - up) / 460
                val hour = place.walk.start.atZone(zone).hour
                val day = land.day(place.up) ?: 0.0
                if (place.walk.condition in WET) add(RAIN, close * 1.3)
                else if (hour in 4 until 10 && day >= 60 && day < 244) add(BIRDS, close)
                else if (hour >= 19 && day >= 121 && day < 274) add(CRICKETS, close)
            }
            for (moon in land.moons) if (moon.hasSky) add(FOREST, 0.95 - abs(moon.top - 330 - up) / 440)
            land.door?.let { add(FIRE, 1.3 - abs(it.up - up) / 380) }
            return entries.maxBy { amounts[it.ordinal] }
        }
    }
}

/** One sound at a time: it comes with the movement of the land and goes with it, and one is gone before the next begins. */
internal class InkMixer {
    var current: InkSounds? = null
        private set
    var gain = 0.0
        private set
    private var moving = 0.0
    private var waited = 0.0

    val loudness: Double get() = moving * gain

    /** Nothing can be heard any more, and nothing needs to go on. */
    val isOver: Boolean get() = current == null

    fun pass(seconds: Double, isMoving: Boolean, wanted: InkSounds) {
        moving += ((if (isMoving) 1.0 else 0.0) - moving) * min(1.0, seconds * (if (isMoving) 1.6 else 2.0))
        if (!isMoving && moving < 0.02) return reset(null)
        if (current == null) return reset(wanted)
        // Whoever goes by quickly does not hear every pond.
        waited = if (wanted == current) 0.0 else waited + seconds
        gain = clamp(gain + seconds / 0.8 * (if (waited > 0.6) -1 else 1))
        if (gain == 0.0 && waited > 0.6) {
            current = wanted
            waited = 0.0
        }
    }

    private fun reset(to: InkSounds?) {
        current = to
        gain = 0.0
        waited = 0.0
        if (to == null) moving = 0.0
    }
}

/** A drop that falls into water, each a little higher than the one before. */
internal object InkDrop {
    const val RATE = 22_050
    private val STEPS = listOf(0, 2, 4, 7, 9, 12, 14, 16, 19, 21)

    fun samples(number: Int): ShortArray {
        val pitch = 523 * 2.0.pow(STEPS[number % STEPS.size] / 12.0)
        var turn = 0.0
        return ShortArray((RATE * 0.9).toInt()) { index ->
            val time = index / RATE.toDouble()
            turn += 2 * PI * pitch * (0.92 + 0.08 * min(1.0, time / 0.05)) / RATE
            val loud = min(1.0, time / 0.01) * exp(-time * 6.6) * min(1.0, (0.9 - time) / 0.05)
            (sin(turn) * loud * 30_000).toInt().toShort()
        }
    }
}
