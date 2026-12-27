// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.prompt

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.core.flags.FixedReleaseFlags
import org.walktalkmeditate.pilgrim.data.PilgrimDatabase
import org.walktalkmeditate.pilgrim.data.WalkRepository
import org.walktalkmeditate.pilgrim.data.entity.ActivityInterval
import org.walktalkmeditate.pilgrim.data.entity.AltitudeSample
import org.walktalkmeditate.pilgrim.data.entity.RouteDataSample
import org.walktalkmeditate.pilgrim.data.entity.VoiceRecording
import org.walktalkmeditate.pilgrim.data.entity.Walk
import org.walktalkmeditate.pilgrim.data.entity.WalkEvent
import org.walktalkmeditate.pilgrim.data.entity.WalkPhoto
import org.walktalkmeditate.pilgrim.data.entity.Waypoint
import org.walktalkmeditate.pilgrim.data.honor.WayStore
import org.walktalkmeditate.pilgrim.data.honor.pilgrimage.PilgrimagePackageHarness
import org.walktalkmeditate.pilgrim.data.honor.pilgrimage.PilgrimagePackageManager
import org.walktalkmeditate.pilgrim.data.honor.pilgrimage.PilgrimageWayImporter
import org.walktalkmeditate.pilgrim.data.photo.BitmapLoader
import org.walktalkmeditate.pilgrim.data.practice.FakePracticePreferencesRepository
import org.walktalkmeditate.pilgrim.data.units.FakeUnitsPreferencesRepository
import org.walktalkmeditate.pilgrim.data.units.UnitSystem
import org.walktalkmeditate.pilgrim.data.units.UnitsPreferencesRepository
import org.walktalkmeditate.pilgrim.domain.ActivityType
import org.walktalkmeditate.pilgrim.domain.WalkEventType
import org.walktalkmeditate.pilgrim.honor.honorWalkRecordsForTests
import org.walktalkmeditate.pilgrim.walk.honor.HonorHarness

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PromptsCoordinatorTest {

    private lateinit var context: Context
    private lateinit var db: PilgrimDatabase
    private lateinit var repository: WalkRepository
    private lateinit var customStyleFile: File
    private lateinit var customStyleDataStore: DataStore<Preferences>
    private lateinit var photoCacheFile: File
    private lateinit var photoCacheDataStore: DataStore<Preferences>
    private lateinit var customStyleScope: CoroutineScope
    private lateinit var customStyleStore: CustomPromptStyleStore

    private val dispatcher = UnconfinedTestDispatcher()
    private val json = Json { ignoreUnknownKeys = true }
    private val nyZone: ZoneId = ZoneId.of("America/New_York")
    private val testStartTimestamp: Long = LocalDateTime.of(2026, 5, 4, 9, 41)
        .atZone(nyZone).toInstant().toEpochMilli()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, PilgrimDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = WalkRepository(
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
        customStyleFile = File(context.cacheDir, "prompts-coord-styles-${System.nanoTime()}.preferences_pb")
        photoCacheFile = File(context.cacheDir, "prompts-coord-photo-cache-${System.nanoTime()}.preferences_pb")
        customStyleScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        customStyleDataStore = PreferenceDataStoreFactory.create(
            scope = customStyleScope,
            produceFile = { customStyleFile },
        )
        photoCacheDataStore = PreferenceDataStoreFactory.create(
            scope = customStyleScope,
            produceFile = { photoCacheFile },
        )
        customStyleStore = CustomPromptStyleStore(customStyleDataStore, json, customStyleScope)
    }

    @After
    fun tearDown() {
        customStyleScope.cancel()
        customStyleFile.delete()
        photoCacheFile.delete()
        db.close()
    }

    private fun newCoordinator(
        photoAnalyzer: PhotoContextAnalyzer = newRealAnalyzer(),
        geocoder: PromptGeocoder = StubGeocoder(),
        practicePrefs: FakePracticePreferencesRepository = FakePracticePreferencesRepository(),
        unitsPrefs: UnitsPreferencesRepository = FakeUnitsPreferencesRepository(),
        threadsDossierBuilder: org.walktalkmeditate.pilgrim.core.threads.ThreadsDossierBuilder =
            org.walktalkmeditate.pilgrim.core.threads.realThreadsDossierBuilderForTests(
                context,
                db,
                org.walktalkmeditate.pilgrim.core.threads.FakeThreadsPreferencesRepository(initialThreadsAfterWalks = false),
            ),
        mlKitLanguageIdClient: MlKitLanguageIdClient = neverDetectsLanguageClient(),
        // A FRESH instance per call (never shared/reused across tests) so
        // each test's own install state starts from that instance's own
        // `installed = false` — see `generateAll installs TranscriptNlp
        // itself...` below, which additionally resets the underlying
        // static TranscriptNlp/VaderSentiment singletons to prove this
        // isn't just riding a previous test's incidental global install.
        threadsAnalysisEnvironment: org.walktalkmeditate.pilgrim.core.threads.ThreadsAnalysisEnvironment =
            org.walktalkmeditate.pilgrim.core.threads.ThreadsAnalysisEnvironment(
                context,
                org.walktalkmeditate.pilgrim.core.threads.WordNetLexicon(context, json),
            ),
        honorEnabled: Boolean = false,
        wayStore: WayStore = WayStore({ File(context.cacheDir, "prompts-ways-${System.nanoTime()}") }),
        installedRoute: suspend () -> PilgrimagePackageManager.Installed? = { null },
        defaultDispatcher: kotlinx.coroutines.CoroutineDispatcher = dispatcher,
    ): PromptsCoordinator = PromptsCoordinator(
        repository = repository,
        customStyleStore = customStyleStore,
        photoContextAnalyzer = photoAnalyzer,
        geocoder = geocoder,
        promptGenerator = PromptGenerator(context),
        practicePreferences = practicePrefs,
        unitsPreferences = unitsPrefs,
        appContext = context,
        threadsDossierBuilder = threadsDossierBuilder,
        mlKitLanguageIdClient = mlKitLanguageIdClient,
        threadsAnalysisEnvironment = threadsAnalysisEnvironment,
        releaseFlags = FixedReleaseFlags(honor = honorEnabled),
        honorWalkRecords = honorWalkRecordsForTests(db, context, wayStore),
        installedRoute = installedRoute,
        defaultDispatcher = defaultDispatcher,
    )

    /** A [MlKitLanguageIdClient] that never detects a language — the safe
     * default for tests that don't care about [ActivityContext.detectedLanguageCode]. */
    private fun neverDetectsLanguageClient(): MlKitLanguageIdClient = MlKitLanguageIdClient(
        object : LanguageIdentifierGateway {
            override suspend fun identifyPossibleLanguages(text: String): List<LanguageGuess> = emptyList()
        },
    )

    private fun fixedLanguageClient(languageTag: String): MlKitLanguageIdClient = MlKitLanguageIdClient(
        object : LanguageIdentifierGateway {
            override suspend fun identifyPossibleLanguages(text: String): List<LanguageGuess> =
                listOf(LanguageGuess(languageTag, 0.99f))
        },
    )

    /**
     * Returns a real [PhotoContextAnalyzer] wired with empty fakes so
     * `analyze` always returns the sentinel-empty `PhotoContext`. Tests
     * that need controlled per-URI results substitute [StubPhotoAnalyzer].
     */
    private fun newRealAnalyzer(): PhotoContextAnalyzer = PhotoContextAnalyzer(
        dataStore = photoCacheDataStore,
        json = json,
        bitmapLoader = object : BitmapLoader {
            override suspend fun load(uri: Uri) = null
        },
        imageLabeler = object : ImageLabelerClient {
            override suspend fun label(bitmap: android.graphics.Bitmap) = emptyList<LabeledTag>()
        },
        textRecognizer = object : TextRecognizerClient {
            override suspend fun recognize(bitmap: android.graphics.Bitmap) = emptyList<String>()
        },
        faceDetector = object : FaceDetectorClient {
            override suspend fun detect(bitmap: android.graphics.Bitmap) = 0
        },
    )

    private suspend fun insertWalkRow(
        startTimestamp: Long = testStartTimestamp,
        endTimestamp: Long? = testStartTimestamp + 1_800_000L,
        intention: String? = null,
        weatherCondition: String? = null,
        weatherTemperature: Double? = null,
    ): Walk {
        val draft = Walk(
            startTimestamp = startTimestamp,
            endTimestamp = endTimestamp,
            intention = intention,
            distanceMeters = 2_000.0,
            weatherCondition = weatherCondition,
            weatherTemperature = weatherTemperature,
        )
        val id = db.walkDao().insert(draft)
        return draft.copy(id = id)
    }

    @Test
    fun `buildContext returns null when walk is missing`() = runTest(dispatcher) {
        val coordinator = newCoordinator()
        assertNull(coordinator.buildContext(walkId = 999L, zone = nyZone))
    }

    @Test
    fun `buildContext minimal walk returns context with empty collections`() = runTest(dispatcher) {
        val walk = insertWalkRow()
        val coordinator = newCoordinator()
        val ctx = coordinator.buildContext(walkId = walk.id, zone = nyZone)
        assertNotNull(ctx)
        assertEquals(emptyList<RecordingContext>(), ctx!!.recordings)
        assertEquals(emptyList<MeditationContext>(), ctx.meditations)
        assertEquals(emptyList<WaypointContext>(), ctx.waypoints)
        assertEquals(emptyList<PhotoContextEntry>(), ctx.photoContexts)
        assertEquals(emptyList<PlaceContext>(), ctx.placeNames)
        assertEquals(emptyList<WalkSnippet>(), ctx.recentWalkSnippets)
        assertEquals(emptyList<Double>(), ctx.routeSpeeds)
        assertNull(ctx.weather)
        assertNull(ctx.celestial)
        assertNull(ctx.intention)
        assertNotNull("lunarPhase always non-null", ctx.lunarPhase)
        assertNull("narrativeArc null when no photos", ctx.narrativeArc)
    }

    @Test
    fun `buildContext maps voice recordings to RecordingContexts with closest coords`() = runTest(dispatcher) {
        val walk = insertWalkRow()
        repository.recordLocation(
            RouteDataSample(walkId = walk.id, timestamp = testStartTimestamp + 1_000L, latitude = 40.0, longitude = -73.0),
        )
        repository.recordLocation(
            RouteDataSample(walkId = walk.id, timestamp = testStartTimestamp + 60_000L, latitude = 40.001, longitude = -73.001),
        )
        repository.recordVoice(
            VoiceRecording(
                walkId = walk.id,
                startTimestamp = testStartTimestamp + 1_500L,
                endTimestamp = testStartTimestamp + 5_500L,
                durationMillis = 4_000L,
                fileRelativePath = "voice/r1.opus",
                transcription = "Hello world",
                wordsPerMinute = 120.0,
            ),
        )
        repository.recordVoice(
            VoiceRecording(
                walkId = walk.id,
                startTimestamp = testStartTimestamp + 50_000L,
                endTimestamp = testStartTimestamp + 60_000L,
                durationMillis = 10_000L,
                fileRelativePath = "voice/r2.opus",
                transcription = "Second line",
            ),
        )

        val coordinator = newCoordinator()
        val ctx = coordinator.buildContext(walkId = walk.id, zone = nyZone)!!

        assertEquals(2, ctx.recordings.size)
        assertEquals("Hello world", ctx.recordings[0].text)
        assertEquals(LatLng(40.0, -73.0), ctx.recordings[0].startCoordinate)
        assertEquals(120.0, ctx.recordings[0].wordsPerMinute!!, 1e-9)
        assertEquals(LatLng(40.001, -73.001), ctx.recordings[1].endCoordinate)
    }

    @Test
    fun `buildContext derives meditations from the walk's events in start order`() = runTest(dispatcher) {
        val walk = insertWalkRow()
        // Inserted out of order; the DAO and the derivation both sort.
        listOf(
            testStartTimestamp + 300_000L to WalkEventType.MEDITATION_START,
            testStartTimestamp + 360_000L to WalkEventType.MEDITATION_END,
            testStartTimestamp + 1_000L to WalkEventType.MEDITATION_START,
            testStartTimestamp + 91_000L to WalkEventType.MEDITATION_END,
        ).forEach { (timestamp, type) ->
            repository.recordEvent(WalkEvent(walkId = walk.id, timestamp = timestamp, eventType = type))
        }
        // #223: activity_intervals is not a sittings source, so neither
        // of these rows may appear as a meditation.
        listOf(ActivityType.MEDITATING, ActivityType.WALKING).forEach { type ->
            repository.recordActivityInterval(
                ActivityInterval(
                    walkId = walk.id,
                    startTimestamp = testStartTimestamp + 100_000L,
                    endTimestamp = testStartTimestamp + 200_000L,
                    activityType = type,
                ),
            )
        }

        val ctx = newCoordinator().buildContext(walkId = walk.id, zone = nyZone)!!
        assertEquals(
            listOf(testStartTimestamp + 1_000L, testStartTimestamp + 300_000L),
            ctx.meditations.map { it.startDate },
        )
        assertEquals(listOf(90L, 60L), ctx.meditations.map { it.durationSeconds })
    }

    @Test
    fun `buildContext maps waypoints with labels and coordinates`() = runTest(dispatcher) {
        val walk = insertWalkRow()
        repository.addWaypoint(
            Waypoint(
                walkId = walk.id,
                timestamp = testStartTimestamp + 60_000L,
                latitude = 40.5, longitude = -73.5,
                label = "Bench under maple",
                icon = "tree",
            ),
        )
        repository.addWaypoint(
            Waypoint(
                walkId = walk.id,
                timestamp = testStartTimestamp + 120_000L,
                latitude = 40.6, longitude = -73.6,
                label = null,
            ),
        )

        val ctx = newCoordinator().buildContext(walkId = walk.id, zone = nyZone)!!
        assertEquals(1, ctx.waypoints.size)
        assertEquals("Bench under maple", ctx.waypoints[0].label)
        assertEquals(LatLng(40.5, -73.5), ctx.waypoints[0].coordinate)
    }

    @Test
    fun `buildContext analyzes each photo and computes coordinate via samples`() = runTest(dispatcher) {
        val walk = insertWalkRow()
        repository.recordLocation(
            RouteDataSample(walkId = walk.id, timestamp = testStartTimestamp + 1_000L, latitude = 40.0, longitude = -73.0),
        )
        repository.recordLocation(
            RouteDataSample(walkId = walk.id, timestamp = testStartTimestamp + 30_000L, latitude = 40.01, longitude = -73.01),
        )
        repository.pinPhoto(
            walkId = walk.id,
            photoUri = "content://photos/1",
            takenAt = testStartTimestamp + 5_000L,
            pinnedAt = testStartTimestamp + 5_000L,
        )
        repository.pinPhoto(
            walkId = walk.id,
            photoUri = "content://photos/2",
            takenAt = null,
            pinnedAt = testStartTimestamp + 28_000L,
        )

        val analyzer = StubPhotoAnalyzer(
            photoCacheDataStore, json,
            results = mapOf(
                "content://photos/1" to PhotoContext(
                    tags = listOf("plant"),
                    detectedText = emptyList(),
                    people = 0,
                    outdoor = true,
                    dominantColor = "#112233",
                ),
                "content://photos/2" to PhotoContext(
                    tags = listOf("building"),
                    detectedText = emptyList(),
                    people = 1,
                    outdoor = false,
                    dominantColor = "#445566",
                ),
            ),
        )
        val ctx = newCoordinator(photoAnalyzer = analyzer).buildContext(walkId = walk.id, zone = nyZone)!!
        assertEquals(2, ctx.photoContexts.size)
        assertEquals(0, ctx.photoContexts[0].index)
        assertEquals(LatLng(40.0, -73.0), ctx.photoContexts[0].coordinate)
        assertEquals("#112233", ctx.photoContexts[0].context.dominantColor)
        assertEquals(LatLng(40.01, -73.01), ctx.photoContexts[1].coordinate)
        assertEquals(setOf("content://photos/1", "content://photos/2"), analyzer.calledUris)
        assertNotNull("narrativeArc populated when photos present", ctx.narrativeArc)
    }

    @Test
    fun `buildContext recentWalks filters to those with non-blank transcription and caps at 3`() = runTest(dispatcher) {
        val walk = insertWalkRow()
        val recents = (1..5).map { i ->
            insertWalkRow(
                startTimestamp = testStartTimestamp - i * 100_000L,
                endTimestamp = testStartTimestamp - i * 100_000L + 60_000L,
            )
        }
        recordingForWalk(recents[0], "first thoughts a")
        recordingForWalk(recents[1], "second thoughts b")
        recordingForWalk(recents[2], null) // tombstone-only — filtered out
        // recents[3] has zero recordings — filtered out
        recordingForWalk(recents[4], "fourth thoughts d")

        val ctx = newCoordinator().buildContext(walkId = walk.id, zone = nyZone)!!
        assertEquals(3, ctx.recentWalkSnippets.size)
        assertTrue(ctx.recentWalkSnippets[0].transcriptionPreview.contains("first thoughts a"))
        assertTrue(ctx.recentWalkSnippets[1].transcriptionPreview.contains("second thoughts b"))
        assertTrue(ctx.recentWalkSnippets[2].transcriptionPreview.contains("fourth thoughts d"))
    }

    @Test
    fun `buildContext when celestial pref disabled returns null celestial and null snippet summary`() = runTest(dispatcher) {
        val walk = insertWalkRow()
        val recent = insertWalkRow(
            startTimestamp = testStartTimestamp - 100_000L,
            endTimestamp = testStartTimestamp - 30_000L,
        )
        recordingForWalk(recent, "earlier voice")
        val coordinator = newCoordinator(
            practicePrefs = FakePracticePreferencesRepository(initialCelestialAwarenessEnabled = false),
        )

        val ctx = coordinator.buildContext(walkId = walk.id, zone = nyZone)!!
        assertNull(ctx.celestial)
        assertEquals(1, ctx.recentWalkSnippets.size)
        assertNull(ctx.recentWalkSnippets[0].celestialSummary)
    }

    @Test
    fun `buildContext when celestial pref enabled populates snapshot and snippet summary`() = runTest(dispatcher) {
        val walk = insertWalkRow()
        val recent = insertWalkRow(
            startTimestamp = testStartTimestamp - 100_000L,
            endTimestamp = testStartTimestamp - 30_000L,
        )
        recordingForWalk(recent, "earlier voice")
        val coordinator = newCoordinator(
            practicePrefs = FakePracticePreferencesRepository(initialCelestialAwarenessEnabled = true),
        )

        val ctx = coordinator.buildContext(walkId = walk.id, zone = nyZone)!!
        assertNotNull(ctx.celestial)
        assertEquals(1, ctx.recentWalkSnippets.size)
        val summary = ctx.recentWalkSnippets[0].celestialSummary
        assertNotNull(summary)
        assertTrue(
            "expected 'Sun in <sign>, Moon in <sign>'; got '$summary'",
            summary!!.startsWith("Sun in ") && summary.contains(", Moon in "),
        )
    }

    @Test
    fun `buildContext when geocoder returns null produces empty placeNames`() = runTest(dispatcher) {
        val walk = insertWalkRow()
        repository.recordLocation(
            RouteDataSample(walkId = walk.id, timestamp = testStartTimestamp + 1_000L, latitude = 40.0, longitude = -73.0),
        )
        repository.recordLocation(
            RouteDataSample(walkId = walk.id, timestamp = testStartTimestamp + 30_000L, latitude = 40.5, longitude = -73.5),
        )

        val ctx = newCoordinator(geocoder = StubGeocoder(startResult = null, endResult = null))
            .buildContext(walkId = walk.id, zone = nyZone)!!
        assertEquals(emptyList<PlaceContext>(), ctx.placeNames)
    }

    @Test
    fun `buildContext pre-formats weather when walk has weather fields`() = runTest(dispatcher) {
        val walk = insertWalkRow(weatherCondition = "clear", weatherTemperature = 20.0)

        val ctx = newCoordinator().buildContext(walkId = walk.id, zone = nyZone)!!
        assertNotNull(ctx.weather)
        assertTrue(
            "expected 'Weather: ' prefix; got '${ctx.weather}'",
            ctx.weather!!.startsWith("Weather: "),
        )
    }

    @Test
    fun `buildContext computes route speeds from consecutive sample pairs`() = runTest(dispatcher) {
        val walk = insertWalkRow()
        repository.recordLocation(
            RouteDataSample(walkId = walk.id, timestamp = testStartTimestamp, latitude = 40.0, longitude = -73.0),
        )
        repository.recordLocation(
            RouteDataSample(walkId = walk.id, timestamp = testStartTimestamp + 10_000L, latitude = 40.0001, longitude = -73.0),
        )
        repository.recordLocation(
            RouteDataSample(walkId = walk.id, timestamp = testStartTimestamp + 20_000L, latitude = 40.0002, longitude = -73.0),
        )

        val ctx = newCoordinator().buildContext(walkId = walk.id, zone = nyZone)!!
        assertEquals(2, ctx.routeSpeeds.size)
        ctx.routeSpeeds.forEach { speed -> assertTrue("speed should be positive: $speed", speed > 0.0) }
    }

    @Test
    fun `generateAll returns six built-in plus N custom prompts`() = runTest(dispatcher) {
        val walk = insertWalkRow()
        val coordinator = newCoordinator()
        coordinator.saveCustomStyle(CustomPromptStyle(title = "First", icon = "flame", instruction = "First inst."))
        coordinator.saveCustomStyle(CustomPromptStyle(title = "Second", icon = "flame", instruction = "Second inst."))
        awaitStylesSize(2)

        val prompts = coordinator.generateAll(walkId = walk.id, zone = nyZone)
        assertEquals(8, prompts.size)
        assertEquals("First", prompts[6].title)
        assertEquals("Second", prompts[7].title)
    }

    @Test
    fun `generateAll returns empty when walk is missing`() = runTest(dispatcher) {
        val coordinator = newCoordinator()
        assertEquals(emptyList<GeneratedPrompt>(), coordinator.generateAll(walkId = 999L, zone = nyZone))
    }

    @Test
    fun `saveCustomStyle delegates to the underlying store`() = runTest(dispatcher) {
        val coordinator = newCoordinator()
        val style = CustomPromptStyle(title = "Saved", icon = "leaf", instruction = "Be present.")

        coordinator.saveCustomStyle(style)
        awaitStylesSize(1)

        val stored = coordinator.customStyles.value
        assertEquals(1, stored.size)
        assertEquals(style, stored.first())
    }

    @Test
    fun `deleteCustomStyle removes the style from the store`() = runTest(dispatcher) {
        val coordinator = newCoordinator()
        val style = CustomPromptStyle(title = "Tmp", icon = "leaf", instruction = "Listen.")

        coordinator.saveCustomStyle(style)
        awaitStylesSize(1)

        coordinator.deleteCustomStyle(style)
        awaitStylesSize(0)

        assertFalse(coordinator.customStyles.value.any { it.id == style.id })
    }

    @Test
    fun `generateAll uses imperial when units pref is imperial`() = runTest(dispatcher) {
        val walk = insertWalkRow()
        (0..20).forEach { i ->
            repository.recordLocation(
                RouteDataSample(
                    walkId = walk.id,
                    timestamp = testStartTimestamp + i * 1_000L,
                    latitude = 40.0 + i * 0.0001,
                    longitude = -73.0,
                ),
            )
        }
        val coordinator = newCoordinator(unitsPrefs = FakeUnitsPreferencesRepository(initial = UnitSystem.Imperial))

        val prompts = coordinator.generateAll(walkId = walk.id, zone = nyZone)
        assertNotNull(prompts.firstOrNull { it.text.contains("min/mi") })
    }

    @Test
    fun `buildContext eventless walk is a wander with no pauses`() = runTest(dispatcher) {
        val walk = insertWalkRow()
        val ctx = newCoordinator().buildContext(walkId = walk.id, zone = nyZone)!!
        assertEquals(PracticeMode.Wander, ctx.mode)
        assertNull(ctx.seekStory)
        assertEquals(emptyList<PauseContext>(), ctx.pauses)
        assertEquals(0.0, ctx.ascentMeters!!, 1e-9)
        assertEquals(0.0, ctx.descentMeters!!, 1e-9)
        assertEquals(1_800L, ctx.durationSeconds)
    }

    @Test
    fun `buildContext derives pauses from events and active duration`() = runTest(dispatcher) {
        val walk = insertWalkRow()
        repository.recordEvent(
            WalkEvent(walkId = walk.id, timestamp = testStartTimestamp + 600_000L, eventType = WalkEventType.PAUSED),
        )
        repository.recordEvent(
            WalkEvent(walkId = walk.id, timestamp = testStartTimestamp + 900_000L, eventType = WalkEventType.RESUMED),
        )

        val ctx = newCoordinator().buildContext(walkId = walk.id, zone = nyZone)!!
        assertEquals(
            listOf(PauseContext(startDate = testStartTimestamp + 600_000L, durationSeconds = 300L)),
            ctx.pauses,
        )
        assertEquals("wall clock minus paused time", 1_500L, ctx.durationSeconds)
    }

    @Test
    fun `buildContext closes trailing unpaired pause at walk end`() = runTest(dispatcher) {
        val walk = insertWalkRow()
        repository.recordEvent(
            WalkEvent(walkId = walk.id, timestamp = testStartTimestamp + 1_500_000L, eventType = WalkEventType.PAUSED),
        )

        val ctx = newCoordinator().buildContext(walkId = walk.id, zone = nyZone)!!
        assertEquals(
            listOf(PauseContext(startDate = testStartTimestamp + 1_500_000L, durationSeconds = 300L)),
            ctx.pauses,
        )
        assertEquals(1_500L, ctx.durationSeconds)
    }

    @Test
    fun `buildContext seek events produce seek mode with sorted arrivals`() = runTest(dispatcher) {
        val walk = insertWalkRow()
        repository.recordEvent(
            WalkEvent(walkId = walk.id, timestamp = testStartTimestamp, eventType = WalkEventType.SEEK_MODE),
        )
        repository.recordEvent(
            WalkEvent(walkId = walk.id, timestamp = testStartTimestamp + 1_200_000L, eventType = WalkEventType.SEEK_ARRIVAL),
        )
        repository.recordEvent(
            WalkEvent(walkId = walk.id, timestamp = testStartTimestamp + 600_000L, eventType = WalkEventType.SEEK_ARRIVAL),
        )

        val ctx = newCoordinator().buildContext(walkId = walk.id, zone = nyZone)!!
        assertEquals(PracticeMode.Seek, ctx.mode)
        assertEquals(
            listOf(testStartTimestamp + 600_000L, testStartTimestamp + 1_200_000L),
            ctx.seekStory?.arrivalTimes,
        )
    }

    @Test
    fun `buildContext honor walk carries its Way's title and arrival`() = runTest(dispatcher) {
        val walk = insertWalkRow()
        recordHonorEvents(walk, arrived = true)
        val store = WayStore({ File(context.cacheDir, "prompts-ways-${System.nanoTime()}") })
        val way = org.walktalkmeditate.pilgrim.data.honor.HonorWalkState(db, store).way()
        store.save(way)
        store.link(walk.uuid, way.id, arrival = null)

        val ctx = newCoordinator(honorEnabled = true, wayStore = store).buildContext(walkId = walk.id, zone = nyZone)!!

        assertEquals(PracticeMode.Honor, ctx.mode)
        assertEquals(HonorStoryContext(wayTitle = "Morning loop", arrived = true, isOwnWalk = true), ctx.honorStory)
    }

    @Test
    fun `buildContext honor walk whose Way is gone has no title`() = runTest(dispatcher) {
        val walk = insertWalkRow()
        recordHonorEvents(walk, arrived = false)

        val ctx = newCoordinator(honorEnabled = true).buildContext(walkId = walk.id, zone = nyZone)!!

        assertEquals(HonorStoryContext(wayTitle = null, arrived = false), ctx.honorStory)
    }

    @Test
    fun `buildContext honor walk is a wander with the flag off`() = runTest(dispatcher) {
        val walk = insertWalkRow()
        recordHonorEvents(walk, arrived = true)

        val ctx = newCoordinator(honorEnabled = false).buildContext(walkId = walk.id, zone = nyZone)!!

        assertEquals(PracticeMode.Wander, ctx.mode)
        assertNull(ctx.honorStory)
    }

    // A pilgrimage stage (pilgrimage-stage spec P3 §15, iOS `PromptListView.swift:226-246@7c200bf`).

    private val installedFrances = PilgrimagePackageManager.Installed(
        routeId = "camino-frances",
        release = "v1.7.0",
        route = PilgrimageWayImporter.route(from = PilgrimagePackageHarness.fixture("route.json")),
    )

    private suspend fun linkedStageWalk(store: WayStore, arrived: Boolean): Walk {
        val walk = insertWalkRow()
        recordHonorEvents(walk, arrived = arrived)
        val stage = HonorHarness.stageWay(index = 4)
        store.save(stage)
        store.link(walk.uuid, stage.id, arrival = null)
        return walk
    }

    @Test
    fun `buildContext stage walk names the installed route and the stage's place on it`() = runTest(dispatcher) {
        val store = WayStore({ File(context.cacheDir, "prompts-ways-${System.nanoTime()}") })
        val walk = linkedStageWalk(store, arrived = true)

        val ctx = newCoordinator(honorEnabled = true, wayStore = store, installedRoute = { installedFrances })
            .buildContext(walkId = walk.id, zone = nyZone)!!

        assertEquals(
            HonorStoryContext(
                wayTitle = "Saint-Jean-Pied-de-Port to Roncesvalles",
                arrived = true,
                routeName = "Camino de Santiago (Francés)",
                stageLabel = "stage 5 of 33",
            ),
            ctx.honorStory,
        )
    }

    @Test
    fun `buildContext stage walk names its route by the slug once another route, or none, is installed`() = runTest(dispatcher) {
        val store = WayStore({ File(context.cacheDir, "prompts-ways-${System.nanoTime()}") })
        val walk = linkedStageWalk(store, arrived = false)
        val norte = installedFrances.copy(routeId = "camino-norte")

        val otherRoute = newCoordinator(honorEnabled = true, wayStore = store, installedRoute = { norte })
            .buildContext(walkId = walk.id, zone = nyZone)!!
        val noRoute = newCoordinator(honorEnabled = true, wayStore = store, installedRoute = { null })
            .buildContext(walkId = walk.id, zone = nyZone)!!

        assertEquals("camino-frances", otherRoute.honorStory?.routeName)
        assertEquals("camino-frances", noRoute.honorStory?.routeName)
        assertEquals("stage 5 of 33", noRoute.honorStory?.stageLabel)
        assertEquals(false, noRoute.honorStory?.arrived)
    }

    /** iOS's `routeName` is nil without a Way, so the shared form follows (pilgrim-ios #122 item 3, matched). */
    @Test
    fun `buildContext stage walk whose Way is gone has no route, and the package is never asked`() = runTest(dispatcher) {
        val store = WayStore({ File(context.cacheDir, "prompts-ways-${System.nanoTime()}") })
        val walk = insertWalkRow()
        recordHonorEvents(walk, arrived = true)
        store.link(walk.uuid, WayStore.stageWayId("camino-frances", 4), arrival = null)
        var asked = 0

        val ctx = newCoordinator(honorEnabled = true, wayStore = store, installedRoute = { asked++; installedFrances })
            .buildContext(walkId = walk.id, zone = nyZone)!!

        assertEquals(HonorStoryContext(wayTitle = null, arrived = true), ctx.honorStory)
        assertEquals(0, asked)
    }

    private suspend fun recordHonorEvents(walk: Walk, arrived: Boolean) {
        repository.recordEvent(
            WalkEvent(walkId = walk.id, timestamp = testStartTimestamp, eventType = WalkEventType.HONOR_MODE),
        )
        if (arrived) {
            repository.recordEvent(
                WalkEvent(walkId = walk.id, timestamp = testStartTimestamp + 900_000L, eventType = WalkEventType.HONOR_ARRIVAL),
            )
        }
    }

    @Test
    fun `buildContext computes ascent and descent from altitude samples`() = runTest(dispatcher) {
        val walk = insertWalkRow()
        listOf(100.0, 130.0, 110.0).forEachIndexed { i, altitude ->
            repository.recordAltitude(
                AltitudeSample(
                    walkId = walk.id,
                    timestamp = testStartTimestamp + i * 60_000L,
                    altitudeMeters = altitude,
                ),
            )
        }

        val ctx = newCoordinator().buildContext(walkId = walk.id, zone = nyZone)!!
        assertEquals(30.0, ctx.ascentMeters!!, 1e-9)
        assertEquals(20.0, ctx.descentMeters!!, 1e-9)
    }

    // --- U9: live threadsDossier + detectedLanguageCode wiring ------------------

    private val threadsWordyText = "I was walking and I have to say I think about music because I can think about " +
        "music too and I will think about music again since I have so many things I want and need. " +
        "The river was wide and calm and I noticed the river every single time I walked beside the river " +
        "today, tracing its edge with my eyes."

    @Test
    fun `buildContext populates threadsDossier from the real builder when the toggle is on`() = runTest(dispatcher) {
        val walk = insertWalkRow()
        recordingForWalk(walk, threadsWordyText)
        val toggledOnBuilder = org.walktalkmeditate.pilgrim.core.threads.realThreadsDossierBuilderForTests(
            context,
            db,
            org.walktalkmeditate.pilgrim.core.threads.FakeThreadsPreferencesRepository(initialThreadsAfterWalks = true),
        )
        val coordinator = newCoordinator(threadsDossierBuilder = toggledOnBuilder)

        val ctx = coordinator.buildContext(walkId = walk.id, zone = nyZone)!!

        assertNotNull("toggle-gated dossier must be present when threadsAfterWalks is on", ctx.threadsDossier)
        assertTrue(ctx.threadsDossier!!.startsWith("**Thought threads (on-device linguistic analysis):**"))
    }

    @Test
    fun `buildContext leaves threadsDossier null when the toggle is off`() = runTest(dispatcher) {
        val walk = insertWalkRow()
        recordingForWalk(walk, threadsWordyText)
        // newCoordinator()'s default builder is wired with the toggle off.
        val ctx = newCoordinator().buildContext(walkId = walk.id, zone = nyZone)!!

        assertNull(ctx.threadsDossier)
    }

    @Test
    fun `buildContext detects the language once over the joined transcript and stores the code`() = runTest(dispatcher) {
        val walk = insertWalkRow()
        recordingForWalk(walk, "some text")
        val coordinator = newCoordinator(mlKitLanguageIdClient = fixedLanguageClient("ja"))

        val ctx = coordinator.buildContext(walkId = walk.id, zone = nyZone)!!

        assertEquals("ja", ctx.detectedLanguageCode)
    }

    @Test
    fun `buildContext leaves detectedLanguageCode null when there is no speech`() = runTest(dispatcher) {
        val walk = insertWalkRow()
        val coordinator = newCoordinator(mlKitLanguageIdClient = fixedLanguageClient("ja"))

        val ctx = coordinator.buildContext(walkId = walk.id, zone = nyZone)!!

        assertNull(ctx.detectedLanguageCode)
    }

    @Test
    fun `buildContext swallows a dossier builder throw and returns a dossier-less context`() = runTest(dispatcher) {
        val walk = insertWalkRow()
        recordingForWalk(walk, threadsWordyText)
        // ThreadsDossierBuilder is final, so the throw is injected via its
        // preferences collaborator — build()'s first internal read.
        val throwingPrefs = object :
            org.walktalkmeditate.pilgrim.core.threads.ThreadsPreferencesRepository
            by org.walktalkmeditate.pilgrim.core.threads.FakeThreadsPreferencesRepository() {
            override val threadsAfterWalks: kotlinx.coroutines.flow.StateFlow<Boolean>
                get() = throw IllegalStateException("dossier build blew up")
        }
        val throwingBuilder = org.walktalkmeditate.pilgrim.core.threads.realThreadsDossierBuilderForTests(
            context,
            db,
            throwingPrefs,
        )
        val coordinator = newCoordinator(threadsDossierBuilder = throwingBuilder)

        val ctx = coordinator.buildContext(walkId = walk.id, zone = nyZone)

        assertNotNull("a dossier failure must never break context assembly", ctx)
        assertNull(ctx!!.threadsDossier)
    }

    @Test
    fun `buildContext swallows a language detection throw and returns a code-less context`() = runTest(dispatcher) {
        val walk = insertWalkRow()
        recordingForWalk(walk, "some text")
        val throwingLanguageClient = MlKitLanguageIdClient(
            object : LanguageIdentifierGateway {
                override suspend fun identifyPossibleLanguages(text: String): List<LanguageGuess> =
                    throw IllegalStateException("language id blew up")
            },
        )
        val coordinator = newCoordinator(mlKitLanguageIdClient = throwingLanguageClient)

        val ctx = coordinator.buildContext(walkId = walk.id, zone = nyZone)

        assertNotNull("a language-id failure must never break context assembly", ctx)
        assertNull(ctx!!.detectedLanguageCode)
    }

    @Test
    fun `generateAll feeds the detected language name into both a built-in AND a custom prompt`() = runTest(dispatcher) {
        val walk = insertWalkRow()
        recordingForWalk(walk, "some text")
        val coordinator = newCoordinator(mlKitLanguageIdClient = fixedLanguageClient("ja"))
        coordinator.saveCustomStyle(
            CustomPromptStyle(id = "custom-1", title = "Custom", instruction = "Reflect", icon = "star"),
        )
        awaitStylesSize(1)

        val ctx = coordinator.buildContext(walkId = walk.id, zone = nyZone)!!
        val prompts = coordinator.generateAll(ctx, zone = nyZone)

        val builtin = prompts.first { it.style != null }
        val custom = prompts.first { it.customStyle != null }
        assertTrue("built-in prompt must carry the resolved language name", builtin.text.contains("**Detected language:** Japanese"))
        assertTrue("custom prompt must carry the SAME resolved language name — not recomputed as null", custom.text.contains("**Detected language:** Japanese"))
    }

    /**
     * Records the thread each `distanceUnits` read happens on. That read
     * is the first statement inside `generateAll`'s dispatcher hop, so it
     * stands in for the whole render — including
     * [AttentionDirectives.detect]'s lemmatization passes, the CPU cost
     * this hop exists to keep off Main.
     */
    private class ThreadRecordingUnitsPreferences : UnitsPreferencesRepository {
        val readThreads = java.util.concurrent.CopyOnWriteArrayList<String>()
        private val flow = kotlinx.coroutines.flow.MutableStateFlow(UnitSystem.Metric)
        override val distanceUnits: kotlinx.coroutines.flow.StateFlow<UnitSystem>
            get() {
                readThreads += Thread.currentThread().name
                return flow
            }

        override suspend fun setDistanceUnits(value: UnitSystem) {
            flow.value = value
        }
    }

    @Test
    fun `generateAll renders off the calling thread, never on the caller's`() = runTest {
        val walk = insertWalkRow()
        recordingForWalk(walk, threadsWordyText)
        val units = ThreadRecordingUnitsPreferences()
        val coordinator = newCoordinator(unitsPrefs = units, defaultDispatcher = Dispatchers.Default)
        val ctx = coordinator.buildContext(walkId = walk.id, zone = nyZone)!!
        units.readThreads.clear()
        val callerThread = Thread.currentThread().name

        coordinator.generateAll(ctx, zone = nyZone)

        assertEquals("exactly one units read per render", 1, units.readThreads.size)
        assertNotEquals(
            "generateAll's CPU work must not run on its caller's thread — from a ViewModel that thread is Main",
            callerThread,
            units.readThreads.single(),
        )
    }

    // --- C2 fix: buildContext installs TranscriptNlp itself ---------------

    /**
     * [org.walktalkmeditate.pilgrim.core.threads.AttentionDirectives.detect]
     * is deliberately toggle-independent — it calls
     * [org.walktalkmeditate.pilgrim.core.threads.TranscriptNlp.contentLemmaMentions]
     * regardless of `threadsAfterWalks`, so `newCoordinator()`'s default
     * toggle-OFF [org.walktalkmeditate.pilgrim.core.threads.ThreadsDossierBuilder]
     * (which never touches the analyzer, and so never installs anything)
     * must not be the only thing standing between this call and a crash.
     * [resetTranscriptNlpInstall] forces the SAME "nothing has installed
     * it yet" precondition a fresh process has — without it, an earlier
     * test in this same JVM run (e.g. the U9 toggle-on tests above) could
     * make this test pass vacuously regardless of whether the fix is
     * actually wired up.
     */
    private fun resetTranscriptNlpInstall() {
        val field = org.walktalkmeditate.pilgrim.core.threads.TranscriptNlp::class.java.getDeclaredField("lexicon")
        field.isAccessible = true
        field.set(org.walktalkmeditate.pilgrim.core.threads.TranscriptNlp, null)
    }

    @Test
    fun `generateAll installs TranscriptNlp itself, without any manual install anywhere in the test`() = runTest(dispatcher) {
        resetTranscriptNlpInstall()
        val walk = insertWalkRow()
        recordingForWalk(walk, threadsWordyText)
        val coordinator = newCoordinator()

        val prompts = coordinator.generateAll(walkId = walk.id, zone = nyZone)

        assertTrue("must produce prompts without a pre-existing manual install", prompts.isNotEmpty())
        assertTrue(
            "AttentionDirectives' recurring-word directive needs TranscriptNlp installed to even run " +
                "(it lemmatizes every spoken word) — finding its exact template text proves the coordinator " +
                "installed the lexicon itself rather than merely not crashing",
            prompts.any { it.text.contains("times across the recordings") },
        )
    }

    /**
     * Wait for the custom-style hot StateFlow to publish a list of size
     * [target]. `withTimeout` under runTest uses VIRTUAL time and never
     * advances when the producer is on the same UnconfinedTestDispatcher
     * (Stage 3-D bridging lesson), so this hop poll-reads `.value` on
     * `Dispatchers.Default` to bridge to wall-clock time. ~50ms typical
     * latency; 5s ceiling.
     */
    private suspend fun awaitStylesSize(target: Int) {
        kotlinx.coroutines.withContext(org.walktalkmeditate.pilgrim.data.TestRealTimeDispatcher.instance) {
            withTimeout(5.seconds) {
                while (customStyleStore.styles.value.size != target) {
                    kotlinx.coroutines.delay(10L)
                }
            }
        }
    }

    private suspend fun recordingForWalk(walk: Walk, text: String?) {
        repository.recordVoice(
            VoiceRecording(
                walkId = walk.id,
                startTimestamp = walk.startTimestamp + 1_000L,
                endTimestamp = walk.startTimestamp + 2_000L,
                durationMillis = 1_000L,
                fileRelativePath = "voice/r-${walk.id}.opus",
                transcription = text,
            ),
        )
    }
}

