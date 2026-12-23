// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.design.seals

import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** The same walk makes the same seal on both platforms. */
class SealReferenceTest {

    private val reference = SealReference.load()

    private fun assertRows(what: String, expected: List<List<Double>>, actual: List<List<Double>>) {
        assertEquals("$what count", expected.size, actual.size)
        expected.zip(actual).forEachIndexed { i, (e, a) ->
            e.zip(a).forEachIndexed { j, (x, y) -> assertEquals("$what[$i][$j]", x, y, 1e-3) }
        }
    }

    @Test fun `the hash is iOS's`() {
        reference.cases.forEach { assertEquals(it.name, it.hash, it.hashed()) }
    }

    @Test fun `the hash does not depend on the phone's language`() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG"))
            reference.cases.forEach { assertEquals(it.name, it.hash, it.hashed()) }
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test fun `degrees round as C's printf rounds them`() {
        reference.trickyPoints.zip(reference.trickyText).forEach { (point, text) ->
            assertEquals(text, point.map { sealDecimal(it, 5) })
        }
    }

    @Test fun `numbers print as Swift prints them`() {
        assertEquals(reference.numbers, reference.numberInputs.map(::sealNumber))
    }

    @Test fun `rings, lines, arcs and dots are iOS's`() {
        reference.cases.forEach { case ->
            val g = case.geometry()
            assertEquals(case.name, case.rotation, g.rotationDeg.toDouble(), 1e-3)
            assertRows("${case.name} ring", case.rings, g.rings.map {
                listOf(it.radius, it.strokeWidth, it.opacity, it.dash?.get(0) ?: 0f, it.dash?.get(1) ?: 0f).map(Float::toDouble)
            })
            assertRows("${case.name} line", case.lines, g.radialLines.map {
                listOf(it.x1, it.y1, it.x2, it.y2, it.strokeWidth, it.opacity).map(Float::toDouble)
            })
            assertRows("${case.name} arc", case.arcs, g.arcs.map { arc ->
                fun end(degrees: Double) = Math.toRadians(degrees).let {
                    listOf(256 + cos(it) * arc.radius, 256 + sin(it) * arc.radius)
                }
                end(arc.startDeg.toDouble()) + end(arc.startDeg.toDouble() + arc.sweepDeg) + arc.radius.toDouble()
            })
            assertRows("${case.name} dot", case.dots, g.dots.map { listOf(it.x, it.y, it.radius).map(Float::toDouble) })
        }
    }

    @Test fun `the weather's chance is Swift's`() {
        reference.cases.forEach { case ->
            val random = SealRandom(sealHashBytes(case.hash))
            case.random.forEach { assertEquals(case.name, it, random.next(0.9, 1.05), 1e-12) }
        }
    }

    @Test fun `hills bend the third ring, and level ground takes it away`() {
        val (hilly, flat) = reference.cases.first { it.name == "a" } to reference.cases.first { it.name == "c" }
        assertNotNull(hilly.spec().elevation?.line)
        assertNotNull(flat.spec().elevation)
        assertNull(flat.spec().elevation?.line)
        assertNull("ten samples are too few", SealElevation.of(List(10) { it.toDouble() }, hilly.geometry()))
        assertNotNull(SealElevation.of(List(11) { it.toDouble() }, hilly.geometry()))
    }

    @Test fun `the writing names the season, the year and the hour`() {
        reference.cases.forEach { case ->
            assertEquals("PILGRIM · ${case.season.uppercase()} 2026", case.spec().writing?.top)
            assertEquals("${case.timeOfDay.uppercase()} WALK", case.spec().writing?.bottom)
        }
    }

    @Test fun `below the equator the seasons turn over`() {
        val july = reference.cases.first { it.name == "d" }.startMillis
        assertEquals("PILGRIM · WINTER 2026", SealWriting.of(july, -33.0, java.time.ZoneOffset.UTC).top)
    }
}
