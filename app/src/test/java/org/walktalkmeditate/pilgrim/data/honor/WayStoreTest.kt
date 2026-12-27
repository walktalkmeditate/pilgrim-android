// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.data.honor

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.di.WayStoreModule
import org.walktalkmeditate.pilgrim.domain.Clock
import org.walktalkmeditate.pilgrim.domain.honor.Way
import org.walktalkmeditate.pilgrim.domain.honor.WayJson
import org.walktalkmeditate.pilgrim.domain.honor.WayMedia
import org.walktalkmeditate.pilgrim.domain.honor.WayMoment
import org.walktalkmeditate.pilgrim.domain.honor.WayMomentKind
import org.walktalkmeditate.pilgrim.domain.honor.WayPoint
import org.walktalkmeditate.pilgrim.domain.honor.WaySource
import org.walktalkmeditate.pilgrim.domain.honor.VoiceKind
import org.walktalkmeditate.pilgrim.walk.honor.HonorFinalizer

/**
 * Port of iOS `WayStoreTests.swift@7c200bf`, less its expiry sweep tests
 * ([WayStoreSweepTest]'s), plus Android's link files, staging, and media
 * gathering, and Stage 21-2's pilgrimage tree: iOS's stage store tests,
 * `retireMany`, `list()` stepping over stages, the stage listing, and the
 * temp sweep's reach. Robolectric only for the module's `noBackupFilesDir`
 * root; every other test runs on a temp folder.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WayStoreTest {

    @get:Rule val folder = TemporaryFolder()

    private val now = Instant.ofEpochSecond(2_000_000)
    private var clockMillis = now.toEpochMilli()
    private lateinit var dir: File
    private lateinit var store: WayStore

    @Before
    fun setUp() {
        dir = File(folder.root, "Ways")
        clockMillis = now.toEpochMilli()
        store = WayStore({ dir }, Clock { clockMillis })
    }

    private fun way(id: String, expires: Instant? = null, title: String = id) = Way(
        id = id,
        source = WaySource.Share(id = "abc", pageUrl = "https://walk.pilgrimapp.org/abc"),
        title = title,
        departedAt = now,
        tzIdentifier = null,
        expires = expires,
        route = listOf(WayPoint(0.0, 0.0, null, 0.0), WayPoint(0.0, 0.001, null, 60.0)),
        totalDistanceMeters = 111.0,
        theirActiveSeconds = 60.0,
        moments = emptyList(),
        weather = null,
    )

    private fun ownWay(walkUuid: String = SOURCE_WALK, title: String = "own") = Way(
        id = "walk:$walkUuid",
        source = WaySource.OwnWalk(walkUuid),
        title = title,
        departedAt = now,
        tzIdentifier = "Europe/Madrid",
        expires = null,
        route = listOf(WayPoint(42.88, -8.54, 260.0, 0.0), WayPoint(42.881, -8.54, null, 90.0)),
        totalDistanceMeters = 111.0,
        theirActiveSeconds = 90.0,
        moments = listOf(
            WayMoment(
                id = "voice-1",
                frac = 0.5,
                at = null,
                kind = WayMomentKind.Voice(
                    endFrac = 0.6,
                    duration = 12.0,
                    kind = VoiceKind.SPOKEN,
                    media = WayMedia.Recording("recordings/$walkUuid/a.wav"),
                ),
                transcript = "the river bends here",
            ),
        ),
        weather = null,
    )

    /** With a link unread nobody can say which Ways were walked: the media goes as promised, the rest stays. */
    @Test
    fun `a sweep that cannot read a link takes only media`() {
        store.save(way("share:walkedXXXX", expires = now.minusSeconds(1)))
        store.link(WALK, "share:walkedXXXX", arrival = null)
        store.mediaFile("share:walkedXXXX", "audio/1.m4a")!!.apply { parentFile!!.mkdirs() }.writeText("x")
        val link = File(dir, "links/$WALK.json")
        link.setReadable(false)

        assertEquals(listOf("share:walkedXXXX"), store.sweepExpired(now, held = emptySet()))

        link.setReadable(true)
        assertNotNull(store.load("share:walkedXXXX"))
        assertFalse(store.hasMedia("share:walkedXXXX"))
    }

    /** A damaged file never reads again, so waiting for it would keep the sharer's route past the day they chose. */
    @Test
    fun `a damaged link does not stop the sweep`() {
        store.save(way("share:unwalkedXX", expires = now.minusSeconds(1)))
        store.link(WALK, "share:walkedXXXX", arrival = null)
        File(dir, "links/${UUID.randomUUID()}.json").writeText("{\"half")

        store.sweepExpired(now, held = emptySet())

        assertNull(store.load("share:unwalkedXX"))
    }

    // ---- iOS WayStoreTests ----

    @Test
    fun `save, load, and list a Way`() {
        store.save(way("share:aaaaaaaaaa"))

        assertEquals("share:aaaaaaaaaa", store.load("share:aaaaaaaaaa")?.title)
        assertEquals(listOf("share:aaaaaaaaaa"), store.list().map { it.id })
    }

    @Test
    fun `a media path that leaves the Way's media folder is refused`() {
        store.save(way("share:aaaaaaaaaa"))

        assertEquals(null, store.mediaFile("share:aaaaaaaaaa", "../../../databases/pilgrim.db"))
        assertEquals(null, store.mediaFile("share:aaaaaaaaaa", "../way.json"))
    }

    @Test
    fun `links and replies survive media deletion`() {
        store.save(way("share:aaaaaaaaaa"))
        val walk = UUID.randomUUID().toString()
        store.link(walk, "share:aaaaaaaaaa", WayArrival(theirSeconds = 600.0, yourSeconds = 540.0))
        store.setReply("share:aaaaaaaaaa", originN = 3, relativePath = "recordings/x/y.wav")
        val media = store.mediaFile("share:aaaaaaaaaa", "audio/1.m4a")!!
        media.parentFile!!.mkdirs()
        media.writeBytes(ByteArray(1024) { 1 })

        assertTrue(store.diskUsage("share:aaaaaaaaaa") >= 1024)
        assertTrue(store.hasMedia("share:aaaaaaaaaa"))
        store.deleteMedia("share:aaaaaaaaaa")

        assertFalse(store.hasMedia("share:aaaaaaaaaa"))
        assertEquals("share:aaaaaaaaaa", store.wayId(walk))
        assertEquals(WayLink("share:aaaaaaaaaa", theirSeconds = 600.0, yourSeconds = 540.0), store.wayLink(walk))
        assertEquals(mapOf(3 to "recordings/x/y.wav"), store.replies("share:aaaaaaaaaa"))
        assertEquals("share:aaaaaaaaaa", store.way(walk)?.id)
    }

    @Test
    fun `stray folder names are ignored and bad ids refused`() {
        File(dir, "..%2Fescape").mkdirs()

        assertTrue(store.list().isEmpty())
        assertThrows(IllegalArgumentException::class.java) { store.save(way("share:../x")) }
        assertFalse(WayStore.isValidId("index.json"))
        assertTrue(WayStore.isValidId("walk:${UUID.randomUUID()}"))
        assertTrue(WayStore.isValidId("walk:${UUID.randomUUID().toString().uppercase()}"))
    }

    @Test
    fun `read paths guard invalid ids without throwing`() {
        assertNull(store.load("index.json"))
        assertEquals(emptyMap<Int, String>(), store.replies("../x"))
        assertThrows(IllegalArgumentException::class.java) {
            store.link(UUID.randomUUID().toString(), "../x", arrival = null)
        }
        assertThrows(IllegalArgumentException::class.java) {
            store.setReply("../x", originN = 1, relativePath = "a")
        }
    }

    @Test
    fun `delete removes everything and every link to the Way`() {
        store.save(way("share:aaaaaaaaaa"))
        val walk = UUID.randomUUID().toString()
        store.link(walk, "share:aaaaaaaaaa", arrival = null)

        store.delete("share:aaaaaaaaaa")

        assertNull(store.load("share:aaaaaaaaaa"))
        assertNull(store.wayId(walk))
        assertEquals(0L, store.diskUsage(store.list()))
    }

    @Test
    fun `list returns the newest acceptance first`() {
        store.save(way("share:firstfirst"))
        clockMillis += 60_000
        store.save(way("share:secondsecd"))

        assertEquals(listOf("share:secondsecd", "share:firstfirst"), store.list().map { it.id })
    }

    @Test
    fun `re-saving a Way keeps its acceptedAt and overwrites way json`() {
        store.save(way("share:aaaaaaaaaa"))
        val firstAcceptedAt = store.acceptedAt("share:aaaaaaaaaa")
        clockMillis += 60_000

        store.save(way("share:aaaaaaaaaa", title = "updated"))

        assertEquals(firstAcceptedAt, store.acceptedAt("share:aaaaaaaaaa"))
        assertEquals(now, firstAcceptedAt)
        assertEquals("updated", store.load("share:aaaaaaaaaa")?.title)
    }

    // ---- ids: iOS's allow-list, before any path use ----

    @Test
    fun `the id allow-list accepts exactly iOS's three shapes`() {
        assertTrue(WayStore.isValidId("share:Ab0_-Ab0_-"))
        assertTrue(WayStore.isValidId("walk:" + "a".repeat(36)))
        assertTrue(WayStore.isValidId("pilgrimage:camino-frances:12"))
        assertTrue(WayStore.isValidId("pilgrimage:a:0"))
    }

    @Test
    fun `the id allow-list refuses traversal, wrong lengths, and unknown prefixes`() {
        listOf(
            "walk:../../../../../../../../../../../../x",
            "share:../abcdefg",
            "share:abcdefghi",
            "share:abcdefghijk",
            "walk:" + "a".repeat(35),
            "walk:" + "a".repeat(37),
            "walk:" + "g".repeat(36),
            "pilgrimage:Camino:1",
            "pilgrimage:camino:1234",
            "pilgrimage::1",
            "seek:abcdefghij",
            "Share:abcdefghij",
            "links",
            "staging",
            "",
            "share:abcdefghij\n",
            " share:abcdefghij",
        ).forEach { id -> assertFalse("'$id' must be refused", WayStore.isValidId(id)) }
    }

    // The second half of iOS's `testTheStoreAcceptsStageIdsAndRefusesEverythingElse`
    // (`PilgrimageWayImporterTests.swift@7c200bf`); the importer needs both rules.
    @Test
    fun `a route id is the dataset's slug, and a stage's Way id names its route and index`() {
        assertTrue(WayStore.isValidId("pilgrimage:camino-frances:0"))
        assertTrue(WayStore.isValidId("pilgrimage:camino-frances:199"))
        assertFalse(WayStore.isValidId("pilgrimage"))
        assertFalse(WayStore.isValidId("pilgrimage:../etc:0"))
        assertFalse("slugs are lowercase", WayStore.isValidId("pilgrimage:Camino:0"))
        assertFalse(WayStore.isValidId("pilgrimage:camino-frances:1000"))
        assertTrue(WayStore.isValidRouteId("camino-frances"))
        assertFalse(WayStore.isValidRouteId("../etc/passwd"))
        assertEquals("pilgrimage:camino-frances:7", WayStore.stageWayId(routeId = "camino-frances", stageIndex = 7))
    }

    @Test
    fun `a route id is 1 to 64 of lowercase ASCII letters, digits, and hyphens, the whole of it`() {
        listOf("a", "-", "a--b", "x".repeat(64), "camino-norte").forEach {
            assertTrue("'$it' must pass", WayStore.isValidRouteId(it))
        }
        listOf("", "x".repeat(65), "Camino", "caminofrancés", "camino frances", "camino_frances", "camino\n", "٣").forEach {
            assertFalse("'$it' must be refused", WayStore.isValidRouteId(it))
        }
    }

    @Test
    fun `a refused id touches no file`() {
        assertThrows(IllegalArgumentException::class.java) { store.save(way("share:../x")) }
        assertThrows(IllegalArgumentException::class.java) { store.mediaDirectory("../x") }
        store.delete("../x")
        store.deleteMedia("../x")

        assertFalse("nothing was created", dir.exists())
        assertFalse(File(folder.root, "x").exists())
        assertEquals(0L, store.diskUsage("../x"))
        assertFalse(store.hasMedia("../x"))
        assertNull(store.acceptedAt("../x"))
    }

    // ---- save overwrites, accepted.json once (parity spec correction 2) ----

    @Test
    fun `accepted json is written only when absent`() {
        store.save(way("share:aaaaaaaaaa"))
        val accepted = File(dir, "share:aaaaaaaaaa/accepted.json")
        val first = accepted.readText()
        clockMillis += 3_600_000

        store.save(way("share:aaaaaaaaaa"))

        assertEquals(first, accepted.readText())
        assertEquals("""{"acceptedAt":"1970-01-24T03:33:20Z"}""", first)
    }

    // ---- replies (parity spec correction 3) ----

    @Test
    fun `a second reply to the same voice replaces the first`() {
        store.save(ownWay())
        store.setReply(OWN_ID, originN = 1, relativePath = "recordings/a/1.wav")
        store.setReply(OWN_ID, originN = 2, relativePath = "recordings/a/2.wav")
        store.setReply(OWN_ID, originN = 1, relativePath = "recordings/b/1.wav")

        assertEquals(mapOf(1 to "recordings/b/1.wav", 2 to "recordings/a/2.wav"), store.replies(OWN_ID))
        assertEquals(
            """{"1":"recordings/b/1.wav","2":"recordings/a/2.wav"}""",
            File(dir, "$OWN_ID/replies.json").readText(),
        )
    }

    @Test
    fun `a reply is filed before the Way was ever listed, and lists nothing by itself`() {
        store.stage(WALK, ownWay())

        store.setReply(OWN_ID, originN = 1, relativePath = "recordings/a/1.wav")

        assertEquals(mapOf(1 to "recordings/a/1.wav"), store.replies(OWN_ID))
        assertEquals(emptyList<Way>(), store.list())
        assertEquals("never in staging", listOf("way.json"), File(dir, "staging/$WALK").list()!!.toList())
        store.promoteStaged(WALK)
        assertEquals(mapOf(1 to "recordings/a/1.wav"), store.replies(OWN_ID))
    }

    @Test
    fun `replies that cannot be read are never written over`() {
        store.save(ownWay())
        store.setReply(OWN_ID, originN = 1, relativePath = "recordings/a/1.wav")
        val file = File(dir, "$OWN_ID/replies.json")
        file.setReadable(false)

        assertThrows(IOException::class.java) { store.setReply(OWN_ID, originN = 2, relativePath = "recordings/a/2.wav") }

        file.setReadable(true)
        assertEquals(mapOf(1 to "recordings/a/1.wav"), store.replies(OWN_ID))
    }

    @Test
    fun `damaged replies are set aside, and the next reply still files`() {
        store.save(ownWay())
        File(dir, "$OWN_ID/replies.json").writeText("{\"half")

        store.setReply(OWN_ID, originN = 2, relativePath = "recordings/a/2.wav")

        assertEquals(mapOf(2 to "recordings/a/2.wav"), store.replies(OWN_ID))
        val aside = File(dir, OWN_ID).listFiles()!!.single { it.name.startsWith("replies-unreadable-") }
        assertEquals("{\"half", aside.readText())
    }

    private fun wayWithVoices(vararg paths: String) = ownWay().let { way ->
        way.copy(
            moments = paths.mapIndexed { n, path ->
                way.moments.single().copy(
                    id = "voice-${n + 1}",
                    kind = WayMomentKind.Voice(1.0, 5.0, VoiceKind.SPOKEN, WayMedia.Recording(path)),
                )
            },
        )
    }

    /** Voices are numbered by the recordings still on the phone, so deleting the first renumbers the rest. */
    @Test
    fun `replies follow their voice when an earlier recording is deleted`() {
        val before = wayWithVoices("a", "b", "c")
        listOf("a", "b", "c").forEachIndexed { n, path ->
            store.setReply(OWN_ID, originN = n + 1, relativePath = "reply-$path", originPath = path)
        }

        assertEquals(mapOf(1 to "reply-b", 2 to "reply-c"), store.replies(wayWithVoices("b", "c")))
        assertEquals("a voice that comes back finds its reply", 3, store.replies(before).size)
    }

    /** Up to 2.2.0 every reply was filed by number; only the Way listed beside them knows which voice each was. */
    @Test
    fun `replies filed by number follow their voice too`() {
        store.save(wayWithVoices("a", "b", "c"))
        (1..3).forEach { store.setReply(OWN_ID, originN = it, relativePath = "reply-$it") }
        val rebuilt = wayWithVoices("b", "c")
        val expected = mapOf(1 to "reply-2", 2 to "reply-3")

        assertEquals("as the walk begins", expected, store.replies(rebuilt))
        store.save(rebuilt)
        assertEquals("after it ends", expected, store.replies(rebuilt))
        store.save(rebuilt)
        assertEquals("and after the next", expected, store.replies(rebuilt))
    }

    @Test
    fun `replies outlive a walk taken while the recordings were missing`() {
        val whole = wayWithVoices("a", "b")
        store.save(whole)
        (1..2).forEach { store.setReply(OWN_ID, originN = it, relativePath = "reply-$it") }

        store.save(wayWithVoices())
        store.save(wayWithVoices("b"))

        assertEquals(mapOf(1 to "reply-1", 2 to "reply-2"), store.replies(whole))
    }

    /** Listing the new numbering over replies still filed by the old one would put each under another voice. */
    @Test
    fun `a Way is not renumbered while its replies cannot be read`() {
        val before = wayWithVoices("a", "b")
        store.save(before)
        store.setReply(OWN_ID, originN = 2, relativePath = "reply-2")
        val file = File(dir, "$OWN_ID/replies.json")
        file.setReadable(false)

        assertThrows(IOException::class.java) { store.save(wayWithVoices("b")) }

        file.setReadable(true)
        val wayFile = File(dir, "$OWN_ID/way.json")
        wayFile.setReadable(false)
        assertThrows("the only record of what the old numbers meant", IOException::class.java) {
            store.save(wayWithVoices("b"))
        }
        wayFile.setReadable(true)
        assertEquals(before, store.load(OWN_ID))
        assertEquals(mapOf(1 to "reply-2"), store.replies(wayWithVoices("b")))
    }

    @Test
    fun `a new reply replaces the one filed by number`() {
        val way = wayWithVoices("a")
        store.save(way)
        store.setReply(OWN_ID, originN = 1, relativePath = "old")

        store.setReply(OWN_ID, originN = 1, relativePath = "new", originPath = "a")
        assertEquals(mapOf(1 to "new"), store.replies(way))
        store.save(way)
        assertEquals(mapOf(1 to "new"), store.replies(way))
    }

    @Test
    fun `replies keys that are not integers are dropped`() {
        store.save(ownWay())
        File(dir, "$OWN_ID/replies.json").writeText("""{"1":"a","x":"b","-1":"c"}""")

        assertEquals(mapOf(1 to "a", -1 to "c"), store.replies(OWN_ID))
    }

    // ---- links: one file per walk, atomic ----

    @Test
    fun `a link round-trips with and without arrival numbers`() {
        val arrived = UUID.randomUUID().toString()
        val unfinished = UUID.randomUUID().toString().uppercase()
        store.link(arrived, OWN_ID, WayArrival(theirSeconds = 2400.0, yourSeconds = 2100.0))
        store.link(unfinished, OWN_ID, arrival = null)

        assertEquals(WayLink(OWN_ID, 2400.0, 2100.0), store.wayLink(arrived))
        assertEquals(WayLink(OWN_ID), store.wayLink(unfinished))
        assertEquals(
            """{"theirSeconds":2400.0,"wayId":"$OWN_ID","yourSeconds":2100.0}""",
            File(dir, "links/$arrived.json").readText(),
        )
        assertEquals("""{"wayId":"$OWN_ID"}""", File(dir, "links/$unfinished.json").readText())
    }

    @Test
    fun `a link file is named for the walk uuid verbatim`() {
        val imported = UUID.randomUUID().toString().uppercase()
        store.link(imported, OWN_ID, arrival = null)

        assertEquals(listOf("$imported.json"), File(dir, "links").list()!!.toList())
        assertEquals(OWN_ID, store.wayId(imported))
    }

    @Test
    fun `linking again overwrites only that walk's link`() {
        val first = UUID.randomUUID().toString()
        val second = UUID.randomUUID().toString()
        store.link(first, OWN_ID, arrival = null)
        store.link(second, "share:aaaaaaaaaa", arrival = null)

        store.link(first, OWN_ID, WayArrival(10.0, 9.0))

        assertEquals(WayLink(OWN_ID, 10.0, 9.0), store.wayLink(first))
        assertEquals(WayLink("share:aaaaaaaaaa"), store.wayLink(second))
    }

    @Test
    fun `a torn temp link file is ignored by readers and by delete`() {
        val walk = UUID.randomUUID().toString()
        val other = UUID.randomUUID().toString()
        store.link(walk, OWN_ID, WayArrival(10.0, 9.0))
        val links = File(dir, "links")
        File(links, ".$walk.json.${UUID.randomUUID()}.tmp").writeText("""{"wayId":"share:bbbbbbbb""")
        File(links, ".$other.json.${UUID.randomUUID()}.tmp").writeText("""{"wayId":"$OWN_ID"}""")

        assertEquals(WayLink(OWN_ID, 10.0, 9.0), store.wayLink(walk))
        assertNull("a temp file is not a link", store.wayLink(other))

        store.delete(OWN_ID)

        assertNull(store.wayLink(walk))
        assertEquals("delete leaves temp files alone", 2, links.list()!!.size)
    }

    @Test
    fun `a corrupt committed link reads as absent and harms no other link`() {
        val torn = UUID.randomUUID().toString()
        val good = UUID.randomUUID().toString()
        store.link(good, OWN_ID, arrival = null)
        File(dir, "links").mkdirs()
        File(dir, "links/$torn.json").writeText("""{"wayId":""")

        assertNull(store.wayLink(torn))
        store.link(UUID.randomUUID().toString(), "share:aaaaaaaaaa", arrival = null)
        assertEquals(WayLink(OWN_ID), store.wayLink(good))
    }

    @Test
    fun `no write leaves a temp file behind`() {
        store.save(ownWay())
        store.setReply(OWN_ID, 1, "recordings/a/1.wav")
        store.link(WALK, OWN_ID, arrival = null)
        store.stage(UUID.randomUUID().toString(), ownWay())

        val leftovers = dir.walkTopDown().filter { it.isFile && it.name.endsWith(".tmp") }.toList()
        assertEquals(emptyList<File>(), leftovers)
    }

    @Test
    fun `link and staging refuse a walk uuid that could be a path`() {
        listOf("../../../../../../../../../../../../../x", "a".repeat(35), "a/b".padEnd(36, 'c')).forEach { uuid ->
            assertThrows(IllegalArgumentException::class.java) { store.link(uuid, OWN_ID, arrival = null) }
            assertThrows(IllegalArgumentException::class.java) { store.stage(uuid, ownWay()) }
            assertNull(store.wayLink(uuid))
            assertNull(store.staged(uuid))
        }
        assertFalse(dir.exists())
    }

    // ---- own walks ----

    @Test
    fun `an own-walk Way round-trips and has no media`() {
        val own = ownWay()
        store.save(own)

        assertEquals(own, store.load(OWN_ID))
        assertFalse(store.hasMedia(OWN_ID))
        assertEquals(
            File(dir, OWN_ID).listFiles()!!.filter { it.isFile }.sumOf(::allocatedBytesOf),
            store.diskUsage(OWN_ID),
        )
        assertEquals(setOf("way.json", "accepted.json"), File(dir, OWN_ID).list()!!.toSet())
    }

    // Owner decision 4: iOS's `totalFileAllocatedSize`, so a small file costs its block.
    @Test
    fun `a Way's size is the allocated bytes of its files, a download still gathering left out`() {
        val blocks = WayStore({ dir }, Clock { clockMillis }, syncDirectory = { true }, allocatedBytes = { 4_096L })
        blocks.save(way("share:aaaaaaaaaa"))
        File(dir, "share:aaaaaaaaaa/media/audio/1.m4a").apply { parentFile!!.mkdirs() }.writeBytes(ByteArray(10))
        blocks.mediaPartialFile("share:aaaaaaaaaa", "audio/2.m4a")!!.writeBytes(ByteArray(10))

        assertEquals("way.json, accepted.json, and one voice", 3 * 4_096L, blocks.diskUsage("share:aaaaaaaaaa"))
    }

    @Test
    fun `allocated size counts whole blocks, and a file with none its length`() {
        val file = folder.newFile("one-byte").apply { writeBytes(byteArrayOf(1)) }

        val allocated = allocatedBytesOf(file)

        assertTrue(allocated == 1L || (allocated >= 512 && allocated % 512 == 0L))
    }

    @Test
    fun `a gathering file sits in the Way's folder outside media, named for its path`() {
        store.save(way("share:aaaaaaaaaa"))

        val partial = store.mediaPartialFile("share:aaaaaaaaaa", "photos/12.jpg")!!

        assertEquals(File(dir, "share:aaaaaaaaaa"), partial.parentFile)
        assertTrue(partial.name.startsWith(".") && partial.name.endsWith(".tmp"))
        assertNull(store.mediaPartialFile("share:aaaaaaaaaa", "../../x.jpg"))
        partial.writeBytes(byteArrayOf(1))
        assertFalse("never media", store.hasMedia("share:aaaaaaaaaa"))
    }

    // iOS's deliver guard (`WayMediaDownloader.swift:270-296@7c200bf`).
    @Test
    fun `landing a file makes media's folders one at a time, and never a gone Way's folder`() {
        store.save(way("share:aaaaaaaaaa"))
        val partial = store.mediaPartialFile("share:aaaaaaaaaa", "audio/1.m4a")!!.apply { writeText("voice") }

        assertTrue(store.landMedia("share:aaaaaaaaaa", "audio/1.m4a", partial))
        assertEquals("voice", File(dir, "share:aaaaaaaaaa/media/audio/1.m4a").readText())
        assertFalse(partial.exists())

        val late = File(folder.root, "late.tmp").apply { writeText("late") }
        store.delete("share:aaaaaaaaaa")
        assertFalse(store.landMedia("share:aaaaaaaaaa", "audio/2.m4a", late))
        assertFalse(File(dir, "share:aaaaaaaaaa").exists())
        assertFalse(late.exists())
    }

    // A Settings delete and the media worker run on different threads of the UI process.
    @Test
    fun `a delete racing a landing waits for it, then takes the landed file too, leaving no orphan folder`() {
        lateinit var racing: WayStore
        lateinit var deleting: Thread
        var landing = false
        var deleteWaited = false
        racing = WayStore(
            { dir },
            Clock { clockMillis },
            // The landing's fsync runs after its rename, inside it: the delete starts right then.
            syncDirectory = {
                if (landing) {
                    landing = false
                    deleting = Thread { racing.delete("share:aaaaaaaaaa") }.apply { start() }
                    deleting.join(RACE_WAIT_MILLIS)
                    deleteWaited = deleting.isAlive
                }
                true
            },
        )
        racing.save(way("share:aaaaaaaaaa"))
        val partial = racing.mediaPartialFile("share:aaaaaaaaaa", "audio/1.m4a")!!.apply { writeText("voice") }
        landing = true

        assertTrue(racing.landMedia("share:aaaaaaaaaa", "audio/1.m4a", partial))
        deleting.join(JOIN_BUDGET_MILLIS)

        assertTrue("the delete waits for the landing", deleteWaited)
        assertFalse(File(dir, "share:aaaaaaaaaa").exists())
    }

    @Test
    fun `a partial is opened only for a Way that still loads, and the temp sweep leaves it while held`() {
        store.save(way("share:aaaaaaaaaa"))
        val partial = store.mediaPartialFile("share:aaaaaaaaaa", "audio/1.m4a")!!

        assertNotNull(store.holdMediaPartial("share:aaaaaaaaaa", partial) { it.writeText("voi") })
        partial.setLastModified(0L)
        assertEquals("held", 0, store.sweepTempFiles(olderThanMillis = Long.MAX_VALUE))
        store.releaseMediaPartial(partial)
        assertEquals("released", 1, store.sweepTempFiles(olderThanMillis = Long.MAX_VALUE))

        store.delete("share:aaaaaaaaaa")
        assertNull(store.holdMediaPartial("share:aaaaaaaaaa", partial) { error("never opened") })
        assertFalse(File(dir, "share:aaaaaaaaaa").exists())
    }

    @Test
    fun `a partial left empty goes with its hold, and one with bytes stays to be resumed`() {
        store.save(way("share:aaaaaaaaaa"))
        val empty = store.mediaPartialFile("share:aaaaaaaaaa", "audio/1.m4a")!!
        val started = store.mediaPartialFile("share:aaaaaaaaaa", "audio/2.m4a")!!

        store.holdMediaPartial("share:aaaaaaaaaa", empty) { it.createNewFile() }
        store.holdMediaPartial("share:aaaaaaaaaa", started) { it.writeText("voi") }
        store.releaseMediaPartial(empty)
        store.releaseMediaPartial(started)

        assertFalse(empty.exists())
        assertEquals("voi", started.readText())
    }

    @Test
    fun `list includes own-walk Ways and steps over the links and staging folders`() {
        store.link(WALK, OWN_ID, arrival = null)
        store.stage(WALK, ownWay(title = "staged"))
        assertTrue(store.list().isEmpty())

        store.save(ownWay())

        assertEquals(listOf(OWN_ID), store.list().map { it.id })
    }

    // ---- staging (Android) ----

    @Test
    fun `a staged Way is neither listed nor loadable until promoted`() {
        store.stage(WALK, ownWay())

        assertEquals(ownWay(), store.staged(WALK))
        assertNull(store.load(OWN_ID))
        assertTrue(store.list().isEmpty())
    }

    @Test
    fun `promotion lists the staged Way and removes the staging`() {
        store.stage(WALK, ownWay())

        val promoted = store.promoteStaged(WALK)

        assertEquals(ownWay(), promoted)
        assertEquals(ownWay(), store.load(OWN_ID))
        assertEquals(now, store.acceptedAt(OWN_ID))
        assertNull(store.staged(WALK))
        assertTrue(store.listStaged().isEmpty())
    }

    @Test
    fun `promotion overwrites the listed Way and keeps the first acceptance`() {
        store.save(ownWay(title = "first honoring's build"))
        clockMillis += 86_400_000
        val repeat = UUID.randomUUID().toString()
        store.stage(repeat, ownWay(title = "this honoring's build"))

        store.promoteStaged(repeat)

        assertEquals("this honoring's build", store.load(OWN_ID)?.title)
        assertEquals(now, store.acceptedAt(OWN_ID))
    }

    @Test
    fun `promoting nothing staged changes nothing`() {
        store.save(ownWay(title = "listed"))

        assertNull(store.promoteStaged(WALK))
        assertEquals("listed", store.load(OWN_ID)?.title)
    }

    @Test
    fun `discard removes only that walk's staging`() {
        val other = UUID.randomUUID().toString()
        store.stage(WALK, ownWay())
        store.stage(other, ownWay())
        store.link(WALK, OWN_ID, arrival = null)
        store.save(ownWay())

        store.discardStaged(WALK)

        assertNull(store.staged(WALK))
        assertEquals(listOf(other), store.listStaged().map { it.walkUuid })
        assertEquals(OWN_ID, store.wayId(WALK))
        assertNotNull(store.load(OWN_ID))
    }

    @Test
    fun `listStaged reports when each Way was staged`() {
        store.stage(WALK, ownWay())
        val staged = File(dir, "staging/$WALK/way.json")
        staged.setLastModified(1_700_000_000_000L)
        File(dir, "staging/not-a-uuid").mkdirs()

        assertEquals(listOf(StagedWay(WALK, 1_700_000_000_000L)), store.listStaged())
    }

    // ---- the pilgrimage tree (pilgrimage-stage spec P2 §1) ----

    private fun stageWay(routeId: String = "camino-frances", index: Int = 0) =
        way(WayStore.stageWayId(routeId, index)).copy(
            source = WaySource.Pilgrimage(routeId = routeId, stageIndex = index),
            marks = emptyList(),
        )

    // iOS `testAStageWayRoundTripsThroughTheStore` (`PilgrimageWayImporterTests.swift@7c200bf`).
    // Its last assertion is inverted here (2026-10-02, spec P1 C16): Android's list() steps over
    // stage ids before decoding them (P2 A-11), so the stage is found through the stage listing.
    @Test
    fun `a stage Way round-trips through the store`() {
        val stage = stageWay()
        store.save(stage)

        assertEquals(stage.id, store.load("pilgrimage:camino-frances:0")?.id)
        val packageDir = store.pilgrimageDirectory("camino-frances")!!
        assertTrue(packageDir.path.endsWith("pilgrimage/camino-frances"))
        assertNull(store.pilgrimageDirectory("../etc"))
        assertFalse("list() steps over a stage id", store.list().any { it.id == stage.id })
        assertEquals(listOf(stage.id), store.stageWayIds())
    }

    @Test
    fun `a route's package files sit in its folder, the swap marker beside the routes`() {
        val route = File(dir, "pilgrimage/camino-frances")

        assertEquals(File(dir, "pilgrimage"), store.pilgrimageRoot)
        assertEquals(File(route, "route.json"), store.routeFile("camino-frances"))
        assertEquals(File(route, "release.txt"), store.releaseFile("camino-frances"))
        assertEquals(File(route, "ledger.json"), store.ledgerFile("camino-frances"))
        assertEquals(File(route, "ledger.json.lock"), store.ledgerLockFile("camino-frances"))
        assertEquals(File(dir, "pilgrimage/replacing.txt"), store.replacingFile)
        listOf("../etc", "Camino", "", "camino-frances/x").forEach { refused ->
            assertNull(refused, store.pilgrimageDirectory(refused))
            assertNull(refused, store.routeFile(refused))
            assertNull(refused, store.releaseFile(refused))
            assertNull(refused, store.ledgerFile(refused))
            assertNull(refused, store.ledgerLockFile(refused))
        }
        assertFalse("nothing was created", dir.exists())
    }

    @Test
    fun `route ids are the slug-named folders, a ledger-only one included and the marker never`() {
        store.writePilgrimageFile(store.routeFile("camino-frances")!!, "{}".toByteArray())
        store.writePilgrimageFile(store.ledgerFile("camino-norte")!!, "{}".toByteArray())
        store.writePilgrimageFile(store.replacingFile, "camino-frances".toByteArray())
        File(dir, "pilgrimage/Not-A-Slug").mkdirs()

        assertEquals(setOf("camino-frances", "camino-norte"), store.pilgrimageRouteIds().toSet())
        assertEquals("camino-frances", store.replacingFile.readText())
    }

    @Test
    fun `only the tree's own files are written through it`() {
        listOf(
            store.ledgerLockFile("camino-frances")!!,
            File(store.pilgrimageDirectory("camino-frances"), "other.json"),
            File(dir, "pilgrimage:camino-frances:0/way.json"),
            File(dir, "pilgrimage/Camino/route.json"),
            File(dir, "replacing.txt"),
        ).forEach { file ->
            assertThrows(file.path, IllegalArgumentException::class.java) {
                store.writePilgrimageFile(file, byteArrayOf(1))
            }
        }
        assertFalse(dir.exists())
    }

    // iOS `testRetireManyFollowsTheSweepsRuleAndLeavesTheIndexAlone`. Android has a link file per
    // walk, not an index, so "the index alone" is every link file's bytes and modification time.
    @Test
    fun `retire many follows the sweep's rule and leaves every link file alone`() {
        store.save(way("share:unwalkedXX"))
        store.save(way("share:walkedXXXX"))
        val walk = UUID.randomUUID().toString()
        store.link(walk, "share:walkedXXXX", arrival = null)
        listOf("share:unwalkedXX", "share:walkedXXXX").forEach { id ->
            store.mediaFile(id, "audio/1.m4a")!!.apply { parentFile!!.mkdirs() }.writeBytes(byteArrayOf(1))
        }
        val links = File(dir, "links").listFiles()!!.onEach { it.setLastModified(1_000_000L) }
        val before = links.associate { it.name to (it.readBytes().toList() to it.lastModified()) }

        store.retireMany(listOf("share:unwalkedXX", "share:walkedXXXX", "../escape"), liveSessionWayIds = emptySet())

        assertNull("whole folder gone", store.load("share:unwalkedXX"))
        assertFalse(File(dir, "share:unwalkedXX").exists())
        assertNotNull("way.json kept", store.load("share:walkedXXXX"))
        assertFalse("media gone", store.hasMedia("share:walkedXXXX"))
        assertEquals("share:walkedXXXX", store.wayLink(walk)?.wayId)
        val after = File(dir, "links").listFiles()!!.associate { it.name to (it.readBytes().toList() to it.lastModified()) }
        assertEquals("no link file rewritten", before, after)
    }

    // P2 A-1: a stage whose walk still waits for its finalize has no link yet, and must keep the
    // way.json that link will name.
    @Test
    fun `retire many keeps a walked stage and a stage a live session walks, and takes the rest whole`() {
        listOf(0, 1, 2).forEach { store.save(stageWay(index = it)) }
        val walked = stageWay(index = 0).id
        val live = stageWay(index = 1).id
        val unwalked = stageWay(index = 2).id
        val walk = UUID.randomUUID().toString()
        store.link(walk, walked, arrival = null)
        store.setReply(walked, originN = -1, relativePath = "recordings/$walk/reflection.wav")
        val deletionsBefore = store.deletions.value

        store.retireMany(listOf(walked, live, unwalked), liveSessionWayIds = setOf(live))

        assertNotNull(store.load(walked))
        assertEquals(mapOf(-1 to "recordings/$walk/reflection.wav"), store.replies(walked))
        assertEquals(walked, store.wayId(walk))
        assertNotNull("a pending finalize's stage stays", store.load(live))
        assertEquals(setOf("way.json", "accepted.json"), File(dir, live).list()!!.toSet())
        assertFalse(File(dir, unwalked).exists())
        assertEquals("one folder went", deletionsBefore + 1, store.deletions.value)
    }

    @Test
    fun `retiring an id with no folder takes nothing and counts nothing`() {
        val deletionsBefore = store.deletions.value

        store.retireMany(listOf(stageWay(index = 7).id), liveSessionWayIds = emptySet())

        assertEquals(deletionsBefore, store.deletions.value)
        assertFalse(dir.exists())
    }

    @Test
    fun `list never decodes a stage Way, while the stage listing counts every stage folder with a way json`() {
        val decoded = mutableListOf<String>()
        val spied = WayStore({ dir }, Clock { clockMillis }, decodeWay = { text -> decoded += text; WayJson.decode(text) })
        spied.save(way("share:aaaaaaaaaa"))
        spied.save(stageWay(index = 0))
        File(dir, "pilgrimage:camino-frances:1").mkdirs()
        File(dir, "pilgrimage:camino-frances:1/way.json").writeText("""{"id":""")
        File(dir, "pilgrimage:camino-frances:2").mkdirs()

        assertEquals(listOf("share:aaaaaaaaaa"), spied.list().map { it.id })

        assertEquals("only the share was decoded", 1, decoded.size)
        assertFalse(decoded.single().contains("pilgrimage:"))
        assertEquals(
            "an undecodable stage counts here alone (P2 A-11); a folder with no way.json doesn't",
            setOf("pilgrimage:camino-frances:0", "pilgrimage:camino-frances:1"),
            spied.stageWayIds().toSet(),
        )
        assertEquals("listing stages decodes nothing", 1, decoded.size)
    }

    // P2 C-14, matched as shipped (pilgrim-ios #120 item 6): every route's stages count.
    @Test
    fun `the stage listing spans every route, a replaced route's kept walked stage included`() {
        store.save(stageWay("camino-frances", 0))
        store.save(stageWay("camino-frances", 1))
        store.save(stageWay("camino-norte", 0))
        store.save(way("share:aaaaaaaaaa"))
        store.save(ownWay())

        assertEquals(
            setOf("pilgrimage:camino-frances:0", "pilgrimage:camino-frances:1", "pilgrimage:camino-norte:0"),
            store.stageWayIds().toSet(),
        )
    }

    @Test
    fun `the temp sweep reaches the pilgrimage tree at the usual cutoff and spares the ledger's lock`() {
        val cutoff = clockMillis - HonorFinalizer.STAGING_GRACE_MILLIS
        store.writePilgrimageFile(store.ledgerFile("camino-frances")!!, "{}".toByteArray())
        val route = File(dir, "pilgrimage/camino-frances")
        val lock = store.ledgerLockFile("camino-frances")!!.apply { writeText("") }
        val staleLedger = File(route, ".ledger.json.${UUID.randomUUID()}.tmp").apply { writeText("{") }
        val staleRoute = File(route, ".route.json.${UUID.randomUUID()}.tmp").apply { writeText("{") }
        val staleMarker = File(dir, "pilgrimage/.replacing.txt.${UUID.randomUUID()}.tmp").apply { writeText("x") }
        val youngLedger = File(route, ".ledger.json.${UUID.randomUUID()}.tmp").apply { writeText("{") }
        listOf(staleLedger, staleRoute, staleMarker, lock, store.ledgerFile("camino-frances")!!)
            .forEach { it.setLastModified(cutoff - 1) }
        youngLedger.setLastModified(cutoff + 1)

        val swept = store.sweepTempFiles(olderThanMillis = cutoff)

        assertEquals(3, swept)
        assertFalse(staleLedger.exists())
        assertFalse(staleRoute.exists())
        assertFalse(staleMarker.exists())
        assertTrue("a write maybe in flight", youngLedger.exists())
        assertTrue("the lock is no temp", lock.exists())
        assertTrue(store.ledgerFile("camino-frances")!!.exists())
    }

    // ---- where the store lives ----

    @Test
    fun `the store's root sits under noBackupFilesDir`() {
        val context = ApplicationProvider.getApplicationContext<Application>()

        val provided = WayStoreModule.provideWayStore(context, Clock.System)

        assertEquals(File(context.noBackupFilesDir, "Ways"), provided.baseDirectory)
    }

    // ---- durability ----

    @Test
    fun `every committed write fsyncs the folder that holds it, so the rename survives a power loss`() {
        val synced = mutableListOf<File>()
        val syncing = WayStore({ dir }, Clock { clockMillis }, syncDirectory = { synced += it; true })

        syncing.link(WALK, OWN_ID, WayArrival(1.0, 2.0))
        syncing.save(way(OWN_ID))

        assertEquals(File(dir, "links"), synced.first())
        assertTrue(File(dir, OWN_ID) in synced)
    }

    @Test
    fun `the platform folder fsync is best effort and never throws`() {
        fsyncDirectoryBestEffort(folder.root)
        fsyncDirectoryBestEffort(File(folder.root, "missing"))
    }

    @Test
    fun `staging folders are listed whether or not their Way finished writing`() {
        store.stage(WALK, way(OWN_ID))
        val half = File(dir, "staging/0e8d6f8a-0000-4000-8000-000000000000").apply { mkdirs() }
        File(half, ".way.json.tmp").writeText("{")

        val folders = store.listStagingFolders().associateBy { it.walkUuid }

        assertTrue(folders.getValue(WALK).complete)
        assertFalse(folders.getValue(half.name).complete)
        assertEquals(listOf(WALK), store.listStaged().map { it.walkUuid })
    }

    @Test
    fun `building the store touches no file`() {
        var resolved = false
        val lazy = WayStore({ resolved = true; dir })

        assertFalse(resolved)
        lazy.list()
        assertTrue(resolved)
    }

    private companion object {
        const val SOURCE_WALK = "0e8d6f8a-5b1c-4f1e-9a53-2f1d8c7b6a50"
        const val OWN_ID = "walk:$SOURCE_WALK"
        const val WALK = "7b1a2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d"

        /** How long a delete that should be waiting is given to finish anyway: it never may. */
        const val RACE_WAIT_MILLIS = 300L
        const val JOIN_BUDGET_MILLIS = 30_000L
    }
}
