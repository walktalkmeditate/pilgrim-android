// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.app.Application
import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.data.weather.WeatherCondition

/**
 * 200 small walkers, made on both systems from the same seeds, whose moons iOS
 * decided at 6b112a5. `choices.txt` was written by `MakeChoices.swift` beside
 * it: scene, visitor and left-out accents of each moon, one walker a line.
 * Where [EmakiYearsTest] compares everything about a few hundred walks, this
 * finds the close calls between two scenes or two animals.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class EmakiManyWalkersTest {
    private fun walks(seed: Int): List<EmakiWalk> {
        val random = EmakiRandom(seed)
        val walks = mutableListOf<EmakiWalk>()
        for (moon in 320 until 334) repeat((1 + random() * 7).toInt()) {
            val hour = random() * 24
            val day = (random() * 29).toInt()
            val start = Instant.ofEpochSecond(EmakiWalks.hour(hour, day, moon).epochSecond)
            // The arguments draw from one stream of chance, so their order is part of the file.
            walks += EmakiWalk(
                id = "%03d".format(walks.size),
                start = start,
                end = start.plusSeconds(3600),
                km = 1 + random() * 9,
                climb = random() * 120,
                sitMinutes = if (random() < 0.3) random() * 45 else 0.0,
                talkMinutes = if (random() < 0.3) random() * 45 else 0.0,
                condition = WeatherCondition.entries[(random() * 10).toInt()],
                windSpeed = random() * 14,
                temperature = -8 + random() * 44,
                isHonor = random() < 0.1,
                photos = List(if (random() < 0.3) (1 + random() * 4).toInt() else 0) { "photo" },
                line = random().let { if (it < 0.4) EmakiWalks.loop else if (it < 0.8) EmakiWalks.line else null },
                latitude = if (random() < 0.1) 48.0 else 40.0,
                longitude = 0.0,
                mark = if (random() < 0.2) EmakiMark.EXTRAORDINARY else null,
                seekArrivals = if (random() < 0.1) 1 else 0,
            )
        }
        return walks
    }

    private inline fun <reified T> name(value: T) = Json.encodeToJsonElement(value).jsonPrimitive.content

    @Test
    fun `close calls go the same way as on ios`() {
        val file = checkNotNull(javaClass.classLoader?.getResourceAsStream("emaki/choices.txt")) { "no emaki/choices.txt" }
        val decided = file.bufferedReader().use { it.readLines() }
        assertEquals(200, decided.size)
        for ((seed, expected) in decided.withIndex()) {
            val book = EmakiBook(walks(seed), EmakiLedger(), EmakiWishes(), now = EmakiWalks.day(28.0, moon = 334))
            val actual = book.leaves.joinToString(" ") { leaf ->
                val leftOut = leaf.decided.leftOut.map { name(it) }.sorted().joinToString("+")
                listOf(name(leaf.scene), leaf.visitor?.let { name(it) }.orEmpty(), leftOut).joinToString("/")
            }
            assertEquals("walker $seed", expected, actual)
        }
    }
}
