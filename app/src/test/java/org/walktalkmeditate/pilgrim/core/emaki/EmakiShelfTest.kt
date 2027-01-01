// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.app.Application
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** `UnitTests/Emaki/EmakiShelfTests.swift:4@6b112a5` */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EmakiShelfTest {
    @get:Rule val folder = TemporaryFolder()

    private val files by lazy { EmakiSampleShelf(folder.root) }
    private val shelf get() = files.shelf
    private val painting by lazy { samplePainting() }

    private val ledger = EmakiLedger(
        mapOf(330 to EmakiLedger.Entry(EmakiSceneKind.LAKES, walks = listOf(EmakiLedger.Seat("a", isDark = true, place = 0)), brush = 1)),
    )

    @Test
    fun `a kept picture comes back with its owners`() {
        shelf.keep(painting, 330, "a", edition = 0)
        val back = checkNotNull(shelf.painting(330, "a"))
        assertEquals(100 to 150, back.image.width to back.image.height)
        assertArrayEquals(painting.owners.bytes(), back.owners.bytes())
        assertEquals(EmakiOwner.Walk(0), back.owners.owner(0.05, 0.05))
        assertNull(shelf.painting(330, "b"))
        assertNull(shelf.painting(331, "a"))
    }

    @Test
    fun `a new picture takes the place of the old one`() {
        shelf.keep(painting, 330, "a", edition = 0)
        shelf.keep(painting, 33, "a", edition = 0)
        shelf.keep(painting, 330, "b", edition = 0)
        assertEquals(listOf("330_b", "33_a"), files.pictures)
    }

    @Test
    fun `a damaged picture is painted again`() {
        shelf.keep(painting, 330, "a", edition = 0)
        File(shelf.folder, "330_a").writeText("not a picture")
        assertNull(shelf.painting(330, "a"))
        File(shelf.folder, "330_a").writeBytes(ByteArray(EmakiOwnerMap.BYTE_COUNT + 100))
        assertNull(shelf.painting(330, "a"))
    }

    @Test
    fun `the key changes with the picture and the brush`() {
        val composition = EmakiFixtures.composition("lakes")
        val key = checkNotNull(EmakiShelf.key(composition, brush = 1))
        assertEquals(key, EmakiShelf.key(EmakiFixtures.composition("lakes"), brush = 1))
        assertNotEquals(key, EmakiShelf.key(composition, brush = 2))
        assertNotEquals(key, EmakiShelf.key(composition.copy(month = composition.month.copy(visits = composition.month.visits + 1)), brush = 1))
        assertNull(EmakiShelf.key(composition.copy(month = composition.month.copy(temperature = Double.NaN)), brush = 1))
    }

    @Test
    fun `forgetting takes only the moon of the walk`() {
        for (moon in 329..331) shelf.keep(painting, moon, "a", edition = 0)
        shelf.keep(mapOf("hers" to listOf(listOf(1.0, 2.0, 3.0)), "others" to listOf(listOf(4.0, 5.0, 6.0))), edition = 0)
        val shared = checkNotNull(shelf.share(byteArrayOf(1), "Cold Moon", edition = 0))
        assertEquals("Cold Moon.png", shared.name)
        shelf.forget(listOf(EmakiWalks.day(3.0, moon = 330)), setOf("hers"))
        assertEquals(listOf("329_a", "331_a"), files.pictures)
        assertEquals(mapOf("others" to listOf(listOf(4.0, 5.0, 6.0))), shelf.colors())
        assertFalse(shared.exists())
        assertEquals(1, shelf.forgotten.value)
    }

    @Test
    fun `forgetting no walk changes nothing`() {
        shelf.keep(painting, 330, "a", edition = 0)
        shelf.forget(emptyList())
        assertEquals(listOf("330_a") to 0, files.pictures to shelf.edition)
    }

    @Test
    fun `a picture that could not be written is not shared`() {
        File(shelf.folder, "shared/Cold Moon.png/in the way").mkdirs()
        assertNull(shelf.share(byteArrayOf(1), "Cold Moon", edition = 0))
    }

    /** The picture was begun when the walk was still there, and ends after it was archived. */
    @Test
    fun `a picture begun before forgetting is not kept`() {
        val edition = shelf.edition
        shelf.forget(listOf(EmakiWalks.day(3.0, moon = 330)))
        shelf.keep(painting, 330, "a", edition)
        shelf.keep(mapOf("photo" to listOf(listOf(1.0, 2.0, 3.0))), edition)
        shelf.keep(ledger, edition)
        assertNull(shelf.share(byteArrayOf(1), "Cold Moon", edition))
        assertEquals(emptyList<File>(), files.files)
        shelf.keep(ledger, shelf.edition)
        assertEquals(ledger, shelf.ledger())
        assertNotNull(shelf.share(byteArrayOf(1), "Cold Moon", shelf.edition))
    }

    // Routes

    @Test
    fun `routes come back as they were`() {
        val walks = listOf(EmakiWalks.loop, EmakiWalks.line, null).mapIndexed { day, line ->
            EmakiWalks.walk(EmakiWalks.day(day + 3.0, 330)) { copy(line = line, km = 4.2, climb = 12.345678, latitude = 40.123456789, longitude = -0.1) }
        }
        shelf.keep(walks, shelf.edition)
        val routes = shelf.routes()
        fun EmakiWalk.kept() = listOf(id, start, end, km, climb, latitude, longitude, line)
        assertEquals(walks.map { it.kept() }, walks.map { routes.getValue(it.id).kept() })
    }

    @Test
    fun `routes are gone with the walk`() {
        val walk = EmakiWalks.walk(EmakiWalks.day(3.0, 330)) { copy(line = EmakiWalks.loop) }
        val before = shelf.edition
        shelf.keep(listOf(walk), before)
        shelf.forget(listOf(walk.start))
        assertEquals(emptyMap<String, EmakiWalk>(), shelf.routes())
        shelf.keep(listOf(walk), before)
        assertEquals("nor may a reading from before bring it back", emptyMap<String, EmakiWalk>(), shelf.routes())
    }

    /** A reading may be on its way while the walk goes. */
    @Test
    fun `routes are not kept while a walk goes`() {
        val walks = listOf(EmakiWalks.walk(EmakiWalks.day(3.0, 330)) { copy(line = EmakiWalks.loop) })
        shelf.keep(walks, shelf.edition)
        shelf.willForget()
        assertEquals(0, shelf.routes().size)
        shelf.keep(walks, shelf.edition)
        assertEquals(0, shelf.routes().size)
        shelf.forget(emptyList())
        shelf.keep(walks, shelf.edition)
        assertEquals("no walk went after all", 1, shelf.routes().size)
    }

    @Test
    fun `routes that are broken are read again`() {
        shelf.keep(listOf(EmakiWalks.walk(EmakiWalks.day(3.0, 330)) { copy(line = EmakiWalks.loop) }), shelf.edition)
        val file = File(shelf.folder, "routes")
        file.writeBytes(file.readBytes().copyOf(900))
        assertEquals(emptyMap<String, EmakiWalk>(), shelf.routes())
    }
}