/**
 * Open `PhotoContextAnalyzer` substitute that returns predetermined
 * [PhotoContext]s by URI. Constructed against the same dependencies the
 * production coordinator wires so the type satisfies Hilt — but `analyze`
 * is fully overridden and never reaches the real ML Kit pipelines.
 */
private class StubPhotoAnalyzer(
    dataStore: DataStore<Preferences>,
    json: Json,
    private val results: Map<String, PhotoContext> = emptyMap(),
) : PhotoContextAnalyzer(
    dataStore = dataStore,
    json = json,
    bitmapLoader = object : BitmapLoader {
        override suspend fun load(uri: Uri) = null
    },
    imageLabeler = object : ImageLabelerClient {
        override suspend fun label(bitmap: android.graphics.Bitmap) = emptyList<LabeledTag>()
    },
    textRecognizer = object : TextRecognizerClient {
        override suspend fun recognize(bitmap: android.graphics.Bitmap) = emptyList<String>()
    },
    faceDetector = object : FaceDetectorClient {
        override suspend fun detect(bitmap: android.graphics.Bitmap) = 0
    },
) {
    val calledUris: MutableSet<String> = mutableSetOf()
    override suspend fun analyze(uri: Uri): PhotoContext {
        val key = uri.toString()
        calledUris += key
        return results[key] ?: PhotoContext(
            tags = emptyList(),
            detectedText = emptyList(),
            people = 0,
            outdoor = false,
            dominantColor = "#000000",
        )
    }
}

private class StubGeocoder(
    private val startResult: PlaceContext? = PlaceContext(
        name = "Stub Park",
        coordinate = LatLng(0.0, 0.0),
        role = PlaceRole.Start,
    ),
    private val endResult: PlaceContext? = null,
) : PromptGeocoder(
    context = ApplicationProvider.getApplicationContext<Application>(),
) {
    override suspend fun geocodeStart(coord: LatLng): PlaceContext? =
        startResult?.copy(coordinate = coord)
    override suspend fun geocodeEnd(coord: LatLng, distanceFromStartMeters: Double): PlaceContext? =
        endResult?.copy(coordinate = coord)
}
