// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.data.pilgrim.builder

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayInputStream
import java.io.File
import java.util.UUID
import java.util.zip.ZipFile
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.core.threads.FakeThreadsPreferencesRepository
import org.walktalkmeditate.pilgrim.core.threads.TranscriptContextStore
import org.walktalkmeditate.pilgrim.data.PilgrimDatabase
import org.walktalkmeditate.pilgrim.data.WalkRepository
import org.walktalkmeditate.pilgrim.data.entity.RouteDataSample
import org.walktalkmeditate.pilgrim.data.entity.SealNumbers
import org.walktalkmeditate.pilgrim.data.entity.VoiceRecording
import org.walktalkmeditate.pilgrim.data.entity.Walk
import org.walktalkmeditate.pilgrim.data.entity.WalkEvent
import org.walktalkmeditate.pilgrim.data.entity.WalkPhoto
import org.walktalkmeditate.pilgrim.data.pilgrim.FakeArchivedWalkRegistry
import org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimArchivedWalk
import org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimManifest
import org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimWalk
import org.walktalkmeditate.pilgrim.data.practice.FakePracticePreferencesRepository
import org.walktalkmeditate.pilgrim.data.units.FakeUnitsPreferencesRepository
import org.walktalkmeditate.pilgrim.data.walk.WalkMetricsCache
import org.walktalkmeditate.pilgrim.di.PilgrimJsonModule
import org.walktalkmeditate.pilgrim.domain.WalkEventType

