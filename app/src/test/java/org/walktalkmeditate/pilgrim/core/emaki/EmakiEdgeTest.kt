// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.app.Application
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Ported from `UnitTests/Emaki/EmakiEdgeTests.swift:4@6b112a5`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EmakiEdgeTest {
    @Test
    fun `a route without length still paints`() {
        val start = listOf(0.0, 0.0)
        val routes = listOf(
            emptyList(), listOf(start), listOf(start, start), listOf(start, listOf(1.0, 0.0)), listOf(start, listOf(0.0, 1.0)),
        )
        for (route in routes) for (name in listOf("range", "lakes", "river", "tree", "flock", "reeds", "snow", "meadow")) {
            assertNotNull("$name $route", EmakiPainter.paint(changed(name) { month -> month.withWalks { it.copy(route = route) } }))
        }
    }

    @Test
    fun `a returning lake with a short route still paints`() {
        val route = listOf(listOf(0.0, 0.0), listOf(1.0, 0.5), listOf(0.2, 0.8))
        assertNotNull(EmakiPainter.paint(changed("lake-108") { month -> month.withWalk(0) { it.copy(route = route) } }))
    }

    @Test
    fun `a meadow without photos is grass`() {
        assertNotNull(EmakiPainter.paint(changed("meadow") { month -> month.withWalks { it.copy(photos = emptyList()) } }))
    }

    @Test
    fun `one walk and sixty walks paint in every scene`() {
        for (scene in EmakiSceneKind.entries) for (count in listOf(1, 60)) {
            assertNotNull("$scene with $count", EmakiPainter.paint(EmakiFixtures.composition(scene).withWalkCount(count)))
        }
    }

    @Test
    fun `extreme values paint`() {
        val hot = changed("lakes") { it.copy(sunElevation = 90.0, dayOfYear = 1.0, temperature = 48.0, humidity = 100.0) }
        val cold = changed("lakes") { it.copy(sunElevation = -40.0, dayOfYear = 366.0, temperature = -35.0, humidity = 0.0) }
        assertNotNull(EmakiPainter.paint(hot))
        assertNotNull(EmakiPainter.paint(cold))
    }

    @Test
    fun `paintings asked for at once match one at a time`() {
        val composition = EmakiFixtures.composition("rain")
        val alone = paintedPixels(composition)
        val pool = Executors.newFixedThreadPool(4)
        try {
            val together = pool.invokeAll(List(4) { Callable { paintedPixels(composition) } }).map { it.get() }
            for (pixels in together) assertArrayEquals(alone, pixels)
        } finally {
            pool.shutdown()
        }
    }

    @Test
    fun `a very long route paints like its short version`() {
        val composition = EmakiFixtures.composition("tree")
        // Thirty points for every one, so every thirtieth is where it was.
        fun lengthened(route: List<List<Double>>) = route.zipWithNext { a, b ->
            List(30) { step -> listOf(a[0] + (b[0] - a[0]) * step / 30, a[1] + (b[1] - a[1]) * step / 30) }
        }.flatten() + listOf(route.last())
        val long = composition.month.withWalk(0) { it.copy(route = lengthened(it.route)) }
        assertArrayEquals(paintedPixels(composition), paintedPixels(composition.copy(month = long)))
    }

    @Test
    fun `a very long pause widens the river no more than a short one`() {
        fun lingering(value: Double) = paintedPixels(
            changed("river") { month ->
                month.withWalks { walk -> walk.copy(dwell = walk.dwell.mapIndexed { at, was -> if (at == 80) value else was }) }
            },
        )
        val longest = lingering(2.0)
        assertArrayEquals(longest, lingering(40.0))
        assertFalse(longest.contentEquals(lingering(1.0)))
    }

    @Test
    fun `values that are not numbers paint nothing`() {
        val nan = Double.NaN
        fun first(change: (EmakiMonth.Walk) -> EmakiMonth.Walk): (EmakiMonth) -> EmakiMonth = { it.withWalk(0, change) }
        fun EmakiMonth.Walk.step(point: List<Double>) = copy(route = route.mapIndexed { at, was -> if (at == 3) point else was })
        val breaks = mapOf<String, (EmakiMonth) -> EmakiMonth>(
            "sun" to { it.copy(sunElevation = nan) },
            "day" to { it.copy(dayOfYear = Double.POSITIVE_INFINITY) },
            "temperature" to { it.copy(temperature = nan) },
            "humidity" to { it.copy(humidity = nan) },
            "turning color" to { it.copy(turningPigment = listOf(1.0)) },
            "km" to first { it.copy(km = nan) },
            "climb" to first { it.copy(climb = nan) },
            "sitting" to first { it.copy(sitMinutes = nan) },
            "talking" to first { it.copy(talkMinutes = -5.0) },
            "wind" to first { it.copy(windSpeed = nan) },
            "walk's sun" to first { it.copy(sunElevation = nan) },
            "photo" to first { it.copy(photos = listOf(listOf(listOf(255.0, 0.0)))) },
            "dwell" to first { it.copy(dwell = it.dwell + Double.POSITIVE_INFINITY) },
            "route" to first { it.step(listOf(nan, 0.0)) },
            "route point" to first { it.step(listOf(1.0)) },
            "profile" to first { it.copy(profile = listOf(nan)) },
            "walk number" to first { it.copy(index = 40_000) },
            "negative walk number" to first { it.copy(index = -1) },
            "moon number" to { it.copy(id = Int.MAX_VALUE) },
            "released" to { it.copy(released = listOf(EmakiMonth.Released(nan, 0.0))) },
        )
        for ((name, breakIt) in breaks) assertNull(name, EmakiPainter.paint(changed("range", breakIt)))
    }

    @Test
    fun `a photo without colors is left out`() {
        assertNotNull(EmakiPainter.paint(changed("meadow") { month -> month.withWalks { it.copy(photos = listOf(emptyList())) } }))
    }

    @Test
    fun `a painting nobody wants any more gives nothing`() {
        var passes = 0
        assertNull(EmakiPainter.paint(EmakiFixtures.composition("lakes")) { ++passes < 20 })
        assertNull(EmakiPainter.paint(EmakiFixtures.composition("lakes")) { false })
    }

    private fun changed(name: String, change: (EmakiMonth) -> EmakiMonth): EmakiComposition =
        EmakiFixtures.composition(name).let { it.copy(month = change(it.month)) }
}
