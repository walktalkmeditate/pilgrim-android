// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.data.pilgrim.builder

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.walktalkmeditate.pilgrim.core.emaki.EmakiOwner
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPainter
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPhotos
import org.walktalkmeditate.pilgrim.core.emaki.EmakiReader
import org.walktalkmeditate.pilgrim.core.emaki.EmakiSampleShelf
import org.walktalkmeditate.pilgrim.core.emaki.EmakiShelf
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudio
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalks
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWishes
import org.walktalkmeditate.pilgrim.core.emaki.cells
import org.walktalkmeditate.pilgrim.core.emaki.samplePainting
import org.walktalkmeditate.pilgrim.core.threads.FakeThreadsPreferencesRepository
import org.walktalkmeditate.pilgrim.core.threads.TranscriptContextStore
import org.walktalkmeditate.pilgrim.data.PilgrimDatabase
import org.walktalkmeditate.pilgrim.data.WalkRepository
import org.walktalkmeditate.pilgrim.data.entity.RouteDataSample
import org.walktalkmeditate.pilgrim.data.entity.SealNumbers
import org.walktalkmeditate.pilgrim.data.entity.Walk
import org.walktalkmeditate.pilgrim.data.entity.WalkEvent
import org.walktalkmeditate.pilgrim.data.entity.WalkPhoto
import org.walktalkmeditate.pilgrim.data.honor.HonorFinishKind
import org.walktalkmeditate.pilgrim.data.honor.HonorSessionEntity
import org.walktalkmeditate.pilgrim.data.honor.HonorSourceKind
import org.walktalkmeditate.pilgrim.data.honor.HonorWalkState
import org.walktalkmeditate.pilgrim.data.honor.WayLink
import org.walktalkmeditate.pilgrim.data.honor.WayStore
import org.walktalkmeditate.pilgrim.data.honor.pilgrimage.PilgrimageLedgerStore
import org.walktalkmeditate.pilgrim.data.pilgrim.ArchivedWalkRegistry
import org.walktalkmeditate.pilgrim.data.pilgrim.FakeArchivedWalkRegistry
import org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimActivity
import org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimArchivedWalk
import org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimManifest
import org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimModification
import org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimPhoto
import org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimPreferences
import org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimSchema
import org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimVoiceRecording
import org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimWalk
import org.walktalkmeditate.pilgrim.data.walk.WalkDistanceCalculator
import org.walktalkmeditate.pilgrim.data.walk.WalkMetricsBackfillCoordinator
import org.walktalkmeditate.pilgrim.data.walk.WalkMetricsCache
import org.walktalkmeditate.pilgrim.data.walk.WalkMetricsCaching
import org.walktalkmeditate.pilgrim.data.walk.deriveActivityIntervals
import org.walktalkmeditate.pilgrim.domain.ActivityType
import org.walktalkmeditate.pilgrim.domain.Clock
import org.walktalkmeditate.pilgrim.domain.WalkEventType
import org.walktalkmeditate.pilgrim.ui.settings.data.WalksSource
import org.walktalkmeditate.pilgrim.walk.honor.HonorFinalizer

