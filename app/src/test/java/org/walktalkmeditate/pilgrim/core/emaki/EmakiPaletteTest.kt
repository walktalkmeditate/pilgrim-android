// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** `UnitTests/Emaki/EmakiPaletteTests.swift:4@6b112a5` */
class EmakiPaletteTest {
    private fun JsonObject.number(key: String) = getValue(key).jsonPrimitive.double
    private fun JsonObject.numbers(key: String) = getValue(key).jsonArray.map { it.jsonPrimitive.double }

    private fun assertPigment(actual: EmakiPigment, row: JsonObject, key: String) =
        row.numbers(key).forEachIndexed { channel, expected -> assertEquals(key, expected, actual[channel], 1e-12) }

    @Test
    fun `chance repeats the reference stream`() {
        for (row in EmakiFixtures.probes("rng")) {
            val r = EmakiRandom(row.getValue("seed").jsonPrimitive.int)
            for (value in row.numbers("values")) assertEquals(value, r(), 1e-12)
        }
    }

    @Test
    fun `noise matches the reference`() {
        for (row in EmakiFixtures.probes("noise")) {
            assertEquals(row.number("value"), EmakiNoise(row.number("x"), row.number("y")), 1e-12)
        }
        for (row in EmakiFixtures.probes("fbm")) {
            val value = EmakiNoise.fractal(row.number("x"), row.number("y"), row.getValue("octaves").jsonPrimitive.int)
            assertEquals(row.number("value"), value, 1e-12)
        }
    }

    @Test
    fun `ground follows the year`() {
        for (row in EmakiFixtures.probes("year")) {
            val ground = EmakiGround.on(row.number("day"))
            assertPigment(ground.land, row, "pig")
            assertPigment(ground.foot, row, "pig2")
            assertPigment(ground.water, row, "water")
            assertPigment(ground.leaf, row, "leaf")
            assertPigment(ground.air, row, "air")
            assertPigment(ground.high, row, "high")
        }
    }

    @Test
    fun `light follows the sun`() {
        for (row in EmakiFixtures.probes("sky")) {
            val light = EmakiLight.at(row.number("sun"))
            assertPigment(light.high, row, "top")
            assertPigment(light.low, row, "low")
            assertEquals(row.number("d"), light.density, 1e-12)
            assertEquals(row.number("h"), light.reach, 1e-12)
            assertEquals(row.number("d2"), light.glow, 1e-12)
            assertEquals(row.number("dust"), light.stars, 1e-12)
        }
    }

    @Test
    fun `photo colors become pigments`() {
        for (row in EmakiFixtures.probes("pigment")) assertPigment(EmakiInk.matching(row.numbers("rgb")), row, "value")
    }

    @Test
    fun `a mixed pigment loses its gray`() {
        for (row in EmakiFixtures.probes("clean")) {
            val (x, y, z) = row.numbers("input")
            assertPigment(EmakiInk.clean(EmakiPigment(x, y, z)), row, "value")
        }
    }
}
