// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.app.Application
import kotlin.system.measureTimeMillis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.walktalkmeditate.pilgrim.core.emaki.EmakiBook
import org.walktalkmeditate.pilgrim.core.emaki.EmakiLedger
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalk
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalks
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWishes

/** `UnitTests/Ink/InkAskingTests.swift` */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkAskingTest {
    private fun land(count: Int, change: EmakiWalk.(Int) -> EmakiWalk = { this }): InkLand {
        val walks = (0 until (count + 27) / 28).flatMap { moon -> EmakiWalks.moon(330 - moon, minOf(28, count - moon * 28), change) }
        return InkLand.of(EmakiBook(walks, EmakiLedger(), EmakiWishes(), EmakiWalks.day(28.0, 330)))
    }

    private fun InkLand.ids() = places.map { it.walk.id }
    private fun word(light: InkAsking.Light) = light.sentence.substring(light.word)

    @Test
    fun `a word is found in what was meant and in what was said`() {
        val land = land(5) { copy(intention = if (it == 1) "for Mother" else null) }
        val ids = land.ids()
        val asking = InkAsking(land, mapOf(ids[3] to listOf("It rained.", "My mother laughed! Then we went on."), ids[4] to listOf("Nothing.")))
        val lights = asking.lights(" MOTHER ")
        assertEquals(listOf(ids[1], ids[3]), lights.map { it.place.walk.id })
        assertEquals("only the sentence with the word", listOf("for Mother", "My mother laughed!"), lights.map { it.sentence })
        assertEquals(listOf("Mother", "mother"), lights.map(::word))
        assertTrue(asking.lights("father").isEmpty())
        assertTrue("one letter is no word", asking.lights("m").isEmpty())
        assertTrue(asking.lights("  ").isEmpty())
    }

    @Test
    fun `accents do not matter and other writing does not either`() {
        val land = land(5)
        val ids = land.ids()
        val asking = InkAsking(
            land,
            mapOf(
                ids[0] to listOf("Un café à Vézelay."), ids[1] to listOf("山の上で母を思った。静かだった。"),
                ids[2] to listOf("Straße nach Süden \uD83C\uDF32 und zurück"), ids[3] to listOf("Cafe\u0301 closed"),
            ),
        )
        assertEquals(listOf("café", "Cafe\u0301"), asking.lights("cafe").map(::word))
        assertEquals(listOf("Un café à Vézelay."), asking.lights("VEZELAY").map { it.sentence })
        assertEquals("where one sign is a word it is enough", listOf("山の上で母を思った。"), asking.lights("母").map { it.sentence })
        assertEquals(listOf("Süden"), asking.lights("suden").map(::word))
    }

    @Test
    fun `an archived walk has no words`() {
        val land = land(2) { copy(intention = "the sea", isReleased = true) }
        assertTrue(InkAsking(land, land.ids().associateWith { listOf("the sea") }).lights("sea").isEmpty())
    }

    @Test
    fun `a long sentence is cut between words`() {
        val long = "And then I walked on and on and on through the wet grass until the river came into view and everything smelled of mint and rain and I thought of nothing at all for once"
        val at = long.indexOf("river")
        val (sentence, word) = InkAsking.sentence(at..at + 4, long)
        assertTrue(sentence.length < 118)
        assertEquals("river", sentence.substring(word))
        assertTrue(sentence.startsWith("…") && sentence.endsWith("…"))
        for (part in sentence.trim('…').split(" ")) assertTrue("$part is a whole word", part in long.split(" "))
    }

    @Test
    fun `only words that the land knows twice are offered`() {
        val land = land(5)
        val said = land.ids().zip(listOf("the river", "a river and rain", "rain", "River, rain", "dust")).associate { (id, text) -> id to listOf(text) }
        assertEquals(listOf("rain", "river"), InkAsking(land, said).suggestions(listOf("dust", "rain", "river", "Rain", "snow")))
    }

    /** Typing must not wait for it. */
    @Test
    fun `five hundred walks answer at once`() {
        val land = land(500)
        val text = "We walked along the water and said little. ".repeat(60)
        val asking = InkAsking(land, land.ids().associateWith { listOf(text, "At last the heron.") })
        val millis = measureTimeMillis { assertEquals(500, asking.lights("heron").size) }
        assertTrue("$millis ms", millis < 1000)
    }

    @Test
    fun `the lantern is brighter when it is lit`() {
        fun light(isLit: Boolean) = InkHangingLantern.paint(isLit).getPixel(InkHangingLantern.WIDE / 2, 92).let { android.graphics.Color.red(it) - android.graphics.Color.blue(it) }
        assertTrue(light(true) > light(false) + 15)
    }
}