/** What a backup brings back: to a new phone, and to the phone it was made on. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BackupRoundTripTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val json: Json = PilgrimJsonModule.providePilgrimJson()
    private val phones = mutableListOf<Phone>()

    @After fun tearDown() {
        phones.forEach { it.db.close() }
        File(context.cacheDir, "pilgrim_export").deleteRecursively()
        File(context.filesDir, "transcript_contexts").deleteRecursively()
    }

    // ---- Archived walks ----

    @Test
    fun `an archived walk this phone never had is there with what is left of it`() = runBlocking {
        val phone = Phone()

        val summary = phone.import(archived = listOf(RELEASED))

        val walk = phone.db.walkDao().getByUuid(RELEASED.id)!!
        assertEquals(1, summary.archived)
        assertEquals(1_000_500L to 4_600_250L, walk.startTimestamp to walk.endTimestamp)
        assertEquals(4_321.5, walk.distanceMeters!!, 0.0)
        assertEquals(600L, walk.meditationSeconds)
        assertEquals(5_400, walk.steps)
        assertEquals(SealNumbers(distance = 4_321.5, active = 3_000.0, meditate = 600.75, talk = 120.0), walk.sealNumbers)
        assertTrue(phone.registry.isArchived(RELEASED.id))
    }

    @Test
    fun `importing the same archived walk twice keeps one`() = runBlocking {
        val phone = Phone()

        phone.import(archived = listOf(RELEASED))
        phone.import(archived = listOf(RELEASED))

        val walk = phone.db.walkDao().getAll().single()
        assertEquals(4_321.5, walk.distanceMeters!!, 0.0)
        assertEquals(3_000.0, walk.sealNumbers!!.active, 0.0)
    }

    @Test
    fun `an archived walk that ends before it starts, with impossible numbers, still imports`() = runBlocking {
        val phone = Phone()

        phone.import(
            archived = listOf(
                RELEASED.copy(endDate = 10.0, stats = RELEASED.stats.copy(distance = -5.0, meditateDuration = -1.0)),
            ),
        )

        val walk = phone.db.walkDao().getByUuid(RELEASED.id)!!
        assertEquals(walk.startTimestamp, walk.endTimestamp)
        assertEquals(0.0, walk.distanceMeters!!, 0.0)
        assertEquals(0L, walk.meditationSeconds)
        assertNull(walk.sealNumbers)
    }

    @Test
    fun `archiving a walk that is here keeps its walking and talking time`() = runBlocking {
        val phone = Phone()
        val walkId = phone.walk(LOCAL)
        phone.db.walkEventDao().insert(WalkEvent(walkId = walkId, timestamp = 1_100_000L, eventType = WalkEventType.PAUSED))
        phone.db.walkEventDao().insert(WalkEvent(walkId = walkId, timestamp = 1_200_000L, eventType = WalkEventType.RESUMED))
        phone.recording(walkId, start = 1_010_000L, end = 1_070_000L, path = "recordings/$LOCAL/a.wav")

        phone.import(archived = listOf(RELEASED.copy(id = LOCAL)))

        val numbers = phone.db.walkDao().getById(walkId)!!.sealNumbers!!
        assertEquals(500.0 to 60.0, numbers.active to numbers.talk)
        assertEquals(emptyList<Any>(), phone.db.voiceRecordingDao().getForWalk(walkId))
    }

    @Test
    fun `a backup lists an archived walk as archived, and not as a walk`() = runBlocking {
        val phone = Phone()
        phone.import(archived = listOf(RELEASED))
        phone.walk(LOCAL)

        ZipFile(phone.export()).use { zip ->
            val manifest = json.decodeFromString(
                PilgrimManifest.serializer(),
                zip.getInputStream(zip.getEntry("manifest.json")).readBytes().decodeToString(),
            )
            assertEquals(listOf(RELEASED), manifest.archived)
            assertEquals(1, manifest.walkCount)
            assertEquals(listOf("walks/$LOCAL.json"), zip.entries().toList().map { it.name }.filter { it.startsWith("walks/") })
        }
    }

    @Test
    fun `a backup without archived walks is a fresh one`() = runBlocking {
        val phone = Phone()
        phone.walk(LOCAL)

        ZipFile(phone.export()).use { zip ->
            val manifest = zip.getInputStream(zip.getEntry("manifest.json")).readBytes().decodeToString()
            assertFalse(manifest.contains("archived"))
        }
    }

    @Test
    fun `an archived walk goes from phone to phone unchanged`() = runBlocking {
        val first = Phone()
        first.import(archived = listOf(RELEASED))
        first.walk(LOCAL)
        val second = Phone()

        second.import(first.export())

        assertEquals(
            first.db.walkDao().getByUuid(RELEASED.id)!!.copy(id = 0),
            second.db.walkDao().getByUuid(RELEASED.id)!!.copy(id = 0),
        )
        assertEquals(first.registry.snapshot(), second.registry.snapshot())
    }

    @Test
    fun `an older file does not bring back what was archived here`() = runBlocking {
        val phone = Phone()
        phone.walk(LOCAL)
        phone.import(archived = listOf(RELEASED))
        val older = phone.export()
        phone.import(archived = listOf(RELEASED.copy(id = LOCAL)))

        val summary = phone.import(older)

        assertEquals(0, summary.replaced)
        val walk = phone.db.walkDao().getByUuid(LOCAL)!!
        assertEquals(emptyList<Any>(), phone.db.routeDataSampleDao().getForWalk(walk.id))
    }

    // ---- Whole walks ----

    @Test
    fun `a walk's steps go from phone to phone`() = runBlocking {
        val first = Phone()
        val walkId = first.walk(LOCAL)
        first.db.walkDao().update(first.db.walkDao().getById(walkId)!!.copy(steps = 812))
        val second = Phone()

        second.import(first.export())

        assertEquals(812, second.db.walkDao().getByUuid(LOCAL)!!.steps)
    }

    // ---- What only this phone holds, when an edited file replaces a walk ----

    @Test
    fun `an edited file keeps each walk's recordings`() = runBlocking {
        val phone = Phone()
        val walkId = phone.walk(LOCAL)
        phone.recording(walkId, start = 1_010_123L, end = 1_020_000L, path = "recordings/$LOCAL/a.wav")
        phone.recording(walkId, start = 1_030_456L, end = 1_040_000L, path = "recordings/$LOCAL/b.wav")

        val summary = phone.importEdited(phone.export())

        val walk = phone.db.walkDao().getByUuid(LOCAL)!!
        assertEquals(1, summary.replaced)
        assertEquals(
            listOf("recordings/$LOCAL/a.wav", "recordings/$LOCAL/b.wav"),
            phone.db.voiceRecordingDao().getForWalk(walk.id).map { it.fileRelativePath },
        )
    }

    @Test
    fun `a recording deleted in the editor stays gone, and the others keep their own`() = runBlocking {
        val phone = Phone()
        val walkId = phone.walk(LOCAL)
        phone.recording(walkId, start = 1_010_123L, end = 1_020_000L, path = "recordings/$LOCAL/a.wav")
        phone.recording(walkId, start = 1_030_456L, end = 1_040_000L, path = "recordings/$LOCAL/b.wav")

        phone.importEdited(phone.export()) { it.copy(voiceRecordings = it.voiceRecordings.drop(1)) }

        val walk = phone.db.walkDao().getByUuid(LOCAL)!!
        assertEquals(
            listOf("recordings/$LOCAL/b.wav"),
            phone.db.voiceRecordingDao().getForWalk(walk.id).map { it.fileRelativePath },
        )
    }

    @Test
    fun `an edited file made without photos leaves the pinned photos alone`() = runBlocking {
        val phone = Phone()
        val walkId = phone.walk(LOCAL)
        phone.db.walkPhotoDao().insertAll(
            listOf(WalkPhoto(walkId = walkId, photoUri = "content://media/1", pinnedAt = 5L, takenAt = 1_050_000L)),
        )

        phone.importEdited(phone.export())

        val walk = phone.db.walkDao().getByUuid(LOCAL)!!
        assertEquals(listOf("content://media/1"), phone.db.walkPhotoDao().getForWalk(walk.id).map { it.photoUri })
    }

    @Test
    fun `photos deleted in the editor stay gone`() = runBlocking {
        val phone = Phone()
        val walkId = phone.walk(LOCAL)
        phone.db.walkPhotoDao().insertAll(
            listOf(WalkPhoto(walkId = walkId, photoUri = "content://media/1", pinnedAt = 5L, takenAt = 1_050_000L)),
        )

        phone.importEdited(phone.export()) { it.copy(photos = emptyList()) }

        val walk = phone.db.walkDao().getByUuid(LOCAL)!!
        assertEquals(emptyList<Any>(), phone.db.walkPhotoDao().getForWalk(walk.id))
    }

    private inner class Phone {
        val db = Room.inMemoryDatabaseBuilder(context, PilgrimDatabase::class.java).allowMainThreadQueries().build()
        val registry = FakeArchivedWalkRegistry()
        private val repository = WalkRepository(
            database = db,
            walkDao = db.walkDao(),
            routeDao = db.routeDataSampleDao(),
            altitudeDao = db.altitudeSampleDao(),
            walkEventDao = db.walkEventDao(),
            activityIntervalDao = db.activityIntervalDao(),
            waypointDao = db.waypointDao(),
            voiceRecordingDao = db.voiceRecordingDao(),
            walkPhotoDao = db.walkPhotoDao(),
        )
        private val importer = PilgrimPackageImporter(
            db, json, context, registry, TranscriptContextStore(context, json), FakeThreadsPreferencesRepository(),
            WalkMetricsCache(repository, db.walkDao(), db.walkEventDao()), repository,
        )
        private val builder = PilgrimPackageBuilder(
            walkRepository = repository,
            walkPhotoDao = db.walkPhotoDao(),
            practicePreferences = FakePracticePreferencesRepository(),
            unitsPreferences = FakeUnitsPreferencesRepository(),
            photoEmbedder = AndroidPilgrimPhotoEmbedder(context),
            archivedRegistry = registry,
            json = json,
            context = context,
        )

        init {
            phones += this
        }

        /** Ten minutes, with a route. */
        suspend fun walk(uuid: String): Long {
            val id = db.walkDao().insert(Walk(uuid = uuid, startTimestamp = 1_000_000L, endTimestamp = 1_600_000L))
            db.routeDataSampleDao().insertAll(
                List(4) { RouteDataSample(walkId = id, timestamp = 1_000_000L + it * 60_000L, latitude = 42.88, longitude = -8.545 + it * 0.001) },
            )
            return id
        }

        suspend fun recording(walkId: Long, start: Long, end: Long, path: String) {
            db.voiceRecordingDao().insert(
                VoiceRecording(walkId = walkId, startTimestamp = start, endTimestamp = end, durationMillis = end - start, fileRelativePath = path),
            )
        }

        suspend fun export(): File = builder.build(includePhotos = false).file

        suspend fun import(file: File) = importer.import(open(file.readBytes()))

        suspend fun import(archived: List<PilgrimArchivedWalk>) =
            importer.import(open(PackageBytes.of(json, archived = archived)))

        suspend fun importEdited(file: File, edit: (PilgrimWalk) -> PilgrimWalk = { it }) =
            importer.import(open(PackageBytes.edited(json, file, edit)))

        private fun open(bytes: ByteArray): Uri {
            val uri = Uri.parse("content://test/${UUID.randomUUID()}")
            shadowOf(context.contentResolver).registerInputStream(uri, ByteArrayInputStream(bytes))
            return uri
        }
    }

    private companion object {
        val LOCAL: String = UUID.randomUUID().toString()
        val RELEASED = PilgrimArchivedWalk(
            id = UUID.randomUUID().toString(),
            startDate = 1_000.5,
            endDate = 4_600.25,
            archivedAt = 1_700_000_000.0,
            stats = PilgrimArchivedWalk.Stats(
                distance = 4_321.5,
                activeDuration = 3_000.0,
                talkDuration = 120.0,
                meditateDuration = 600.75,
                steps = 5_400,
            ),
        )
    }
}
