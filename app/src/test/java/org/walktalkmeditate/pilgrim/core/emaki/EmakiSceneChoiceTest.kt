// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Test
import org.walktalkmeditate.pilgrim.data.weather.WeatherCondition

/** `UnitTests/Emaki/EmakiSceneChoiceTests.swift:4@6b112a5` */
class EmakiSceneChoiceTest {
    private fun amounts(walks: List<EmakiWalk>) = EmakiAmounts.of(walks, EmakiAlmanac.sunHeights(walks))

    private fun scene(count: Int, change: EmakiWalk.(Int) -> EmakiWalk) =
        amounts(EmakiWalks.moon(330, count, change)).scene(earlier = emptyList(), last = emptyList())

    @Test
    fun `each scene comes from its own walks`() {
        val night = Duration.ofHours(12)
        assertEquals(EmakiSceneKind.RANGE, scene(5) { copy(climb = 200.0) })
        assertEquals(EmakiSceneKind.LAKES, scene(5) { copy(line = EmakiWalks.loop) })
        assertEquals(EmakiSceneKind.RIVER, scene(5) { copy(line = EmakiWalks.line) })
        assertEquals(EmakiSceneKind.LANTERNS, scene(5) { copy(start = start - night, end = end - night) })
        assertEquals(EmakiSceneKind.TREE, scene(1) { this })
        assertEquals(EmakiSceneKind.STILL, scene(5) { copy(sitMinutes = 20.0) })
        assertEquals(EmakiSceneKind.REEDS, scene(5) { copy(condition = WeatherCondition.WIND) })
        assertEquals(EmakiSceneKind.RAIN, scene(5) { copy(condition = WeatherCondition.HEAVY_RAIN) })
        assertEquals(EmakiSceneKind.SNOW, scene(5) { copy(condition = WeatherCondition.SNOW) })
        assertEquals(EmakiSceneKind.MEADOW, scene(5) { copy(photos = listOf("a", "b")) })
        assertEquals(EmakiSceneKind.GATES, scene(5) { copy(isHonor = true) })
        assertEquals(EmakiSceneKind.FLOCK, scene(5) { copy(talkMinutes = 40.0) })
    }

    @Test
    fun `many released walks raise the range`() {
        assertEquals(EmakiSceneKind.RANGE, scene(28) { copy(isReleased = true) })
    }

    /** Their minutes may survive, but nothing in those two scenes could be painted from them. */
    @Test
    fun `released talk and sitting do not call a flock or still water`() {
        val scene = scene(6) { index -> if (index > 0) copy(isReleased = true, talkMinutes = 60.0, sitMinutes = 60.0) else this }
        assertEquals(EmakiSceneKind.TREE, scene)
    }

    @Test
    fun `nothing unusual is the tree`() {
        assertEquals(EmakiSceneKind.TREE, scene(12) { this })
        assertEquals(EmakiSceneKind.TREE, amounts(emptyList()).scene(emptyList(), last = listOf(EmakiSceneKind.TREE)))
    }

    @Test
    fun `the last scene never comes twice`() {
        val amounts = amounts(EmakiWalks.moon(330, count = 5) { copy(line = EmakiWalks.loop, talkMinutes = 15.0) })
        assertEquals(EmakiSceneKind.LAKES, amounts.scene(emptyList(), last = emptyList()))
        assertEquals(EmakiSceneKind.FLOCK, amounts.scene(emptyList(), last = listOf(EmakiSceneKind.LAKES)))
    }

    /** Photos every month make photos ordinary, and one month of rain special. */
    @Test
    fun `the scene is what is unusual for this walker`() {
        val photos = listOf("a", "b", "c", "d")
        val usual = amounts(EmakiWalks.moon(329, count = 5) { copy(photos = photos) })
        val month = amounts(
            EmakiWalks.moon(330, count = 5) { index ->
                copy(photos = photos, condition = if (index < 3) WeatherCondition.LIGHT_RAIN else null)
            },
        )
        assertEquals(EmakiSceneKind.MEADOW, month.scene(emptyList(), emptyList()))
        assertEquals(EmakiSceneKind.RAIN, month.scene(List(6) { usual }, emptyList()))
    }
}