/**
 * AF28 (iOS PR #45) + the import data-loss fix.
 *
 * `decodeWalkFiles` tests cover the decode-skip counting in isolation.
 * The `import()` integration tests build a real `.pilgrim` archive against
 * an in-memory Room DB to cover the two harder paths the review surfaced:
 *  - a walk that decodes but fails to insert is COUNTED (not silently
 *    dropped) — AF28 insert-path honesty.
 *  - a failed tended re-insert PRESERVES the user's original walk instead
 *    of deleting it and reporting success — the data-loss fix.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PilgrimPackageImporterTest {

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val tempDir: File = Files.createTempDirectory("importer-decode-test").toFile()

    private lateinit var context: Context
    private lateinit var db: PilgrimDatabase
    private lateinit var importer: PilgrimPackageImporter
    private lateinit var threadsStore: TranscriptContextStore
    private lateinit var threadsPreferences: FakeThreadsPreferencesRepository

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, PilgrimDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        File(context.filesDir, "transcript_contexts").deleteRecursively()
        threadsStore = TranscriptContextStore(context, json)
        threadsPreferences = FakeThreadsPreferencesRepository()
        importer = PilgrimPackageImporter(
            db,
            json,
            context,
            FakeArchivedWalkRegistry(),
            threadsStore,
            threadsPreferences,
            WalkMetricsCache(repository(), db.walkDao(), db.walkEventDao()),
            repository(),
        )
    }

    @After fun tearDown() {
        db.close()
        tempDir.deleteRecursively()
        File(context.filesDir, "transcript_contexts").deleteRecursively()
    }

    // ---- decodeWalkFiles unit coverage (no archive / no DB) ----

    @Test
    fun `decodeWalkFiles counts undecodable files as skipped`() {
        val good = File(tempDir, "good.json").apply { writeText(json.encodeToString(goodWalk())) }
        val bad = File(tempDir, "bad.json").apply { writeText("{ not valid pilgrim json") }

        val result = decodeWalkFiles(listOf(good, bad), json)

        assertEquals("only the good walk decodes", 1, result.walks.size)
        assertEquals("the corrupt file is counted, not silently dropped", 1, result.decodeFailures)
    }

    @Test
    fun `decodeWalkFiles reports zero failures when every file decodes`() {
        val a = File(tempDir, "a.json").apply { writeText(json.encodeToString(goodWalk())) }
        val b = File(tempDir, "b.json").apply { writeText(json.encodeToString(goodWalk())) }

        val result = decodeWalkFiles(listOf(a, b), json)

        assertEquals(2, result.walks.size)
        assertEquals(0, result.decodeFailures)
    }

    // ---- import() integration coverage ----

    @Test
    fun `import lands good walks with zero skipped`() = runBlocking {
        val a = UUID.randomUUID().toString()
        val b = UUID.randomUUID().toString()
        val uri = buildArchive(
            tended = false,
            walks = mapOf(
                "a.json" to json.encodeToString(goodWalk(uuid = a)),
                "b.json" to json.encodeToString(goodWalk(uuid = b)),
            ),
        )

        val summary = importer.import(uri)

        assertEquals(2, summary.added)
        assertEquals(0, summary.skipped)
        assertNotNull(db.walkDao().getByUuid(a))
        assertNotNull(db.walkDao().getByUuid(b))
    }

    @Test
    fun `import counts an undecodable file as skipped and lands the good walk`() = runBlocking {
        val good = UUID.randomUUID().toString()
        val uri = buildArchive(
            tended = false,
            walks = mapOf(
                "good.json" to json.encodeToString(goodWalk(uuid = good)),
                "bad.json" to "{ truncated",
            ),
        )

        val summary = importer.import(uri)

        assertEquals(1, summary.added)
        assertEquals(1, summary.skipped)
        assertNotNull("the decodable walk must land", db.walkDao().getByUuid(good))
    }

    // THE P0 regression test: a walk that fails to insert must NOT roll back
    // the walks that already imported in the same archive. With one batch
    // transaction (framework SQLite has no per-walk savepoint) the bad walk
    // dooms the whole batch and the good walk silently vanishes while still
    // being reported as `added` — verified to fail before the per-walk-
    // transaction fix. This asserts DB CONTENT, not just the summary count.
    @Test
    fun `a failed walk does not roll back its successfully-imported siblings`() = runBlocking {
        val goodUuid = UUID.randomUUID().toString()
        val badUuid = UUID.randomUUID().toString()
        val uri = buildArchive(
            tended = false,
            walks = mapOf(
                "good.json" to json.encodeToString(goodWalk(uuid = goodUuid, intention = "keep")),
                "bad.json" to json.encodeToString(walkWithBadVoiceRecording(badUuid)),
            ),
        )

        val summary = importer.import(uri)

        assertEquals(1, summary.added)
        assertEquals("the bad walk is counted, not silently dropped", 1, summary.skipped)
        val survivor = db.walkDao().getByUuid(goodUuid)
        assertNotNull("the good walk must survive the sibling's failure", survivor)
        assertEquals("keep", survivor!!.intention)
        assertNull("the bad walk must not have landed", db.walkDao().getByUuid(badUuid))
    }

    // A child-entity failure AFTER the walk row is inserted must roll the
    // walk row back too — no orphan walk. The bad photo (keptAt→pinnedAt=0)
    // trips WalkPhoto's `require(pinnedAt > 0)` inside insertChildEntities,
    // which runs after walkDao.insert returned a real id.
    @Test
    fun `a child failure after the walk row insert leaves no orphan walk`() = runBlocking {
        val uuid = UUID.randomUUID().toString()
        val uri = buildArchive(
            tended = false,
            walks = mapOf("walk.json" to json.encodeToString(walkWithBadPhoto(uuid))),
        )

        val summary = importer.import(uri)

        assertEquals(0, summary.added)
        assertEquals(1, summary.skipped)
        assertNull("the walk row must roll back when a child insert fails", db.walkDao().getByUuid(uuid))
    }

    // A uuid repeated within one archive is handled once (benign skip), not
    // double-processed. Exactly one row, and the first occurrence wins.
    @Test
    fun `an in-archive duplicate uuid is imported once`() = runBlocking {
        val uuid = UUID.randomUUID().toString()
        val uri = buildArchive(
            tended = false,
            walks = mapOf(
                "first.json" to json.encodeToString(goodWalk(uuid = uuid, intention = "first")),
                "second.json" to json.encodeToString(goodWalk(uuid = uuid, intention = "second")),
            ),
        )

        val summary = importer.import(uri)

        assertEquals(1, summary.added)
        assertEquals(0, summary.skipped)
        assertEquals(1, db.walkDao().getAllUuids().count { it == uuid })
        assertEquals("first occurrence wins", "first", db.walkDao().getByUuid(uuid)!!.intention)
    }

    // Re-importing a walk already in the DB via a NON-tended archive is a
    // silent idempotent skip — not counted as added or skipped.
    @Test
    fun `re-importing an existing walk non-tended is a silent skip`() = runBlocking {
        val uuid = UUID.randomUUID().toString()
        db.walkDao().insert(
            Walk(uuid = uuid, startTimestamp = 1_000L, endTimestamp = 100_000L, intention = "original"),
        )

        val uri = buildArchive(
            tended = false,
            walks = mapOf("walk.json" to json.encodeToString(goodWalk(uuid = uuid, intention = "edited"))),
        )

        val summary = importer.import(uri)

        assertEquals(0, summary.added)
        assertEquals(0, summary.replaced)
        assertEquals(0, summary.skipped)
        assertEquals("non-tended import must not overwrite", "original", db.walkDao().getByUuid(uuid)!!.intention)
    }

    @Test
    fun `importing an iPhone's file again gives its walks their seal numbers and changes nothing else`() = runBlocking {
        val uuid = UUID.randomUUID().toString()
        val before = Walk(uuid = uuid, startTimestamp = 1_000L, endTimestamp = 100_000L, intention = "original")
        val id = db.walkDao().insert(before)

        val summary = importer.import(archiveOf(iphoneWalk(uuid)))

        assertEquals(listOf(0, 0, 0), listOf(summary.added, summary.replaced, summary.skipped))
        assertEquals(before.copy(id = id, sealNumbers = IPHONE_NUMBERS), db.walkDao().getByUuid(uuid))
    }

    @Test
    fun `importing an iPhone's file again keeps the seal numbers a walk already has`() = runBlocking {
        val uuid = UUID.randomUUID().toString()
        val own = SealNumbers(distance = 1.0, active = 2.0, meditate = 0.0, talk = 0.0)
        db.walkDao().insert(Walk(uuid = uuid, startTimestamp = 1_000L, endTimestamp = 100_000L, sealNumbers = own))

        importer.import(archiveOf(iphoneWalk(uuid)))

        assertEquals(own, db.walkDao().getByUuid(uuid)!!.sealNumbers)
    }

    @Test
    fun `importing an Android file again leaves a walk recorded here to its own rows`() = runBlocking {
        val uuid = UUID.randomUUID().toString()
        db.walkDao().insert(Walk(uuid = uuid, startTimestamp = 1_700_000_000_123L, endTimestamp = 1_700_000_900_457L))
        val fromAndroid = goodWalk(uuid).copy(
            startDate = Instant.ofEpochMilli(1_700_000_000_123L), endDate = Instant.ofEpochMilli(1_700_000_900_457L),
        )

        importer.import(archiveOf(fromAndroid))

        assertNull(db.walkDao().getByUuid(uuid)!!.sealNumbers)
    }

    @Test
    fun `a walk imported for the first time has its seal numbers`() = runBlocking {
        val uuid = UUID.randomUUID().toString()

        importer.import(archiveOf(iphoneWalk(uuid)))

        assertEquals(IPHONE_NUMBERS, db.walkDao().getByUuid(uuid)!!.sealNumbers)
    }

    private fun archiveOf(walk: PilgrimWalk) =
        buildArchive(tended = false, walks = mapOf("walk.json" to json.encodeToString(walk)))

    /** An iPhone's times are finer than a millisecond. */
    private fun iphoneWalk(uuid: String) = goodWalk(uuid, intention = "edited").let {
        it.copy(
            startDate = Instant.ofEpochSecond(1, 234_567_000),
            endDate = Instant.ofEpochSecond(100, 765_432_000),
            stats = it.stats.copy(
                distance = IPHONE_NUMBERS.distance, activeDuration = IPHONE_NUMBERS.active,
                meditateDuration = IPHONE_NUMBERS.meditate, talkDuration = IPHONE_NUMBERS.talk,
            ),
        )
    }

    // Happy-path tended replace: a SUCCESSFUL tended re-import replaces the
    // existing walk in place (exactly one row, edited content).
    @Test
    fun `successful tended re-import replaces the existing walk`() = runBlocking {
        val uuid = UUID.randomUUID().toString()
        db.walkDao().insert(
            Walk(uuid = uuid, startTimestamp = 1_000L, endTimestamp = 100_000L, intention = "original"),
        )

        val uri = buildArchive(
            tended = true,
            walks = mapOf("walk.json" to json.encodeToString(goodWalk(uuid = uuid, intention = "edited"))),
        )

        val summary = importer.import(uri)

        assertEquals(1, summary.replaced)
        assertEquals(0, summary.added)
        assertEquals(0, summary.skipped)
        assertEquals("edited", db.walkDao().getByUuid(uuid)!!.intention)
        assertEquals("replace must leave exactly one row", 1, db.walkDao().getAllUuids().count { it == uuid })
    }

    // The data-loss fix: a tended re-import whose new payload fails to
    // insert must NOT delete the user's existing walk.
    @Test
    fun `failed tended re-insert preserves the original walk`() = runBlocking {
        val uuid = UUID.randomUUID().toString()
        // Seed the user's existing walk.
        db.walkDao().insert(
            Walk(uuid = uuid, startTimestamp = 1_000L, endTimestamp = 100_000L, intention = "original"),
        )

        // Tended archive re-importing the same uuid, but with a voice
        // recording whose endDate < startDate — convertToImport builds a
        // VoiceRecording that throws on its endTimestamp >= startTimestamp
        // invariant, failing the re-insert.
        val uri = buildArchive(
            tended = true,
            walks = mapOf("walk.json" to json.encodeToString(walkWithBadVoiceRecording(uuid))),
        )

        val summary = importer.import(uri)

        assertEquals("the bad re-insert is reported, not silently succeeded", 0, summary.replaced)
        assertEquals(1, summary.skipped)
        val survivor = db.walkDao().getByUuid(uuid)
        assertNotNull("the original walk must survive a failed tended re-insert", survivor)
        assertEquals("original", survivor!!.intention)
    }

    // ---- #223: package sittings land as walk_events ----

    @Test
    fun `imported meditation activities become events that derive the same sittings`() = runBlocking {
        val uuid = UUID.randomUUID().toString()
        val uri = buildArchive(
            tended = false,
            walks = mapOf("walk.json" to json.encodeToString(walkWithActivities(uuid, statsMeditateSeconds = 999.0))),
        )

        val summary = importer.import(uri)

        assertEquals(1, summary.added)
        val walk = db.walkDao().getByUuid(uuid)!!
        val events = db.walkEventDao().getForWalk(walk.id)
        assertEquals(
            listOf(
                WalkEventType.MEDITATION_START to 10_000L,
                WalkEventType.MEDITATION_END to 40_000L,
                WalkEventType.MEDITATION_START to 60_000L,
                WalkEventType.MEDITATION_END to 90_000L,
            ),
            events.map { it.eventType to it.timestamp },
        )
        // The summary and share derive sittings exactly like this.
        assertEquals(
            listOf(10_000L to 40_000L, 60_000L to 90_000L),
            deriveActivityIntervals(events, walk.id, closeAt = walk.endTimestamp)
                .map { it.startTimestamp to it.endTimestamp },
        )
        assertEquals(
            "the iOS \"unknown\" activity stays a WALKING row; no MEDITATING row is stored",
            listOf(Triple(ActivityType.WALKING, 45_000L, 50_000L)),
            db.activityIntervalDao().getForWalk(walk.id)
                .map { Triple(it.activityType, it.startTimestamp, it.endTimestamp) },
        )
    }

    @Test
    fun `an imported walk's meditation total is recomputed from its events, not copied from stats`() = runBlocking {
        val uuid = UUID.randomUUID().toString()
        val uri = buildArchive(
            tended = false,
            walks = mapOf("walk.json" to json.encodeToString(walkWithActivities(uuid, statsMeditateSeconds = 999.0))),
        )
        importer.import(uri)
        val walk = db.walkDao().getByUuid(uuid)!!
        assertNull("left for the backfill", walk.meditationSeconds)

        WalkMetricsCache(repository(), db.walkDao(), db.walkEventDao()).computeAndPersist(walk.id)

        assertEquals(60L, db.walkDao().getById(walk.id)!!.meditationSeconds)
    }

    @Test
    fun `a package from Android 1_5_0 or earlier imports with no sittings and no invented events`() = runBlocking {
        // Native walks exported `activities: []` before #223.
        val uuid = UUID.randomUUID().toString()
        val uri = buildArchive(
            tended = false,
            walks = mapOf("walk.json" to json.encodeToString(goodWalk(uuid))),
        )

        importer.import(uri)

        val walk = db.walkDao().getByUuid(uuid)!!
        assertEquals(emptyList<Any>(), db.walkEventDao().getForWalk(walk.id))
        assertEquals(emptyList<Any>(), db.activityIntervalDao().getForWalk(walk.id))
    }

    @Test
    fun `a walk that fails to insert leaves none of its sitting events behind`() = runBlocking {
        val uuid = UUID.randomUUID().toString()
        val broken = walkWithActivities(uuid, statsMeditateSeconds = 0.0).copy(
            voiceRecordings = walkWithBadVoiceRecording(uuid).voiceRecordings,
        )
        val uri = buildArchive(tended = false, walks = mapOf("walk.json" to json.encodeToString(broken)))

        val summary = importer.import(uri)

        assertEquals(1, summary.skipped)
        assertNull(db.walkDao().getByUuid(uuid))
        assertEquals(0L, db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM walk_events").use { c ->
            c.moveToFirst()
            c.getLong(0)
        })
    }

    // ---- #238: the archive strip keeps an uncached walk's stats ----

    @Test
    fun `archiving a walk with NULL caches keeps the stats its children gave`() = runBlocking {
        val uuid = UUID.randomUUID().toString()
        val walkId = db.walkDao().insert(Walk(uuid = uuid, startTimestamp = 1_000L, endTimestamp = 3_601_000L))
        db.routeDataSampleDao().insertAll(
            listOf(
                RouteDataSample(walkId = walkId, timestamp = 2_000L, latitude = 0.0, longitude = 0.0),
                RouteDataSample(walkId = walkId, timestamp = 3_000L, latitude = 0.0, longitude = 0.001),
            ),
        )
        db.walkEventDao().insert(WalkEvent(walkId = walkId, timestamp = 601_000L, eventType = WalkEventType.MEDITATION_START))
        db.walkEventDao().insert(WalkEvent(walkId = walkId, timestamp = 1_201_000L, eventType = WalkEventType.MEDITATION_END))
        val childDistance = WalkDistanceCalculator.computeDistanceMeters(db.routeDataSampleDao().getForWalk(walkId), emptyList())
        assertTrue("the fixture's route must have a real distance", childDistance > 100.0)

        importer.import(buildArchive(tended = false, walks = emptyMap(), archived = listOf(archivedEntry(uuid))))

        assertEquals("the strip ran", emptyList<Any>(), db.routeDataSampleDao().getForWalk(walkId))
        assertEquals("the strip ran", emptyList<Any>(), db.walkEventDao().getForWalk(walkId))
        val stripped = db.walkDao().getById(walkId)!!
        assertEquals(childDistance, stripped.distanceMeters!!, 0.0)
        assertEquals(600L, stripped.meditationSeconds)

        runBackfillOnce()

        val afterBackfill = db.walkDao().getById(walkId)!!
        assertEquals(
            stripped.distanceMeters to stripped.meditationSeconds,
            afterBackfill.distanceMeters to afterBackfill.meditationSeconds,
        )
    }

    // ---- Honor: the archive strip and the tended replace keep what iOS keeps ----

    private fun honorImporter(store: WayStore): PilgrimPackageImporter {
        val repository = repository(store)
        return PilgrimPackageImporter(
            db,
            json,
            context,
            FakeArchivedWalkRegistry(),
            threadsStore,
            threadsPreferences,
            WalkMetricsCache(repository, db.walkDao(), db.walkEventDao()),
            repository,
        )
    }

    @Test
    fun `the archive strip removes the live Honor rows and staging and keeps the link and marker`() = runBlocking {
        val store = WayStore({ File(tempDir, "Ways") })
        val honor = HonorWalkState(db, store)
        val uuid = UUID.randomUUID().toString()
        val walkId = db.walkDao().insert(Walk(uuid = uuid, startTimestamp = 1_000L, endTimestamp = 3_601_000L))
        db.walkEventDao().insert(WalkEvent(walkId = walkId, timestamp = 1_000L, eventType = WalkEventType.HONOR_MODE))
        honor.seed(walkId, uuid)

        honorImporter(store).import(buildArchive(tended = false, walks = emptyMap(), archived = listOf(archivedEntry(uuid))))

        assertNotNull("the row stays", db.walkDao().getById(walkId))
        assertEquals("the strip ran", emptyList<Any>(), db.walkEventDao().getForWalk(walkId))
        honor.assertReleased(walkId, uuid)
    }

    @Test
    fun `a failure inside the archive batch keeps the walk's Honor state and staging, and archives nothing`() = runBlocking {
        val store = WayStore({ File(tempDir, "Ways") })
        val honor = HonorWalkState(db, store)
        val uuid = UUID.randomUUID().toString()
        // Still on, so no pending Honor step runs ahead of the batch and
        // the live rows are the strip's to roll back.
        val walkId = db.walkDao().insert(Walk(uuid = uuid, startTimestamp = 1_000L))
        honor.seed(walkId, uuid)
        val registry = FakeArchivedWalkRegistry()
        val failingCache = object : WalkMetricsCaching {
            override suspend fun computeAndPersist(walkId: Long) = throw java.io.IOException("disk full")
        }
        val importer = PilgrimPackageImporter(
            db, json, context, registry, threadsStore, threadsPreferences, failingCache, repository(store),
        )

        runCatching {
            importer.import(buildArchive(tended = false, walks = emptyMap(), archived = listOf(archivedEntry(uuid))))
        }

        honor.assertLive(walkId, uuid)
        assertFalse("nothing is marked archived after a rollback", registry.isArchived(uuid))
    }

    @Test
    fun `a pending clean Honor step runs before the strip, so its numbers reach the link and its Way is listed`() = runBlocking {
        val store = WayStore({ File(tempDir, "Ways") })
        val honor = HonorWalkState(db, store)
        val uuid = UUID.randomUUID().toString()
        val walkId = db.walkDao().insert(Walk(uuid = uuid, startTimestamp = 1_000L, endTimestamp = 3_601_000L))
        db.honorDao().insertSession(
            HonorSessionEntity(
                walkId = walkId,
                wayId = HonorWalkState.WAY_ID,
                sourceKind = HonorSourceKind.OWN_WALK,
                voicesEnabled = true,
                softTapEnabled = false,
                arrivalTheirSeconds = 2_400.0,
                arrivalYourSeconds = 2_100.0,
                finishKind = HonorFinishKind.CLEAN,
            ),
        )
        store.stage(uuid, honor.way())
        val repository = repository(store, HonorFinalizer(db, store, Clock { 5_000L }, Dispatchers.IO))
        val importer = PilgrimPackageImporter(
            db, json, context, FakeArchivedWalkRegistry(), threadsStore, threadsPreferences,
            WalkMetricsCache(repository, db.walkDao(), db.walkEventDao()), repository,
        )

        importer.import(buildArchive(tended = false, walks = emptyMap(), archived = listOf(archivedEntry(uuid))))

        assertEquals(WayLink(HonorWalkState.WAY_ID, 2_400.0, 2_100.0), store.wayLink(uuid))
        assertNotNull(store.load(HonorWalkState.WAY_ID))
        assertEquals(HonorFinishKind.CLEAN, db.honorDao().getMarker(uuid)!!.finishKind)
        assertNull(db.honorDao().getSession(walkId))
    }

    // Pilgrimage-stage spec P2 C-11: the importer's pre-finalize is a ledger writer, through the finalizer's locked record.
    @Test
    fun `a pending stage walk's Honor step runs before the strip, so its stage reaches the ledger first`() = runBlocking {
        val store = WayStore({ File(tempDir, "Ways") })
        val uuid = UUID.randomUUID().toString()
        val walkId = db.walkDao().insert(Walk(uuid = uuid, startTimestamp = 1_000L, endTimestamp = 3_601_000L))
        db.honorDao().insertSession(
            HonorSessionEntity(
                walkId = walkId,
                wayId = WayStore.stageWayId("camino-frances", 4),
                sourceKind = HonorSourceKind.PILGRIMAGE,
                voicesEnabled = false,
                softTapEnabled = false,
                startFrac = 0.1,
                progressFrac = 0.5,
                finishKind = HonorFinishKind.CLEAN,
                stageRouteId = "camino-frances",
                stageIndex = 4,
                stageName = "Larrasoaña to Pamplona",
                stageDistanceKm = 15.6,
            ),
        )
        val importer = importerWithFinalizer(store, HonorFinalizer(db, store, Clock { 5_000L }, Dispatchers.IO))

        importer.import(buildArchive(tended = false, walks = emptyMap(), archived = listOf(archivedEntry(uuid))))

        assertEquals(0.5, PilgrimageLedgerStore(store).load("camino-frances")!!.stages["4"]!!.stoppedAtFrac!!, 0.0)
        assertNotNull(db.honorDao().getMarker(uuid))
        assertNull(db.honorDao().getSession(walkId))
    }

    @Test
    fun `the tended replace keeps the link, marker, and staging under the new Room id`() = runBlocking {
        val store = WayStore({ File(tempDir, "Ways") })
        val honor = HonorWalkState(db, store)
        val uuid = UUID.randomUUID().toString()
        val oldId = db.walkDao().insert(
            Walk(uuid = uuid, startTimestamp = 1_000L, endTimestamp = 100_000L, intention = "original"),
        )
        honor.seed(oldId, uuid)

        val summary = honorImporter(store).import(
            buildArchive(
                tended = true,
                walks = mapOf("walk.json" to json.encodeToString(goodWalk(uuid = uuid, intention = "edited"))),
            ),
        )

        assertEquals(1, summary.replaced)
        val replaced = db.walkDao().getByUuid(uuid)!!
        assertTrue("re-inserted under a new Room id", replaced.id != oldId)
        assertEquals("edited", replaced.intention)
        honor.assertKept(uuid)
        assertNotNull("the staging is keyed by the same uuid, so it stays", store.staged(uuid))
        assertNull("the old id's live rows cascaded with the old row", db.honorDao().getSession(oldId))
    }

    /** A finished own walk whose clean Honor step is still to run, its link write blocked so it stays pending. */
    private suspend fun pendingHonorWalk(store: WayStore, uuid: String, honor: HonorWalkState): Pair<Long, File> {
        val walkId = db.walkDao().insert(
            Walk(uuid = uuid, startTimestamp = 1_000L, endTimestamp = 100_000L, intention = "original"),
        )
        db.honorDao().insertSession(
            HonorSessionEntity(
                walkId = walkId,
                wayId = HonorWalkState.WAY_ID,
                sourceKind = HonorSourceKind.OWN_WALK,
                voicesEnabled = true,
                softTapEnabled = false,
                arrivalTheirSeconds = 2_400.0,
                arrivalYourSeconds = 2_100.0,
                finishKind = HonorFinishKind.CLEAN,
            ),
        )
        store.stage(uuid, honor.way())
        val blocker = File(store.baseDirectory, "links").apply { writeText("not a folder") }
        return walkId to blocker
    }

    private fun importerWithFinalizer(store: WayStore, finalizer: HonorFinalizer): PilgrimPackageImporter {
        val repository = repository(store, finalizer)
        return PilgrimPackageImporter(
            db, json, context, FakeArchivedWalkRegistry(), threadsStore, threadsPreferences,
            WalkMetricsCache(repository, db.walkDao(), db.walkEventDao()), repository,
        )
    }

    @Test
    fun `a tended replace while the Honor step stays pending carries its session to the new row, and the retry links it`() = runBlocking {
        val store = WayStore({ File(tempDir, "Ways") })
        val honor = HonorWalkState(db, store)
        val uuid = UUID.randomUUID().toString()
        val (oldId, blocker) = pendingHonorWalk(store, uuid, honor)
        val finalizer = HonorFinalizer(db, store, Clock { 5_000L }, Dispatchers.IO)

        val summary = importerWithFinalizer(store, finalizer).import(
            buildArchive(
                tended = true,
                walks = mapOf("walk.json" to json.encodeToString(goodWalk(uuid = uuid, intention = "edited"))),
            ),
        )

        assertEquals(1, summary.replaced)
        val replaced = db.walkDao().getByUuid(uuid)!!
        assertTrue(replaced.id != oldId)
        assertEquals("edited", replaced.intention)
        assertNull("nothing linked yet", store.wayLink(uuid))
        val carried = db.honorDao().getSession(replaced.id)
        assertEquals(HonorWalkState.WAY_ID, carried?.wayId)
        assertEquals(2_400.0, carried?.arrivalTheirSeconds)
        assertNotNull("the staging the retry promotes stays", store.staged(uuid))

        blocker.delete()
        assertEquals(1, finalizer.finalizePending())
        assertEquals(WayLink(HonorWalkState.WAY_ID, 2_400.0, 2_100.0), store.wayLink(uuid))
        assertNotNull(store.load(HonorWalkState.WAY_ID))
        assertNull(db.honorDao().getSession(replaced.id))
    }

    @Test
    fun `an archive strip while the Honor step stays pending keeps its session and staging, and the retry links it`() = runBlocking {
        val store = WayStore({ File(tempDir, "Ways") })
        val honor = HonorWalkState(db, store)
        val uuid = UUID.randomUUID().toString()
        val (walkId, blocker) = pendingHonorWalk(store, uuid, honor)
        db.walkEventDao().insert(WalkEvent(walkId = walkId, timestamp = 1_000L, eventType = WalkEventType.HONOR_MODE))
        val finalizer = HonorFinalizer(db, store, Clock { 5_000L }, Dispatchers.IO)

        importerWithFinalizer(store, finalizer)
            .import(buildArchive(tended = false, walks = emptyMap(), archived = listOf(archivedEntry(uuid))))

        assertEquals("the strip ran", emptyList<Any>(), db.walkEventDao().getForWalk(walkId))
        assertNotNull("the session the retry links from stays", db.honorDao().getSession(walkId))
        assertNotNull("and the staging it promotes", store.staged(uuid))

        blocker.delete()
        assertEquals(1, finalizer.finalizePending())
        assertEquals(WayLink(HonorWalkState.WAY_ID, 2_400.0, 2_100.0), store.wayLink(uuid))
        assertNotNull(store.load(HonorWalkState.WAY_ID))
        assertNull(db.honorDao().getSession(walkId))
    }

    /** One pass of the real [WalkMetricsBackfillCoordinator] over the walks as they are now. */
    private suspend fun runBackfillOnce() = coroutineScope {
        val snapshot = object : WalksSource {
            override fun observeAllWalks(): Flow<List<Walk>> = flow { emit(db.walkDao().getAll()) }
        }
        val cache = WalkMetricsCache(repository(), db.walkDao(), db.walkEventDao())
        WalkMetricsBackfillCoordinator(snapshot, cache, this).start()
    }

    private fun archivedEntry(uuid: String) = PilgrimArchivedWalk(
        id = uuid,
        startDate = 1.0,
        endDate = 3_601.0,
        archivedAt = 1_700_000_000.0,
        stats = PilgrimArchivedWalk.Stats(
            distance = 0.0,
            activeDuration = 3_600.0,
            talkDuration = 0.0,
            meditateDuration = 0.0,
        ),
    )

    // ---- Phase 20 U5: threads clearTombstones + importGeneration hygiene ----

    // Android's .pilgrim wire format carries no recording identity
    // (PilgrimVoiceRecording has no uuid field — PilgrimPackageConverter
    // mints a fresh random VoiceRecording.uuid on import), so there is no
    // way to pre-arrange a KNOWN uuid collision with an existing
    // tombstone. This test instead spies on the store to prove the call
    // actually happens with a non-empty uuid list whenever the imported
    // archive contains voice recordings — RecordingTranscriptContextStore
    // still delegates to the real implementation, so this is not a bare
    // no-op double.
    @Test
    fun `a successful import with voice recordings clears tombstones for the minted uuids`() = runBlocking {
        val spyStore = RecordingTranscriptContextStore(context, json)
        val spyPreferences = FakeThreadsPreferencesRepository()
        val importerWithSpy = PilgrimPackageImporter(
            db,
            json,
            context,
            FakeArchivedWalkRegistry(),
            spyStore,
            spyPreferences,
            WalkMetricsCache(repository(), db.walkDao(), db.walkEventDao()),
            repository(),
        )
        val uri = buildArchive(
            tended = false,
            walks = mapOf("walk.json" to json.encodeToString(walkWithVoiceRecording(UUID.randomUUID().toString()))),
        )

        val summary = importerWithSpy.import(uri)

        assertEquals(1, summary.added)
        assertEquals(1, spyStore.clearTombstonesCalls.size)
        assertEquals(1, spyStore.clearTombstonesCalls.single().size)
    }

    @Test
    fun `a successful import bumps importGeneration exactly once, even with no voice recordings`() = runBlocking {
        val spyPreferences = FakeThreadsPreferencesRepository()
        val importerWithSpy = PilgrimPackageImporter(
            db,
            json,
            context,
            FakeArchivedWalkRegistry(),
            TranscriptContextStore(context, json),
            spyPreferences,
            WalkMetricsCache(repository(), db.walkDao(), db.walkEventDao()),
            repository(),
        )
        val before = spyPreferences.importGeneration.value
        val uri = buildArchive(
            tended = false,
            walks = mapOf("walk.json" to json.encodeToString(goodWalk())),
        )

        importerWithSpy.import(uri)

        assertEquals(before + 1, spyPreferences.importGeneration.value)
    }

    @Test
    fun `a failed import (invalid package) does not bump importGeneration`() = runBlocking {
        val spyPreferences = FakeThreadsPreferencesRepository()
        val importerWithSpy = PilgrimPackageImporter(
            db,
            json,
            context,
            FakeArchivedWalkRegistry(),
            TranscriptContextStore(context, json),
            spyPreferences,
            WalkMetricsCache(repository(), db.walkDao(), db.walkEventDao()),
            repository(),
        )
        val badUri = Uri.parse("content://test/does-not-exist-${UUID.randomUUID()}")
        shadowOf(context.contentResolver).registerInputStream(badUri, ByteArrayInputStream(ByteArray(0)))

        try {
            importerWithSpy.import(badUri)
        } catch (expected: PilgrimPackageError) {
            // expected — the point is that the generation must not bump.
        }

        assertEquals(0, spyPreferences.importGeneration.value)
    }

    private class RecordingTranscriptContextStore(context: Context, json: Json) :
        TranscriptContextStore(context, json) {
        val clearTombstonesCalls = mutableListOf<List<String>>()
        override suspend fun clearTombstones(uuids: List<String>) {
            clearTombstonesCalls += uuids
            super.clearTombstones(uuids)
        }
    }

    private fun walkWithVoiceRecording(uuid: String): PilgrimWalk =
        goodWalk(uuid).copy(
            voiceRecordings = listOf(
                PilgrimVoiceRecording(
                    startDate = Instant.ofEpochMilli(0L),
                    endDate = Instant.ofEpochMilli(5_000L),
                    duration = 5.0,
                    transcription = "a transcript",
                    isEnhanced = false,
                ),
            ),
        )

    // ---- Emaki: whatever takes a walk's shape out of the database takes its pictures too ----
    // (`UnitTests/Emaki/EmakiForgettingTests.swift:6@6b112a5`)

    private val emaki by lazy { EmakiSampleShelf(File(tempDir, "emaki")) }
    private val moon = EmakiWalks.moonOf(Instant.ofEpochMilli(1_000L))

    private suspend fun seedPaintedWalk(uuid: String): Long {
        val walkId = db.walkDao().insert(Walk(uuid = uuid, startTimestamp = 1_000L, endTimestamp = 100_000L))
        db.walkPhotoDao().insert(WalkPhoto(walkId = walkId, photoUri = "its own", pinnedAt = 1L))
        val other = db.walkDao().insert(Walk(startTimestamp = 200_000L, endTimestamp = 300_000L))
        db.walkPhotoDao().insert(WalkPhoto(walkId = other, photoUri = "another's", pinnedAt = 1L))
        val color = listOf(listOf(1.0, 2.0, 3.0))
        emaki.shelf.keep(mapOf("its own" to color, "another's" to color), edition = 0)
        for (each in listOf(moon, moon + 1)) emaki.shelf.keep(samplePainting(), each, "a", edition = 0)
        return walkId
    }

    private fun emakiImporter(archived: ArchivedWalkRegistry = FakeArchivedWalkRegistry()): PilgrimPackageImporter {
        val repository = repository(emakiShelf = emaki.shelf)
        val cache = WalkMetricsCache(repository, db.walkDao(), db.walkEventDao())
        return PilgrimPackageImporter(db, json, context, archived, threadsStore, threadsPreferences, cache, repository)
    }

    @Test
    fun `archiving a walk forgets its moon once it is marked as archived`() = runBlocking {
        val uuid = UUID.randomUUID().toString()
        seedPaintedWalk(uuid)
        emaki.shelf.keep(listOf(EmakiWalks.walk(EmakiWalks.day(3.0, 330))), edition = 0)
        var wasForgottenTooEarly = false
        var routes = -1
        val archived = object : ArchivedWalkRegistry by FakeArchivedWalkRegistry() {
            override suspend fun markArchived(uuid: String, archivedAtEpoch: Double) {
                wasForgottenTooEarly = emaki.shelf.edition != 0
                // Should the app end here, nothing may bring the route back at the next start.
                routes = emaki.shelf.routes().size
            }
        }
        emakiImporter(archived).import(buildArchive(tended = false, walks = emptyMap(), archived = listOf(archivedEntry(uuid))))
        assertEquals(listOf("${moon + 1}_a"), emaki.pictures)
        assertEquals(setOf("another's"), emaki.shelf.colors().keys)
        assertFalse(wasForgottenTooEarly)
        assertEquals(0, routes)
    }

    @Test
    fun `replacing a walk forgets its moon`() = runBlocking {
        val uuid = UUID.randomUUID().toString()
        seedPaintedWalk(uuid)
        val withoutItsPhoto = goodWalk(uuid).copy(photos = emptyList())
        emakiImporter().import(buildArchive(tended = true, walks = mapOf("w.json" to json.encodeToString(withoutItsPhoto))))
        assertEquals(listOf("${moon + 1}_a"), emaki.pictures)
        assertEquals(setOf("another's"), emaki.shelf.colors().keys)
    }

    /** The web editor sends every walk back, most of them just as they were. */
    @Test
    fun `replacing a walk that keeps its photo keeps the colors`() = runBlocking {
        val uuid = UUID.randomUUID().toString()
        seedPaintedWalk(uuid)
        val at = Instant.ofEpochMilli(2_000L)
        val photo = PilgrimPhoto("its own", capturedAt = at, capturedLat = 0.0, capturedLng = 0.0, keptAt = at, embeddedPhotoFilename = null)
        val same = goodWalk(uuid).copy(photos = listOf(photo))
        emakiImporter().import(buildArchive(tended = true, walks = mapOf("w.json" to json.encodeToString(same))))
        assertEquals(setOf("its own", "another's"), emaki.shelf.colors().keys)
    }

    @Test
    fun `a replacement that failed forgets nothing`() = runBlocking {
        val uuid = UUID.randomUUID().toString()
        seedPaintedWalk(uuid)
        emakiImporter().import(buildArchive(tended = true, walks = mapOf("w.json" to json.encodeToString(walkWithBadPhoto(uuid)))))
        assertEquals(setOf("${moon}_a", "${moon + 1}_a"), emaki.pictures.toSet())
        assertEquals(0, emaki.shelf.edition)
    }

    /** With the real reader and painter: no file that is left can still show the route. */
    @Test
    fun `after archiving no file on disk still holds the route`() = runBlocking {
        val uuid = UUID.randomUUID().toString()
        val start = EmakiWalks.day(3.0, moon = 330)
        val walkId = db.walkDao().insert(
            Walk(uuid = uuid, startTimestamp = start.toEpochMilli(), endTimestamp = start.plusSeconds(3600).toEpochMilli()),
        )
        db.routeDataSampleDao().insertAll(
            EmakiWalks.fixes(EmakiWalks.circle()).mapIndexed { index, fix ->
                RouteDataSample(
                    walkId = walkId, timestamp = start.plusSeconds(index * 10L).toEpochMilli(),
                    latitude = fix.latitude, longitude = fix.longitude,
                )
            },
        )
        val archived = FakeArchivedWalkRegistry()
        val reader = EmakiReader(
            db.walkDao(), db.routeDataSampleDao(), db.altitudeSampleDao(), db.walkEventDao(), db.voiceRecordingDao(),
            db.waypointDao(), db.walkPhotoDao(),
        )
        val studio = EmakiStudio(
            emaki.shelf,
            EmakiStudio.Sources(
                reader::walks, { archived.current().keys }, { EmakiWishes() }, { EmakiPhotos.Presence.HIDDEN }, { null },
                EmakiPainter::painting, MutableStateFlow(false),
            ),
        )
        val now = EmakiWalks.day(1.0, moon = 331)
        val before = studio.open(now)
        assertNotNull(studio.painting(checkNotNull(before.leaf(330)), before))
        val withRoute = emaki.files.filter { it.parentFile == emaki.shelf.folder }.associate { it.name to it.readBytes() }
        assertEquals("the painting, and the route itself", 2, withRoute.size)
        assertTrue("routes" in withRoute)

        emakiImporter(archived).import(buildArchive(tended = false, walks = emptyMap(), archived = listOf(archivedEntry(uuid))))
        assertEquals("only what was decided is left", listOf("ledger.json"), emaki.files.map { it.name })

        val after = studio.open(now)
        assertTrue(after.book.walks.single().isReleased)
        assertNull(after.book.walks.single().line)
        val painting = checkNotNull(studio.painting(checkNotNull(after.leaf(330)), after))
        assertTrue("its lake is gone", painting.owners.cells().none { it is EmakiOwner.Walk })
        val left = emaki.files.single { it.parentFile == emaki.shelf.folder }
        assertTrue(withRoute.values.none { it.contentEquals(left.readBytes()) })
        val ledger = File(tempDir, "emaki/ledger.json").readText()
        assertFalse("no place in it", "latitude" in ledger || "route" in ledger)
    }

    // ---- helpers ----

    /**
     * An iOS-shaped walk: two "meditation" activities (60 s in all), one
     * "unknown", and a stats total that disagrees with them.
     */
    private fun walkWithActivities(uuid: String, statsMeditateSeconds: Double): PilgrimWalk {
        val walk = goodWalk(uuid)
        return walk.copy(
            stats = walk.stats.copy(meditateDuration = statsMeditateSeconds),
            activities = listOf(
                PilgrimActivity("meditation", Instant.ofEpochMilli(10_000L), Instant.ofEpochMilli(40_000L)),
                PilgrimActivity("unknown", Instant.ofEpochMilli(45_000L), Instant.ofEpochMilli(50_000L)),
                PilgrimActivity("meditation", Instant.ofEpochMilli(60_000L), Instant.ofEpochMilli(90_000L)),
            ),
        )
    }

    private fun repository(
        wayStore: WayStore? = null,
        honorFinalizer: HonorFinalizer? = null,
        emakiShelf: EmakiShelf? = null,
    ) = WalkRepository(
        database = db,
        walkDao = db.walkDao(),
        routeDao = db.routeDataSampleDao(),
        altitudeDao = db.altitudeSampleDao(),
        walkEventDao = db.walkEventDao(),
        activityIntervalDao = db.activityIntervalDao(),
        waypointDao = db.waypointDao(),
        voiceRecordingDao = db.voiceRecordingDao(),
        walkPhotoDao = db.walkPhotoDao(),
        wayStore = wayStore,
        honorFinalizer = honorFinalizer,
        emakiShelf = emakiShelf,
    )

    private fun goodWalk(
        uuid: String = UUID.randomUUID().toString(),
        intention: String? = null,
    ): PilgrimWalk {
        val bundle = WalkExportBundle(
            walk = Walk(
                id = 1,
                uuid = uuid,
                startTimestamp = 1_000L,
                endTimestamp = 100_000L,
                intention = intention,
            ),
            routeSamples = emptyList(),
            altitudeSamples = emptyList(),
            walkEvents = emptyList(),
            activityIntervals = emptyList(),
            waypoints = emptyList(),
            voiceRecordings = emptyList(),
            walkPhotos = emptyList(),
        )
        return PilgrimPackageConverter.convert(bundle, includePhotos = false).walk
    }

    private fun walkWithBadVoiceRecording(uuid: String): PilgrimWalk =
        goodWalk(uuid).copy(
            voiceRecordings = listOf(
                PilgrimVoiceRecording(
                    startDate = Instant.ofEpochMilli(50_000L),
                    endDate = Instant.ofEpochMilli(40_000L), // end < start → invariant throws on import
                    duration = -10.0,
                    isEnhanced = false,
                ),
            ),
        )

    // keptAt → WalkPhoto.pinnedAt = 0, which trips WalkPhoto's
    // require(pinnedAt > 0) inside insertChildEntities — i.e. AFTER the walk
    // row has been inserted, exercising the orphan-walk-rollback path.
    private fun walkWithBadPhoto(uuid: String): PilgrimWalk =
        goodWalk(uuid).copy(
            photos = listOf(
                PilgrimPhoto(
                    localIdentifier = "photo-1",
                    capturedAt = Instant.ofEpochMilli(1_000L),
                    capturedLat = 0.0,
                    capturedLng = 0.0,
                    keptAt = Instant.ofEpochMilli(0L),
                ),
            ),
        )

    private fun manifestJson(walkCount: Int, tended: Boolean, archived: List<PilgrimArchivedWalk>?): String =
        json.encodeToString(
            PilgrimManifest(
                schemaVersion = PilgrimSchema.VERSION,
                exportDate = Instant.ofEpochSecond(1_700_000_000L),
                appVersion = "test",
                walkCount = walkCount,
                preferences = PilgrimPreferences(
                    distanceUnit = "km",
                    altitudeUnit = "m",
                    speedUnit = "kmh",
                    energyUnit = "kcal",
                    celestialAwareness = false,
                    zodiacSystem = "western",
                    beginWithIntention = false,
                ),
                customPromptStyles = emptyList(),
                intentions = emptyList(),
                events = emptyList(),
                archived = archived,
                modifications = if (tended) listOf(PilgrimModification(op = "edit", walkId = "x")) else null,
            ),
        )

    private fun buildArchive(
        tended: Boolean,
        walks: Map<String, String>,
        archived: List<PilgrimArchivedWalk>? = null,
    ): Uri {
        val bytes = ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos).use { zip ->
                zip.putNextEntry(ZipEntry("manifest.json"))
                zip.write(manifestJson(walkCount = walks.size, tended = tended, archived = archived).toByteArray())
                zip.closeEntry()
                walks.forEach { (name, content) ->
                    zip.putNextEntry(ZipEntry("walks/$name"))
                    zip.write(content.toByteArray())
                    zip.closeEntry()
                }
            }
            baos.toByteArray()
        }
        val uri = Uri.parse("content://test/archive-${UUID.randomUUID()}")
        shadowOf(context.contentResolver).registerInputStream(uri, ByteArrayInputStream(bytes))
        return uri
    }
}

private val IPHONE_NUMBERS =
    SealNumbers(distance = 5_432.123456789, active = 98.7654321, meditate = 12.3456789, talk = 7.0000001)
