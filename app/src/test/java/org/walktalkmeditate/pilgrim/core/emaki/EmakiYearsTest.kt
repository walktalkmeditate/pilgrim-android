// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.app.Application
import java.time.Instant
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.data.practice.ZodiacSystem
import org.walktalkmeditate.pilgrim.data.weather.WeatherCondition
import org.walktalkmeditate.pilgrim.ui.theme.seasonal.Hemisphere

/**
 * Three made-up walkers over two years, decided by iOS at 6b112a5 and written
 * to `years.json` by `MakeYears.swift` beside it: every moon, once when it
 * ended and once after a third of the walks were archived. Android must
 * decide each one the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class EmakiYearsTest {
    @Serializable
    private data class Shape(
        val isCircle: Boolean,
        val size: Double,
        val east: Double,
        val turn: Double,
        val isThereAndBack: Boolean,
        val hill: Double,
        val pauseAt: Int? = null,
    ) {
        fun line(latitude: Double, longitude: Double): EmakiLine? {
            val steps = if (isCircle) {
                EmakiWalks.circle(radius = size, east = east, from = turn)
            } else {
                EmakiWalks.straight(size, heading = turn * 360, back = isThereAndBack)
            }
            val fixes = EmakiWalks.fixes(steps, latitude, longitude)
            return EmakiLine.of(
                fixes.mapIndexed { index, fix ->
                    val isAfterThePause = pauseAt != null && index > pauseAt
                    fix.copy(
                        altitude = hill * sin(index.toDouble() / fixes.lastIndex * PI),
                        time = if (isAfterThePause) fix.time.plusSeconds(600) else fix.time,
                    )
                },
            )
        }
    }

    @Serializable
    private data class Recipe(
        val id: String,
        val start: Long,
        val minutes: Long,
        val km: Double,
        val climb: Double,
        val sit: Double,
        val talk: Double,
        val isReleased: Boolean,
        val latitude: Double? = null,
        val longitude: Double? = null,
        val condition: String? = null,
        val temperature: Double? = null,
        val humidity: Double? = null,
        val wind: Double? = null,
        val mark: EmakiMark? = null,
        val seekArrivals: Int,
        val waypoints: Int,
        val isHonor: Boolean,
        val honorArrival: Boolean,
        val photos: List<String>,
        val shape: Shape? = null,
    ) {
        val walk: EmakiWalk
            get() = EmakiWalk(
                id = id,
                start = Instant.ofEpochSecond(start),
                end = Instant.ofEpochSecond(start + minutes * 60),
                km = km,
                climb = climb,
                sitMinutes = sit,
                talkMinutes = talk,
                latitude = latitude,
                longitude = longitude,
                condition = WeatherCondition.fromRawValue(condition),
                temperature = temperature,
                humidity = humidity,
                windSpeed = wind,
                mark = mark,
                seekArrivals = seekArrivals,
                waypoints = waypoints,
                isHonor = isHonor,
                honorArrival = honorArrival,
                photos = photos,
                line = shape?.line(latitude ?: 40.0, longitude ?: 0.0),
            )
    }

    @Serializable
    private data class Moon(val decided: EmakiLedger.Entry, val painted: EmakiComposition, val words: String)

    @Serializable
    private data class Case(
        val name: String,
        val zodiac: String? = null,
        val isSouthern: Boolean,
        val now: Long,
        val walks: List<Recipe>,
        val archivedLater: Set<String>,
        val moons: List<Moon>,
        val moonsAfter: List<Moon>,
    )

    private val cases: List<Case> by lazy {
        val file = checkNotNull(javaClass.classLoader?.getResourceAsStream("emaki/years.json")) { "no emaki/years.json" }
        Json.decodeFromString(file.bufferedReader().use { it.readText() })
    }

    private fun moons(book: EmakiBook): List<Moon> = book.leaves.map { leaf ->
        val painted = book.composition(leaf) { name ->
            if (name.startsWith("gone")) null else listOf(listOf(214.0, 78.0, 62.0), listOf(40.0, 90.0, 120.0))
        }
        val thinned = painted.month.withWalks { walk ->
            walk.copy(
                route = walk.route.every(20),
                dwell = walk.dwell.every(20),
                profile = walk.profile?.every(16),
            )
        }
        Moon(leaf.decided, painted.copy(month = thinned), EmakiWords.description(painted))
    }

    private fun <T> List<T>.every(step: Int) = filterIndexed { index, _ -> index % step == 0 }

    @Test
    fun `android decides every moon as ios does`() {
        for (case in cases) {
            val wishes = EmakiWishes(
                zodiac = case.zodiac?.let(ZodiacSystem::fromStorageValue),
                hemisphere = if (case.isSouthern) Hemisphere.Southern else Hemisphere.Northern,
            )
            val now = Instant.ofEpochSecond(case.now)
            val walks = case.walks.map { it.walk }
            val book = EmakiBook(walks, EmakiLedger(), wishes, now)
            assertSame(case.name, case.moons, moons(book))

            val later = walks.map { if (it.id in case.archivedLater) it.archived() else it }
            assertSame("${case.name}, archived", case.moonsAfter, moons(EmakiBook(later, book.ledger, wishes, now)))
        }
    }

    /** So that agreeing means something. */
    @Test
    fun `the years hold every scene, visitor and rule`() {
        val moons = cases.flatMap { it.moons }
        assertEquals(EmakiSceneKind.entries.toSet(), moons.map { it.decided.scene }.toSet())
        assertEquals(EmakiVisitor.entries.toSet(), moons.mapNotNull { it.decided.visitor }.toSet())
        assertEquals(EmakiRule.entries.toSet(), moons.mapNotNull { it.painted.month.rule }.toSet())
        assertTrue(moons.any { it.decided.leftOut.isNotEmpty() })
        assertTrue(moons.any { it.painted.month.meteors })
        assertTrue(moons.any { it.painted.month.turningPigment != null })
        assertTrue(moons.any { "returning" in it.words })
    }

    private fun assertSame(name: String, expected: List<Moon>, actual: List<Moon>) {
        assertEquals("$name: moons", expected.size, actual.size)
        val differences = expected.zip(actual).flatMap { (ios, android) ->
            differences("$name, moon ${ios.painted.month.id}", encoded(ios), encoded(android))
        }
        assertTrue("${differences.size} differences\n" + differences.take(20).joinToString("\n"), differences.isEmpty())
    }

    private fun encoded(moon: Moon): JsonElement = Json.encodeToJsonElement(Moon.serializer(), moon)

    /** Numbers may differ in the last place, because the file was rounded. Everything else must be equal. */
    private fun differences(path: String, a: JsonElement, b: JsonElement): List<String> = when {
        a is JsonObject && b is JsonObject ->
            (a.keys + b.keys).flatMap { differences("$path.$it", a[it] ?: JsonNull, b[it] ?: JsonNull) }
        a is JsonArray && b is JsonArray && a.size == b.size ->
            a.indices.flatMap { differences("$path[$it]", a[it], b[it]) }
        a is JsonPrimitive && b is JsonPrimitive && isClose(a, b) -> emptyList()
        a == b -> emptyList()
        else -> listOf("$path: ios $a, android $b")
    }

    private fun isClose(a: JsonPrimitive, b: JsonPrimitive): Boolean {
        val x = a.doubleOrNull ?: return false
        val y = b.doubleOrNull ?: return false
        return !a.isString && !b.isString && abs(x - y) < 1e-5
    }
}
