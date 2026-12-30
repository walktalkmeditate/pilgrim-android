// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.app.Application
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.core.emaki.EmakiBook
import org.walktalkmeditate.pilgrim.core.emaki.EmakiLedger
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalk
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalks
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWishes
import org.walktalkmeditate.pilgrim.core.ink.InkSounds.BIRDS
import org.walktalkmeditate.pilgrim.core.ink.InkSounds.CRICKETS
import org.walktalkmeditate.pilgrim.core.ink.InkSounds.FIRE
import org.walktalkmeditate.pilgrim.core.ink.InkSounds.FOREST
import org.walktalkmeditate.pilgrim.core.ink.InkSounds.RAIN
import org.walktalkmeditate.pilgrim.core.ink.InkSounds.STREAM
import org.walktalkmeditate.pilgrim.data.weather.WeatherCondition

/** `UnitTests/Ink/InkSoundsTests.swift` */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class InkSoundsTest {
    /** One walk in each of four moons of a year, with a good night of land between them. */
    private fun land(hour: Int, change: EmakiWalk.() -> EmakiWalk = { this }): InkLand {
        val walks = listOf("2026-01-15", "2026-04-15", "2026-07-15", "2026-10-15").map { day ->
            EmakiWalks.walk(Instant.parse(day + "T00:00:00Z").plusSeconds(hour * 3600L), change = change)
        }
        return InkLand.of(EmakiBook(walks, EmakiLedger(), EmakiWishes(), Instant.parse("2026-11-01T00:00:00Z")))
    }

    /** Without the first, which is close to the fire of the house. */
    private fun sounds(land: InkLand) = land.places.drop(1).map { InkSounds.at(it.up, land, ZoneOffset.UTC) }

    @Test
    fun `each place has the sound of its hour and season`() {
        assertEquals(listOf(BIRDS, BIRDS, FOREST), sounds(land(7)))
        assertEquals(listOf(FOREST, CRICKETS, FOREST), sounds(land(21)))
        assertEquals(listOf(STREAM, STREAM, STREAM), sounds(land(12) { copy(line = EmakiWalks.loop) }))
        assertEquals(listOf(RAIN, RAIN, RAIN), sounds(land(7) { copy(line = EmakiWalks.loop, condition = WeatherCondition.HEAVY_RAIN) }))
        assertEquals(listOf(FOREST, FOREST, FOREST), sounds(land(7) { copy(isReleased = true, condition = WeatherCondition.HEAVY_RAIN) }))
    }

    @Test
    fun `at the house there is a fire and over the mountains the forest`() {
        val land = land(12) { copy(line = EmakiWalks.loop) }
        assertEquals(FIRE, InkSounds.at(checkNotNull(land.door).up, land, ZoneOffset.UTC))
        assertEquals(FOREST, InkSounds.at(land.moons[0].top - 330, land, ZoneOffset.UTC))
    }

    @Test
    fun `a sound is gone before the next begins`() {
        val mixer = InkMixer()
        fun pass(seconds: Double, wanted: InkSounds, isMoving: Boolean = true) = repeat((seconds * 10).toInt()) {
            val before = mixer.current
            val loudness = mixer.loudness
            mixer.pass(0.1, isMoving, wanted)
            if (before != null && mixer.current != null && before != mixer.current) assertEquals(0.0, mixer.gain, 0.0)
            assertTrue("never at once", abs(mixer.loudness - loudness) < 0.21)
        }
        pass(4.0, STREAM)
        assertEquals(STREAM, mixer.current)
        assertTrue(mixer.loudness > 0.95)
        pass(0.4, FIRE)
        assertEquals("passed quickly it is not heard", 1.0, mixer.gain, 0.0)
        pass(3.0, FIRE)
        assertEquals(FIRE, mixer.current)
        assertEquals(1.0, mixer.gain, 0.001)
        pass(2.5, FIRE, isMoving = false)
        assertTrue("two seconds after the land has come to rest", mixer.isOver)
    }

    @Test
    fun `a drop is a short sound that does not click`() {
        for (number in listOf(0, 3, 12)) {
            val samples = InkDrop.samples(number)
            assertEquals(0.9, samples.size / InkDrop.RATE.toDouble(), 0.01)
            assertTrue(abs(samples.first().toInt()) < 50)
            assertTrue(abs(samples.last().toInt()) < 50)
            assertTrue(samples.max() > 15_000)
        }
    }
}
