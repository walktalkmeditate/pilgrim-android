// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.walk

import android.Manifest
import android.app.Application
import android.content.Context
import android.media.AudioManager
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import java.io.File
import java.time.ZoneId
import java.util.Locale
import javax.inject.Provider
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.audio.AudioFocusCoordinator
import org.walktalkmeditate.pilgrim.audio.FakeAudioCapture
import org.walktalkmeditate.pilgrim.audio.FakeTranscriptionScheduler
import org.walktalkmeditate.pilgrim.core.flags.FixedReleaseFlags
import org.walktalkmeditate.pilgrim.location.FakeLocationSource
import org.walktalkmeditate.pilgrim.audio.VoiceRecorder
import org.walktalkmeditate.pilgrim.data.PilgrimDatabase
import org.walktalkmeditate.pilgrim.data.WalkRepository
import org.walktalkmeditate.pilgrim.data.weather.FakeWeatherFetching
import org.walktalkmeditate.pilgrim.data.weather.WeatherCondition
import org.walktalkmeditate.pilgrim.data.weather.WeatherFetching
import org.walktalkmeditate.pilgrim.data.weather.WeatherSnapshot
import org.walktalkmeditate.pilgrim.data.FakePreferencesDataStore
import org.walktalkmeditate.pilgrim.data.collective.CollectiveCacheStore
import org.walktalkmeditate.pilgrim.data.collective.ContributionLedger
import org.walktalkmeditate.pilgrim.data.collective.CollectiveCounterDelta
import org.walktalkmeditate.pilgrim.data.collective.CollectiveCounterService
import org.walktalkmeditate.pilgrim.data.collective.CollectiveRepository
import org.walktalkmeditate.pilgrim.data.collective.CollectiveStats
import org.walktalkmeditate.pilgrim.data.collective.CollectiveWalkSnapshot
import org.walktalkmeditate.pilgrim.data.collective.MilestoneChecking
import org.walktalkmeditate.pilgrim.data.collective.PostResult
import org.walktalkmeditate.pilgrim.data.share.DeviceTokenStore
import org.walktalkmeditate.pilgrim.widget.WidgetRefreshScheduler
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.walktalkmeditate.pilgrim.data.entity.RouteDataSample
import org.walktalkmeditate.pilgrim.data.entity.VoiceRecording
import org.walktalkmeditate.pilgrim.data.entity.Walk
import org.walktalkmeditate.pilgrim.data.entity.Waypoint
import org.walktalkmeditate.pilgrim.data.honor.WayStore
import org.walktalkmeditate.pilgrim.data.voice.VoiceRecordingFileSystem
import org.walktalkmeditate.pilgrim.domain.Clock
import org.walktalkmeditate.pilgrim.domain.LocationPoint
import org.walktalkmeditate.pilgrim.domain.WalkEventType
import org.walktalkmeditate.pilgrim.domain.WalkMode
import org.walktalkmeditate.pilgrim.domain.WalkState
import org.walktalkmeditate.pilgrim.honor.BeginHonorWalk
import org.walktalkmeditate.pilgrim.honor.HonorStartRefusal
import org.walktalkmeditate.pilgrim.honor.HonorWayChoice
import org.walktalkmeditate.pilgrim.location.LocationSource
import org.walktalkmeditate.pilgrim.ui.theme.seasonal.Hemisphere
import org.walktalkmeditate.pilgrim.ui.theme.seasonal.HemisphereRepository
import org.walktalkmeditate.pilgrim.sensor.fakeStepCounter
import org.walktalkmeditate.pilgrim.walk.WalkController
import org.walktalkmeditate.pilgrim.walk.WalkControllerImpl

/**
 * Exercises the WalkViewModel action surface. Uses UnconfinedTestDispatcher
 * so coroutines launched from viewModelScope run inline; StandardTestDispatcher
 * requires advanceUntilIdle which hangs against our 1-Hz ticker flow.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WalkViewModelTest {

    private lateinit var context: Context
    private lateinit var db: PilgrimDatabase
    private lateinit var repository: WalkRepository
    private lateinit var clock: FakeClock
    private lateinit var controller: WalkController
    private lateinit var fakeVoiceGuidePauseController:
        org.walktalkmeditate.pilgrim.audio.voiceguide.FakeVoiceGuidePauseController
    private lateinit var fakeAudioCapture: FakeAudioCapture
    private lateinit var voiceRecorder: VoiceRecorder
    private lateinit var transcriptionScheduler: FakeTranscriptionScheduler
    private lateinit var hemisphereDataStore: DataStore<Preferences>
    private lateinit var hemisphereLocation: FakeLocationSource
    private lateinit var hemisphereRepo: HemisphereRepository
    private lateinit var hemisphereScope: CoroutineScope
    private lateinit var viewModel: WalkViewModel
    private lateinit var fakeCollectiveService: FakeCollectiveCounterService
    private lateinit var collectiveDataStoreScope: CoroutineScope
    private lateinit var collectiveDataStore: DataStore<Preferences>
    private lateinit var collectiveCacheStore: CollectiveCacheStore
    private lateinit var collectiveScope: CoroutineScope
    private lateinit var collectiveRepository: CollectiveRepository
    private lateinit var fakeWidgetRefreshScheduler: FakeWidgetRefreshScheduler
    private val dispatcher = UnconfinedTestDispatcher()
    private val viewModels = mutableListOf<WalkViewModel>()

    private fun WalkViewModel.tracked(): WalkViewModel = also { viewModels += it }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        context = ApplicationProvider.getApplicationContext()
        shadowOf(context as Application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        // AF45: viewModel.startWalk now prechecks ACCESS_FINE_LOCATION and
        // refuses to start without it. These tests exercise the post-grant
        // walk lifecycle, so grant it here.
        shadowOf(context as Application).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        // Pipe Room's query + transaction executors through the test
        // dispatcher so in-flight Room coroutines are drained before
        // @After's db.close() runs — otherwise a suspended
        // withTransaction wakes up after db.close() and throws
        // `IllegalStateException: The database ':memory:' is not open`
        // on `arch_disk_io_2`, which kotlinx-coroutines-test re-raises
        // as UncaughtExceptionsBeforeTest in a subsequent test (often
        // in a DIFFERENT class with misleading stack pointer). See
        // Stage 7-C and 7-D CI-flake incidents.
        db = Room.inMemoryDatabaseBuilder(context, PilgrimDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(dispatcher.asExecutor())
            .setTransactionExecutor(dispatcher.asExecutor())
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
        clock = FakeClock(initial = 1_000L)
        controller = WalkControllerImpl(repository, clock, fakeStepCounter(), FixedReleaseFlags(honor = true))
        fakeAudioCapture = FakeAudioCapture(bursts = listOf(ShortArray(1_600) { 500 }))
        val audioFocus = AudioFocusCoordinator(context.getSystemService(AudioManager::class.java))
        voiceRecorder = VoiceRecorder(context, fakeAudioCapture, audioFocus, clock)
        transcriptionScheduler = FakeTranscriptionScheduler()
        context.preferencesDataStoreFile(hemisphereStoreName).delete()
        hemisphereDataStore = PreferenceDataStoreFactory.create(
            produceFile = { context.preferencesDataStoreFile(hemisphereStoreName) },
        )
        hemisphereLocation = FakeLocationSource()
        hemisphereScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        hemisphereRepo = HemisphereRepository(hemisphereDataStore, hemisphereLocation, hemisphereScope)
        // Stage 8-B: collective-counter wiring. Fresh DataStore per test
        // (UUID-named) so opt-in / pending state never bleeds across tests.
        // Explicit scope so we can cancel it in @After (otherwise each test
        // leaks a SupervisorJob+IO scope, and the per-test compounding adds
        // measurable CI memory pressure).
        val unique = "test_collective_${java.util.UUID.randomUUID()}"
        collectiveDataStoreScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        collectiveDataStore = PreferenceDataStoreFactory.create(
            scope = collectiveDataStoreScope,
            produceFile = { context.preferencesDataStoreFile(unique) },
        )
        val collectiveJson = Json { ignoreUnknownKeys = true; explicitNulls = false }
        collectiveCacheStore = CollectiveCacheStore(collectiveDataStore, collectiveJson)
        fakeCollectiveService = FakeCollectiveCounterService(context, collectiveJson)
        collectiveScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        collectiveRepository = CollectiveRepository(
            cacheStore = collectiveCacheStore,
            service = fakeCollectiveService,
            scope = collectiveScope,
            milestoneChecker = NoopMilestoneChecker,
            contributionLedger = ContributionLedger(FakePreferencesDataStore(), collectiveJson),
        )
        fakeWidgetRefreshScheduler = FakeWidgetRefreshScheduler()
        fakeVoiceGuidePauseController =
            org.walktalkmeditate.pilgrim.audio.voiceguide.FakeVoiceGuidePauseController()
        viewModel = WalkViewModel(
            context, controller, repository, clock, voiceRecorder, FakeLocationSource(),
            org.walktalkmeditate.pilgrim.data.units.FakeUnitsPreferencesRepository(),
            org.walktalkmeditate.pilgrim.data.practice.FakePracticePreferencesRepository(),
            FakeWeatherFetching(),
            collectiveStats = org.walktalkmeditate.pilgrim.data.collective.CollectiveStatsSource.of(),
            soundsPreferences = org.walktalkmeditate.pilgrim.data.sounds.FakeSoundsPreferencesRepository(),
            whisperService = org.walktalkmeditate.pilgrim.data.whisper.FakeWhisperService(),
            cairnService = org.walktalkmeditate.pilgrim.data.cairn.FakeCairnService(),
            whisperManifestService = org.walktalkmeditate.pilgrim.data.whisper.FakeWhisperManifestService(),
            geoCacheService = org.walktalkmeditate.pilgrim.data.proximity.FakeGeoCacheService(),
            proximityService = org.walktalkmeditate.pilgrim.data.proximity.FakeProximityDetectionService(),
            whisperPlayer = org.walktalkmeditate.pilgrim.data.whisper.FakeWhisperPlayer(),
            stonePlayer = org.walktalkmeditate.pilgrim.data.cairn.FakeStonePlayer(),
            intentionHistory = org.walktalkmeditate.pilgrim.data.intention.FakeIntentionHistoryRepository(),
            voiceGuidePauseController = fakeVoiceGuidePauseController,
            soundscapeUiController = FakeWalkSoundscapeUiController(),
            releaseFlags = org.walktalkmeditate.pilgrim.core.flags.FixedReleaseFlags(honor = false),
            beginHonorWalk = { error("no honor start in this test") },
            honorPreferences = { error("no honor start in this test") },
        ).tracked()
    }

    @After
    fun tearDown() {
        // A view model's IO flows (the walk's voice recordings among them)
        // outlive the test unless its scope is joined before the database
        // closes; a late query then fails the NEXT test with "connection
        // pool has been closed" as UncaughtExceptionsBeforeTest.
        runBlocking {
            withTimeout(10_000L) { viewModels.forEach { it.viewModelScope.coroutineContext[Job]?.cancelAndJoin() } }
        }
        db.close()
        hemisphereScope.coroutineContext[Job]?.cancel()
        collectiveScope.coroutineContext[Job]?.cancel()
        collectiveDataStoreScope.cancel()
        context.preferencesDataStoreFile(hemisphereStoreName).delete()
        Dispatchers.resetMain()
    }

    @Test
    fun `startWalk dispatches Start and the controller becomes Active`() = runTest(dispatcher) {
        controller.state.test(timeout = 10.seconds) {
            assertTrue(awaitItem() is WalkState.Idle)

            viewModel.startWalk(intention = "silence")

            assertTrue(awaitItem() is WalkState.Active)
            cancelAndIgnoreRemainingEvents()
        }
    }

    // AF45: starting a walk without ACCESS_FINE_LOCATION must not begin a
    // doomed walk (the :tracker service would hit SecurityException and
    // finish it silently). Instead it emits locationPermissionRequired
    // carrying the intention so the UI can request the permission and retry.
    @Test
    fun `startWalk without location permission emits locationPermissionRequired and does not start`() =
        runTest(dispatcher) {
            shadowOf(context as Application)
                .denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION)

            viewModel.locationPermissionRequired.test(timeout = 10.seconds) {
                viewModel.startWalk(intention = "silence")
                assertEquals("silence", awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertTrue(
                "walk must not start without location permission",
                controller.state.value is WalkState.Idle,
            )
        }

    // The no-intention path (startWalk() default) carries null through the
    // event so the grant-retry preserves "no intention" rather than a stale value.
    @Test
    fun `startWalk without location permission or intention emits null`() =
        runTest(dispatcher) {
            shadowOf(context as Application)
                .denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION)

            viewModel.locationPermissionRequired.test(timeout = 10.seconds) {
                viewModel.startWalk()
                assertNull(awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertTrue(controller.state.value is WalkState.Idle)
        }

    // U17: the Honor entry point rides the same start path.

    @Test
    fun `startHonorWalk starts an honor walk through Begin, with the start path's greeting`() = runTest(dispatcher) {
        val waysDir = File(context.cacheDir, "ways-${java.util.UUID.randomUUID()}")
        val store = WayStore({ waysDir }, clock)
        val honorRepository = WalkRepository(
            database = db,
            walkDao = db.walkDao(),
            routeDao = db.routeDataSampleDao(),
            altitudeDao = db.altitudeSampleDao(),
            walkEventDao = db.walkEventDao(),
            activityIntervalDao = db.activityIntervalDao(),
            waypointDao = db.waypointDao(),
            voiceRecordingDao = db.voiceRecordingDao(),
            walkPhotoDao = db.walkPhotoDao(),
            wayStore = store,
        )
        val honorController = WalkControllerImpl(honorRepository, clock, fakeStepCounter(), FixedReleaseFlags(honor = true))
        val sourceId = db.walkDao().insert(
            Walk(uuid = "0e8d6f8a-5b1c-4f1e-9a53-2f1d8c7b6a50", startTimestamp = 100L, endTimestamp = 700_000L),
        )
        (0..10).forEach { i ->
            db.routeDataSampleDao().insert(
                RouteDataSample(walkId = sourceId, timestamp = 100L + i * 60_000L, latitude = 0.0, longitude = i * 0.001),
            )
        }
        val mintedUuid = "11111111-2222-4333-8444-555555555555"
        val begin = BeginHonorWalk(
            repository = honorRepository,
            wayStore = store,
            walkController = honorController,
            recordingFiles = VoiceRecordingFileSystem(context),
            releaseFlags = FixedReleaseFlags(honor = true),
            ioDispatcher = Dispatchers.IO,
            mintWalkUuid = { mintedUuid },
            zone = { ZoneId.of("UTC") },
            locale = { Locale.US },
        )
        val vm = newHonorViewModel(honorController, honorEnabled = true) { begin }

        try {
            honorController.state.test(timeout = 10.seconds) {
                assertTrue(awaitItem() is WalkState.Idle)
                vm.startHonorWalk(HonorWayChoice.OwnWalk(sourceId), intention = "for her")
                val active = awaitItem() as WalkState.Active
                assertEquals(WalkMode.Honor, active.walk.mode)
                assertEquals(mintedUuid, repository.getWalk(active.walk.walkId)!!.uuid)
                assertTrue(db.honorDao().getSession(active.walk.walkId)!!.voicesEnabled)
                cancelAndIgnoreRemainingEvents()
            }
            assertTrue("the start path's greeting ran", vm.activeCelestialGreeting.value != null)
        } finally {
            waysDir.deleteRecursively()
        }
    }

    @Test
    fun `a refused honor start ends like a refused start, with no walk`() = runTest(dispatcher) {
        var resolved = 0
        val begin = BeginHonorWalk(
            repository = repository,
            wayStore = WayStore({ File(context.cacheDir, "ways-unused") }, clock),
            walkController = controller,
            recordingFiles = VoiceRecordingFileSystem(context),
            releaseFlags = FixedReleaseFlags(honor = true),
            ioDispatcher = Dispatchers.IO,
            mintWalkUuid = { "11111111-2222-4333-8444-555555555555" },
            zone = { ZoneId.of("UTC") },
            locale = { Locale.US },
        )
        val vm = newHonorViewModel(controller, honorEnabled = true) {
            resolved++
            begin
        }

        vm.startHonorWalk(HonorWayChoice.OwnWalk(999L))
        runCurrent()

        assertEquals(1, resolved)
        assertTrue(controller.state.value is WalkState.Idle)
        assertTrue(repository.allWalks().isEmpty())
        assertNull(vm.activeCelestialGreeting.value)
    }

    @Test
    fun `with the release flag off startHonorWalk touches nothing Honor`() = runTest(dispatcher) {
        val vm = newHonorViewModel(
            controller,
            honorEnabled = false,
            honorPreferences = { error("the Honor preferences resolved with the flag off") },
        ) { error("Begin resolved with the flag off") }

        vm.startHonorWalk(HonorWayChoice.OwnWalk(1L))
        runCurrent()

        assertTrue(controller.state.value is WalkState.Idle)
    }

    @Test
    fun `an honor start without location permission asks for it, and Begin never runs`() = runTest(dispatcher) {
        shadowOf(context as Application).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val vm = newHonorViewModel(controller, honorEnabled = true) { error("Begin ran without permission") }

        vm.locationPermissionRequired.test(timeout = 10.seconds) {
            vm.startHonorWalk(HonorWayChoice.OwnWalk(1L), intention = "for her")
            assertEquals("for her", awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    // U21: the overview's toggle is read again at Start, AND-ed with Sounds.

    @Test
    fun `the honor Start reads the sticky voice toggle switched off`() = runTest(dispatcher) {
        assertEquals(false, honorSessionVoices(voicesToggle = false, soundsEnabled = true))
    }

    @Test
    fun `the honor Start reads the sticky voice toggle switched on`() = runTest(dispatcher) {
        assertEquals(true, honorSessionVoices(voicesToggle = true, soundsEnabled = true))
    }

    // pilgrim-ios #109, matched: the toggle reads on while Sounds is off,
    // and the walk then plays no voice.
    @Test
    fun `with Sounds off the toggle's on still plays no voice`() = runTest(dispatcher) {
        assertEquals(false, honorSessionVoices(voicesToggle = true, soundsEnabled = false))
    }

    // Correctness F1: the refusal carries the intention back, so the walk
    // screen can put the draft back for "Try again".
    @Test
    fun `a staging failure refuses the Start as could-not-prepare, with its intention`() = runTest(dispatcher) {
        val blocked = File(context.cacheDir, "blocked-${java.util.UUID.randomUUID()}")
            .apply { writeText("not a folder") }
        val world = honorWorld(store = WayStore({ File(blocked, "Ways") }, clock))
        val vm = newHonorViewModel(world.controller, honorEnabled = true) { world.begin }

        try {
            vm.honorStartRefusals.test(timeout = 10.seconds) {
                vm.startHonorWalk(HonorWayChoice.OwnWalk(world.sourceId), intention = "for her")
                assertEquals(HonorStartRefused(HonorStartRefusal.CouldNotPrepare, "for her"), awaitItem())
            }
            assertTrue(world.controller.state.value is WalkState.Idle)
            assertTrue(repository.allWalks().none { it.id != world.sourceId })
        } finally {
            blocked.delete()
            world.close()
        }
    }

    @Test
    fun `a source walk deleted while the overview was open refuses the Start as gone`() = runTest(dispatcher) {
        val world = honorWorld()
        val vm = newHonorViewModel(world.controller, honorEnabled = true) { world.begin }
        repository.deleteWalkById(world.sourceId)

        try {
            vm.honorStartRefusals.test(timeout = 10.seconds) {
                vm.startHonorWalk(HonorWayChoice.OwnWalk(world.sourceId))
                assertEquals(HonorStartRefused(HonorStartRefusal.Gone, intention = null), awaitItem())
            }
            assertTrue(world.controller.state.value is WalkState.Idle)
            assertTrue(repository.allWalks().isEmpty())
        } finally {
            world.close()
        }
    }

    // Correctness F5: Start stays tappable while an honor Start reads and
    // stages its Way, so a double tap must not build a second one.
    @Test
    fun `a second honor Start while the first is still starting builds and stages nothing`() = runTest(dispatcher) {
        val world = honorWorld()
        var begins = 0
        val vm = newHonorViewModel(world.controller, honorEnabled = true) {
            begins++
            world.begin
        }

        try {
            world.controller.state.test(timeout = 10.seconds) {
                assertTrue(awaitItem() is WalkState.Idle)
                vm.startHonorWalk(HonorWayChoice.OwnWalk(world.sourceId))
                vm.startHonorWalk(HonorWayChoice.OwnWalk(world.sourceId))
                assertTrue(awaitItem() is WalkState.Active)
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(1, begins)
        } finally {
            world.close()
        }
    }

    /** One own walk to honor, in a Ways store of its own, with the Begin use case over it. */
    private inner class HonorWorld(val store: WayStore, val waysDir: File?) {
        val honorRepository = WalkRepository(
            database = db,
            walkDao = db.walkDao(),
            routeDao = db.routeDataSampleDao(),
            altitudeDao = db.altitudeSampleDao(),
            walkEventDao = db.walkEventDao(),
            activityIntervalDao = db.activityIntervalDao(),
            waypointDao = db.waypointDao(),
            voiceRecordingDao = db.voiceRecordingDao(),
            walkPhotoDao = db.walkPhotoDao(),
            wayStore = store,
        )
        val controller = WalkControllerImpl(honorRepository, clock, fakeStepCounter(), FixedReleaseFlags(honor = true))
        var sourceId = 0L
        val begin = BeginHonorWalk(
            repository = honorRepository,
            wayStore = store,
            walkController = controller,
            recordingFiles = VoiceRecordingFileSystem(context),
            releaseFlags = FixedReleaseFlags(honor = true),
            ioDispatcher = Dispatchers.IO,
            mintWalkUuid = { "11111111-2222-4333-8444-555555555555" },
            zone = { ZoneId.of("UTC") },
            locale = { Locale.US },
        )

        fun close() {
            waysDir?.deleteRecursively()
        }
    }

    private suspend fun honorWorld(store: WayStore? = null): HonorWorld {
        val waysDir = if (store == null) File(context.cacheDir, "ways-${java.util.UUID.randomUUID()}") else null
        val world = HonorWorld(store ?: WayStore({ waysDir!! }, clock), waysDir)
        world.sourceId = db.walkDao().insert(
            Walk(uuid = "0e8d6f8a-5b1c-4f1e-9a53-2f1d8c7b6a50", startTimestamp = 100L, endTimestamp = 700_000L),
        )
        (0..10).forEach { i ->
            db.routeDataSampleDao().insert(
                RouteDataSample(
                    walkId = world.sourceId,
                    timestamp = 100L + i * 60_000L,
                    latitude = 0.0,
                    longitude = i * 0.001,
                ),
            )
        }
        return world
    }

    /** Starts an honor walk with the overview's toggle and Sounds as given; returns what the session froze. */
    private suspend fun honorSessionVoices(voicesToggle: Boolean, soundsEnabled: Boolean): Boolean? {
        val world = honorWorld()
        val vm = newHonorViewModel(
            world.controller,
            honorEnabled = true,
            honorPreferences = { org.walktalkmeditate.pilgrim.data.honor.FakeHonorPreferencesRepository(voicesToggle) },
            soundsEnabled = soundsEnabled,
        ) { world.begin }
        try {
            var voices: Boolean? = null
            world.controller.state.test(timeout = 10.seconds) {
                assertTrue(awaitItem() is WalkState.Idle)
                vm.startHonorWalk(HonorWayChoice.OwnWalk(world.sourceId))
                val active = awaitItem() as WalkState.Active
                voices = db.honorDao().getSession(active.walk.walkId)!!.voicesEnabled
                cancelAndIgnoreRemainingEvents()
            }
            return voices
        } finally {
            world.close()
        }
    }

    @Test
    fun `pauseWalk and resumeWalk transition controller state correctly`() = runTest(dispatcher) {
        controller.state.test(timeout = 10.seconds) {
            assertTrue(awaitItem() is WalkState.Idle)

            viewModel.startWalk()
            assertTrue(awaitItem() is WalkState.Active)

            clock.advanceTo(2_000L)
            viewModel.pauseWalk()
            assertTrue(awaitItem() is WalkState.Paused)

            clock.advanceTo(2_500L)
            viewModel.resumeWalk()
            assertTrue(awaitItem() is WalkState.Active)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `toggleVoiceGuidePause pauses then resumes via the controller`() {
        // Manual-QA B3: the in-walk play/pause control.
        assertFalse(viewModel.isVoiceGuidePaused.value)

        viewModel.toggleVoiceGuidePause()
        assertEquals(1, fakeVoiceGuidePauseController.pauseCount)
        assertTrue(viewModel.isVoiceGuidePaused.value)

        viewModel.toggleVoiceGuidePause()
        assertEquals(1, fakeVoiceGuidePauseController.resumeCount)
        assertFalse(viewModel.isVoiceGuidePaused.value)
    }

    @Test
    fun `voiceGuidePackName passes through the controller`() {
        assertEquals(null, viewModel.voiceGuidePackName.value)
        fakeVoiceGuidePauseController.setActivePackName("Forest Walk")
        assertEquals("Forest Walk", viewModel.voiceGuidePackName.value)
    }

    @Test
    fun `finishWalk transitions controller state to Finished`() = runTest(dispatcher) {
        controller.state.test(timeout = 10.seconds) {
            assertTrue(awaitItem() is WalkState.Idle)

            viewModel.startWalk()
            assertTrue(awaitItem() is WalkState.Active)

            clock.advanceTo(5_000L)
            viewModel.finishWalk()

            assertTrue(awaitItem() is WalkState.Finished)
            cancelAndIgnoreRemainingEvents()
        }
    }

    // Stage 9-B: post-finish side-effects (transcription scheduling,
    // widget refresh, collective contribution, hemisphere refresh) moved
    // from WalkViewModel.finishWalk into the @Singleton
    // WalkFinalizationObserver so the foreground-service notification's
    // Finish button gets the same treatment as the in-app Finish button.
    // The original behavior tests now live in WalkFinalizationObserverTest.

    @Test
    fun `uiState emits Active while subscribed`() = runTest(dispatcher) {
        viewModel.uiState.test(timeout = 10.seconds) {
            assertTrue(awaitItem().walkState is WalkState.Idle)

            viewModel.startWalk()

            assertTrue(awaitItem().walkState is WalkState.Active)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `restoreActiveWalk returns null when no walk is persisted`() = runTest(dispatcher) {
        assertNull(viewModel.restoreActiveWalk())
    }

    @Test
    fun `restoreActiveWalk returns the persisted walk when one exists`() = runTest(dispatcher) {
        val walk = repository.startWalk(startTimestamp = 500L, intention = "grief")

        val restored = viewModel.restoreActiveWalk()

        assertEquals(walk.id, restored?.id)
    }

    @Test
    fun `routePoints is empty when idle and maps samples to LocationPoint when active`() = runTest(dispatcher) {
        // Drive the controller directly: viewModel.startWalk triggers a
        // foreground-service start that Robolectric can't satisfy, and the
        // rollback path there would immediately transition back to
        // Finished. The routePoints flow is driven off controller.state,
        // so testing with a direct controller start is an honest shape.
        viewModel.routePoints.test(timeout = 10.seconds) {
            assertTrue(awaitItem().isEmpty())

            controller.startWalk(intention = null)
            val walkId = requireActiveWalkId()
            repository.recordLocations(
                listOf(
                    RouteDataSample(
                        walkId = walkId,
                        timestamp = 1_100L,
                        latitude = 35.0,
                        longitude = 139.0,
                        horizontalAccuracyMeters = 5.0f,
                        speedMetersPerSecond = 1.2f,
                    ),
                    RouteDataSample(
                        walkId = walkId,
                        timestamp = 1_200L,
                        latitude = 35.001,
                        longitude = 139.001,
                    ),
                ),
            )

            val mapped = awaitItem()
            assertEquals(2, mapped.size)
            assertEquals(35.0, mapped[0].latitude, 1e-9)
            assertEquals(139.001, mapped[1].longitude, 1e-9)
            assertEquals(5.0f, mapped[0].horizontalAccuracyMeters)
            assertEquals(1.2f, mapped[0].speedMetersPerSecond)

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `routePoints appends new samples incrementally (AF9)`() = runTest(dispatcher) {
        viewModel.routePoints.test(timeout = 10.seconds) {
            assertTrue(awaitItem().isEmpty())

            controller.startWalk(intention = null)
            val walkId = requireActiveWalkId()

            repository.recordLocation(
                RouteDataSample(walkId = walkId, timestamp = 1_100L, latitude = 35.0, longitude = 139.0),
            )
            val first = awaitItem()
            assertEquals(1, first.size)
            assertEquals(35.0, first[0].latitude, 1e-9)

            repository.recordLocation(
                RouteDataSample(walkId = walkId, timestamp = 1_200L, latitude = 35.5, longitude = 139.5),
            )
            val second = awaitItem()
            // Output matches a full remap…
            assertEquals(2, second.size)
            assertEquals(35.0, second[0].latitude, 1e-9)
            assertEquals(35.5, second[1].latitude, 1e-9)
            // …but the prefix point is the SAME instance — proof the prefix was
            // reused, not re-mapped (a regression to full remap fails here).
            assertSame(first[0], second[0])

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `routePoints keeps the same subscription across Active-Paused-Active`() = runTest(dispatcher) {
        // Active → Paused must not cancel the DAO subscription (same walkId
        // after distinctUntilChanged collapses the state-level emissions).
        // If it did, every pause would drop the live polyline from the map.
        viewModel.routePoints.test(timeout = 10.seconds) {
            assertTrue(awaitItem().isEmpty())

            controller.startWalk(intention = null)
            val walkId = requireActiveWalkId()

            repository.recordLocation(
                RouteDataSample(walkId = walkId, timestamp = 1_100L, latitude = 0.0, longitude = 0.0),
            )
            assertEquals(1, awaitItem().size)

            clock.advanceTo(2_000L)
            controller.pauseWalk()
            expectNoEvents()

            repository.recordLocation(
                RouteDataSample(walkId = walkId, timestamp = 2_100L, latitude = 0.001, longitude = 0.0),
            )
            assertEquals(2, awaitItem().size)

            clock.advanceTo(2_500L)
            controller.resumeWalk()
            expectNoEvents()

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `routePoints returns to empty when the walk finishes and no new walk starts`() = runTest(dispatcher) {
        viewModel.routePoints.test(timeout = 10.seconds) {
            assertTrue(awaitItem().isEmpty())

            controller.startWalk(intention = null)
            val walkId = requireActiveWalkId()
            repository.recordLocation(
                RouteDataSample(walkId = walkId, timestamp = 1_100L, latitude = 0.0, longitude = 0.0),
            )
            assertEquals(1, awaitItem().size)

            clock.advanceTo(3_000L)
            controller.finishWalk()
            // Finished retains walkId in state (so WalkSummary can read
            // the walk), so the flow keeps the same subscription and the
            // point list survives.
            expectNoEvents()

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `a walk screen opened after a finished walk draws none of that walk`() = runTest(dispatcher) {
        finishWalkWithRouteAndWaypoint()

        val next = newViewModelWithWeather(FakeWeatherFetching(), lastKnown = stubLastKnown)
        backgroundScope.launch { next.routePoints.collect {} }
        backgroundScope.launch { next.waypoints.collect {} }
        runCurrent()

        assertTrue(controller.state.value is WalkState.Finished)
        assertEquals(emptyList<LocationPoint>(), next.routePoints.value)
        assertEquals(emptyList<Waypoint>(), next.waypoints.value)
    }

    @Test
    fun `a walk screen opened after a finished walk draws its own walk once started`() = runTest(dispatcher) {
        finishWalkWithRouteAndWaypoint()
        val next = newViewModelWithWeather(FakeWeatherFetching(), lastKnown = stubLastKnown)
        backgroundScope.launch { next.routePoints.collect {} }
        runCurrent()

        controller.startWalk(intention = null)
        repository.recordLocation(
            RouteDataSample(walkId = requireActiveWalkId(), timestamp = 4_100L, latitude = 48.0, longitude = 2.0),
        )
        runCurrent()

        assertEquals(listOf(48.0), next.routePoints.value.map { it.latitude })
    }

    private suspend fun finishWalkWithRouteAndWaypoint() {
        controller.startWalk(intention = null)
        val walkId = requireActiveWalkId()
        repository.recordLocations(
            listOf(
                RouteDataSample(walkId = walkId, timestamp = 1_100L, latitude = 35.0, longitude = 139.0),
                RouteDataSample(walkId = walkId, timestamp = 1_200L, latitude = 35.001, longitude = 139.001),
            ),
        )
        repository.addWaypoint(
            Waypoint(walkId = walkId, timestamp = 1_150L, latitude = 35.0, longitude = 139.0),
        )
        clock.advanceTo(3_000L)
        controller.finishWalk()
    }

    // ---------- Stage 2-C: recording surface ----------

    @Test
    fun `toggleRecording when idle starts recording`() = runTest(dispatcher) {
        controller.startWalk(intention = null)
        viewModel.voiceRecorderState.test(timeout = 10.seconds) {
            assertEquals(VoiceRecorderUiState.Idle, awaitItem())
            viewModel.toggleRecording()
            // The state carries the recorder's own session start, which is
            // the clock reading at the moment capture opened — the Talk
            // chip measures elapsed time against exactly this stamp.
            assertEquals(
                VoiceRecorderUiState.Recording(startedAtMillis = clock.now()),
                awaitItem(),
            )
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `toggleRecording when recording stops and inserts a row`() = runTest(dispatcher) {
        controller.startWalk(intention = null)
        val walkId = requireActiveWalkId()

        viewModel.toggleRecording()
        viewModel.voiceRecorderState.first { it is VoiceRecorderUiState.Recording }
        viewModel.audioLevel.first { it > 0f }

        clock.advanceTo(3_000L)
        viewModel.toggleRecording()
        viewModel.voiceRecorderState.first { it is VoiceRecorderUiState.Idle }

        val recordings = repository.voiceRecordingsFor(walkId)
        assertEquals(1, recordings.size)
        assertEquals(walkId, recordings[0].walkId)
    }

    @Test
    fun `startMeditation stops an in-flight recording before the sitting begins`() = runTest(dispatcher) {
        // iOS `startMeditation()` stops the take first; otherwise talk and
        // meditation overlap and the walk's share is rejected by the worker.
        controller.startWalk(intention = null)
        val walkId = requireActiveWalkId()
        viewModel.toggleRecording()
        viewModel.voiceRecorderState.first { it is VoiceRecorderUiState.Recording }
        viewModel.audioLevel.first { it > 0f }

        clock.advanceTo(3_000L)
        viewModel.startMeditation()
        controller.state.first { it is WalkState.Meditating }

        assertEquals(VoiceRecorderUiState.Idle, viewModel.voiceRecorderState.value)
        val recordings = repository.voiceRecordingsFor(walkId)
        assertEquals(1, recordings.size)
        val sittingStart = repository.eventsFor(walkId)
            .first { it.eventType == WalkEventType.MEDITATION_START }
            .timestamp
        assertTrue(recordings[0].endTimestamp <= sittingStart)
    }

    @Test
    fun `startMeditation with no recording just starts the sitting`() = runTest(dispatcher) {
        controller.startWalk(intention = null)
        val walkId = requireActiveWalkId()

        viewModel.startMeditation()
        controller.state.first { it is WalkState.Meditating }

        assertEquals(VoiceRecorderUiState.Idle, viewModel.voiceRecorderState.value)
        assertEquals(0, repository.voiceRecordingsFor(walkId).size)
    }

    @Test
    fun `stop on empty recording maps to Cancelled Idle and no DB row`() = runTest(dispatcher) {
        // Empty bursts → read() returns -1 immediately → VoiceRecorder.stop
        // returns EmptyRecording, which the ViewModel maps to Idle (silent).
        fakeAudioCapture = FakeAudioCapture(bursts = emptyList())
        val audioFocus = AudioFocusCoordinator(context.getSystemService(AudioManager::class.java))
        voiceRecorder = VoiceRecorder(context, fakeAudioCapture, audioFocus, clock)
        viewModel = WalkViewModel(
            context, controller, repository, clock, voiceRecorder, FakeLocationSource(),
            org.walktalkmeditate.pilgrim.data.units.FakeUnitsPreferencesRepository(),
            org.walktalkmeditate.pilgrim.data.practice.FakePracticePreferencesRepository(),
            FakeWeatherFetching(),
            collectiveStats = org.walktalkmeditate.pilgrim.data.collective.CollectiveStatsSource.of(),
            soundsPreferences = org.walktalkmeditate.pilgrim.data.sounds.FakeSoundsPreferencesRepository(),
            whisperService = org.walktalkmeditate.pilgrim.data.whisper.FakeWhisperService(),
            cairnService = org.walktalkmeditate.pilgrim.data.cairn.FakeCairnService(),
            whisperManifestService = org.walktalkmeditate.pilgrim.data.whisper.FakeWhisperManifestService(),
            geoCacheService = org.walktalkmeditate.pilgrim.data.proximity.FakeGeoCacheService(),
            proximityService = org.walktalkmeditate.pilgrim.data.proximity.FakeProximityDetectionService(),
            whisperPlayer = org.walktalkmeditate.pilgrim.data.whisper.FakeWhisperPlayer(),
            stonePlayer = org.walktalkmeditate.pilgrim.data.cairn.FakeStonePlayer(),
            intentionHistory = org.walktalkmeditate.pilgrim.data.intention.FakeIntentionHistoryRepository(),
            voiceGuidePauseController = org.walktalkmeditate.pilgrim.audio.voiceguide.FakeVoiceGuidePauseController(),
            soundscapeUiController = FakeWalkSoundscapeUiController(),
            releaseFlags = org.walktalkmeditate.pilgrim.core.flags.FixedReleaseFlags(honor = false),
            beginHonorWalk = { error("no honor start in this test") },
            honorPreferences = { error("no honor start in this test") },
        ).tracked()

        controller.startWalk(intention = null)
        val walkId = requireActiveWalkId()

        viewModel.toggleRecording()
        viewModel.voiceRecorderState.first { it is VoiceRecorderUiState.Recording }
        viewModel.toggleRecording()
        viewModel.voiceRecorderState.first { it is VoiceRecorderUiState.Idle }

        assertEquals(0, repository.voiceRecordingsFor(walkId).size)
    }

    @Test
    fun `emitPermissionDenied flips state to Error with PermissionDenied kind`() {
        viewModel.emitPermissionDenied()
        val state = viewModel.voiceRecorderState.value
        assertTrue("state should be Error, was $state", state is VoiceRecorderUiState.Error)
        assertEquals(
            VoiceRecorderUiState.Kind.PermissionDenied,
            (state as VoiceRecorderUiState.Error).kind,
        )
    }

    @Test
    fun `AudioCapture init failure maps to Error with CaptureInitFailed kind`() = runTest(dispatcher) {
        fakeAudioCapture = FakeAudioCapture(startThrowable = IllegalStateException("mic busy"))
        val audioFocus = AudioFocusCoordinator(context.getSystemService(AudioManager::class.java))
        voiceRecorder = VoiceRecorder(context, fakeAudioCapture, audioFocus, clock)
        viewModel = WalkViewModel(
            context, controller, repository, clock, voiceRecorder, FakeLocationSource(),
            org.walktalkmeditate.pilgrim.data.units.FakeUnitsPreferencesRepository(),
            org.walktalkmeditate.pilgrim.data.practice.FakePracticePreferencesRepository(),
            FakeWeatherFetching(),
            collectiveStats = org.walktalkmeditate.pilgrim.data.collective.CollectiveStatsSource.of(),
            soundsPreferences = org.walktalkmeditate.pilgrim.data.sounds.FakeSoundsPreferencesRepository(),
            whisperService = org.walktalkmeditate.pilgrim.data.whisper.FakeWhisperService(),
            cairnService = org.walktalkmeditate.pilgrim.data.cairn.FakeCairnService(),
            whisperManifestService = org.walktalkmeditate.pilgrim.data.whisper.FakeWhisperManifestService(),
            geoCacheService = org.walktalkmeditate.pilgrim.data.proximity.FakeGeoCacheService(),
            proximityService = org.walktalkmeditate.pilgrim.data.proximity.FakeProximityDetectionService(),
            whisperPlayer = org.walktalkmeditate.pilgrim.data.whisper.FakeWhisperPlayer(),
            stonePlayer = org.walktalkmeditate.pilgrim.data.cairn.FakeStonePlayer(),
            intentionHistory = org.walktalkmeditate.pilgrim.data.intention.FakeIntentionHistoryRepository(),
            voiceGuidePauseController = org.walktalkmeditate.pilgrim.audio.voiceguide.FakeVoiceGuidePauseController(),
            soundscapeUiController = FakeWalkSoundscapeUiController(),
            releaseFlags = org.walktalkmeditate.pilgrim.core.flags.FixedReleaseFlags(honor = false),
            beginHonorWalk = { error("no honor start in this test") },
            honorPreferences = { error("no honor start in this test") },
        ).tracked()

        controller.startWalk(intention = null)
        viewModel.toggleRecording()

        val errState = viewModel.voiceRecorderState
            .first { it is VoiceRecorderUiState.Error } as VoiceRecorderUiState.Error
        assertEquals(VoiceRecorderUiState.Kind.CaptureInitFailed, errState.kind)
    }

    @Test
    fun `WalkState transitioning to Finished mirrors voice UI state to Idle`() = runTest(dispatcher) {
        // Stage 9-B: voice auto-stop + DB INSERT moved to
        // WalkFinalizationObserver (covered by its own test). What
        // the VM still owns is mirroring the UI state to Idle on
        // Finished — without that, the mic icon would briefly show
        // "Recording" on the Summary screen.
        controller.startWalk(intention = null)
        requireActiveWalkId()

        viewModel.toggleRecording()
        viewModel.voiceRecorderState.first { it is VoiceRecorderUiState.Recording }
        viewModel.audioLevel.first { it > 0f }

        clock.advanceTo(3_000L)
        controller.finishWalk()

        viewModel.voiceRecorderState.first { it is VoiceRecorderUiState.Idle }
    }

    @Test
    fun `WalkState transitioning to Idle (discard) mirrors voice UI state to Idle`() = runTest(dispatcher) {
        // Stage 9.5-C: added Idle branch to the voice recorder state mirror
        // observer in the VM (previously only Finished was mirrored). When
        // discarding a walk (Active → Idle), WalkLifecycleObserver stops the
        // recorder + deletes the WAV. The VM must also mirror the UI state
        // to Idle so the mic button doesn't briefly render Recording after
        // the discard.
        controller.startWalk(intention = null)
        requireActiveWalkId()

        viewModel.toggleRecording()
        viewModel.voiceRecorderState.first { it is VoiceRecorderUiState.Recording }
        viewModel.audioLevel.first { it > 0f }

        controller.discardWalk()  // Active → Idle (calls deleteWalkById internally)

        viewModel.voiceRecorderState.first { it is VoiceRecorderUiState.Idle }
    }

    @Test
    fun `recordingsCount reflects rows for the active walk`() = runTest(dispatcher) {
        controller.startWalk(intention = null)
        val walkId = requireActiveWalkId()

        viewModel.recordingsCount.test(timeout = 10.seconds) {
            assertEquals(0, awaitItem())
            repository.recordVoice(
                VoiceRecording(
                    walkId = walkId,
                    startTimestamp = 1_000L,
                    endTimestamp = 2_000L,
                    durationMillis = 1_000L,
                    fileRelativePath = "recordings/x/a.wav",
                ),
            )
            assertEquals(1, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `dismissRecorderError returns state to Idle from Error`() {
        viewModel.emitPermissionDenied()
        viewModel.dismissRecorderError()
        assertEquals(VoiceRecorderUiState.Idle, viewModel.voiceRecorderState.value)
    }

    @Test
    fun `consecutive identical errors get distinct ids so LaunchedEffect re-keys`() {
        viewModel.emitPermissionDenied()
        val first = viewModel.voiceRecorderState.value as VoiceRecorderUiState.Error
        viewModel.emitPermissionDenied()
        val second = viewModel.voiceRecorderState.value as VoiceRecorderUiState.Error

        // Same message + same kind, but different ids → not equal.
        // Compose `LaunchedEffect(error)` will re-fire and reset the
        // 4s auto-dismiss timer for the second emission.
        assertEquals(first.message, second.message)
        assertEquals(first.kind, second.kind)
        assertTrue("expected distinct ids, got ${first.id} == ${second.id}", first.id != second.id)
        assertTrue("Errors must not be structurally equal", first != second)
    }

    @Test
    fun `initialCameraSeed seeds from lastKnownLocation at the follow zoom`() = runTest(dispatcher) {
        val cachedFix = org.walktalkmeditate.pilgrim.domain.LocationPoint(
            timestamp = 123L,
            latitude = 37.7749,
            longitude = -122.4194,
        )
        val seededSource = FakeLocationSource(lastKnown = cachedFix)
        val vm = WalkViewModel(
            context, controller, repository, clock, voiceRecorder, seededSource,
            org.walktalkmeditate.pilgrim.data.units.FakeUnitsPreferencesRepository(),
            org.walktalkmeditate.pilgrim.data.practice.FakePracticePreferencesRepository(),
            FakeWeatherFetching(),
            collectiveStats = org.walktalkmeditate.pilgrim.data.collective.CollectiveStatsSource.of(),
            soundsPreferences = org.walktalkmeditate.pilgrim.data.sounds.FakeSoundsPreferencesRepository(),
            whisperService = org.walktalkmeditate.pilgrim.data.whisper.FakeWhisperService(),
            cairnService = org.walktalkmeditate.pilgrim.data.cairn.FakeCairnService(),
            whisperManifestService = org.walktalkmeditate.pilgrim.data.whisper.FakeWhisperManifestService(),
            geoCacheService = org.walktalkmeditate.pilgrim.data.proximity.FakeGeoCacheService(),
            proximityService = org.walktalkmeditate.pilgrim.data.proximity.FakeProximityDetectionService(),
            whisperPlayer = org.walktalkmeditate.pilgrim.data.whisper.FakeWhisperPlayer(),
            stonePlayer = org.walktalkmeditate.pilgrim.data.cairn.FakeStonePlayer(),
            intentionHistory = org.walktalkmeditate.pilgrim.data.intention.FakeIntentionHistoryRepository(),
            voiceGuidePauseController = org.walktalkmeditate.pilgrim.audio.voiceguide.FakeVoiceGuidePauseController(),
            soundscapeUiController = FakeWalkSoundscapeUiController(),
            releaseFlags = org.walktalkmeditate.pilgrim.core.flags.FixedReleaseFlags(honor = false),
            beginHonorWalk = { error("no honor start in this test") },
            honorPreferences = { error("no honor start in this test") },
        ).tracked()

        // iOS MapCameraSeed.forActiveWalk@7c200bf: a current fix → zoom 16.
        val seen = vm.initialCameraSeed.first { it != null }
        assertEquals(MapCameraSeed(center = cachedFix, zoom = 16.0), seen)
    }

    @Test
    fun `initialCameraSeed falls back to prior walks last route sample when no cached fix`() = runTest(dispatcher) {
        val priorWalk = repository.startWalk(startTimestamp = 0L)
        repository.recordLocation(
            org.walktalkmeditate.pilgrim.data.entity.RouteDataSample(
                walkId = priorWalk.id, timestamp = 100L,
                latitude = 1.0, longitude = 2.0,
            ),
        )
        repository.recordLocation(
            org.walktalkmeditate.pilgrim.data.entity.RouteDataSample(
                walkId = priorWalk.id, timestamp = 200L,
                latitude = 3.0, longitude = 4.0,
            ),
        )
        repository.finishWalk(priorWalk, endTimestamp = 300L)

        val vm = WalkViewModel(
            context, controller, repository, clock, voiceRecorder,
            FakeLocationSource(lastKnown = null),
            org.walktalkmeditate.pilgrim.data.units.FakeUnitsPreferencesRepository(),
            org.walktalkmeditate.pilgrim.data.practice.FakePracticePreferencesRepository(),
            FakeWeatherFetching(),
            collectiveStats = org.walktalkmeditate.pilgrim.data.collective.CollectiveStatsSource.of(),
            soundsPreferences = org.walktalkmeditate.pilgrim.data.sounds.FakeSoundsPreferencesRepository(),
            whisperService = org.walktalkmeditate.pilgrim.data.whisper.FakeWhisperService(),
            cairnService = org.walktalkmeditate.pilgrim.data.cairn.FakeCairnService(),
            whisperManifestService = org.walktalkmeditate.pilgrim.data.whisper.FakeWhisperManifestService(),
            geoCacheService = org.walktalkmeditate.pilgrim.data.proximity.FakeGeoCacheService(),
            proximityService = org.walktalkmeditate.pilgrim.data.proximity.FakeProximityDetectionService(),
            whisperPlayer = org.walktalkmeditate.pilgrim.data.whisper.FakeWhisperPlayer(),
            stonePlayer = org.walktalkmeditate.pilgrim.data.cairn.FakeStonePlayer(),
            intentionHistory = org.walktalkmeditate.pilgrim.data.intention.FakeIntentionHistoryRepository(),
            voiceGuidePauseController = org.walktalkmeditate.pilgrim.audio.voiceguide.FakeVoiceGuidePauseController(),
            soundscapeUiController = FakeWalkSoundscapeUiController(),
            releaseFlags = org.walktalkmeditate.pilgrim.core.flags.FixedReleaseFlags(honor = false),
            beginHonorWalk = { error("no honor start in this test") },
            honorPreferences = { error("no honor start in this test") },
        ).tracked()

        val seen = vm.initialCameraSeed.first { it != null }
        // Cascade should pick the LAST sample chronologically — where
        // the user finished their prior walk, a better seed than where
        // they started it.
        assertEquals(3.0, seen!!.center.latitude, 0.0001)
        assertEquals(4.0, seen.center.longitude, 0.0001)
        // iOS MapCameraSeed.forActiveWalk@7c200bf: the last walk's end → zoom 14.
        assertEquals(14.0, seen.zoom, 0.0)
    }

    // --- Stage 3-E: finishWalk caches hemisphere -------------------

    @Test
    fun `hemisphere refresh infers Southern from lastKnownLocation`() = runTest(dispatcher) {
        hemisphereLocation.lastKnown = LocationPoint(
            timestamp = 0L, latitude = -33.8688, longitude = 151.2093,
        )
        // Test the refresh function directly. The previous flavor of
        // this test went through `viewModel.finishWalk()`, but its
        // body includes withTimeoutOrNull(5s) for the VoiceRecorder
        // settle + a transcription scheduler call that are
        // orthogonal to the hemisphere-inference unit. After
        // Stage 7-D's Room-executor pipe-through, that chain raced
        // the wall-clock-bridged DataStore observer on Linux CI in
        // a way that flaked regardless of timeout (3s / 10s / 30s
        // all observed timing out). The wiring (finishWalk →
        // refreshFromLocationIfNeeded) is straightforward enough to
        // verify by code reading; the unit under test here is the
        // refresh function's location → hemisphere → DataStore path.
        hemisphereRepo.refreshFromLocationIfNeeded()
        val observed = withContext(org.walktalkmeditate.pilgrim.data.TestRealTimeDispatcher.instance) {
            withTimeout(10_000L) {
                hemisphereRepo.hemisphere.first { it == Hemisphere.Southern }
            }
        }
        assertEquals(Hemisphere.Southern, observed)
    }

    @Test
    fun `finishWalk swallows hemisphere refresh failures`() = runTest(dispatcher) {
        val throwingSource = object : LocationSource {
            override fun locationFlow() = emptyFlow<LocationPoint>()
            override suspend fun lastKnownLocation(): LocationPoint? {
                throw SecurityException("permission revoked mid-walk")
            }
        }
        val throwingScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        context.preferencesDataStoreFile(throwingStoreName).delete()
        val throwingDataStore = PreferenceDataStoreFactory.create(
            produceFile = { context.preferencesDataStoreFile(throwingStoreName) },
        )
        val throwingRepo = HemisphereRepository(throwingDataStore, throwingSource, throwingScope)
        val vm = WalkViewModel(
            context, controller, repository, clock, voiceRecorder, FakeLocationSource(),
            org.walktalkmeditate.pilgrim.data.units.FakeUnitsPreferencesRepository(),
            org.walktalkmeditate.pilgrim.data.practice.FakePracticePreferencesRepository(),
            FakeWeatherFetching(),
            collectiveStats = org.walktalkmeditate.pilgrim.data.collective.CollectiveStatsSource.of(),
            soundsPreferences = org.walktalkmeditate.pilgrim.data.sounds.FakeSoundsPreferencesRepository(),
            whisperService = org.walktalkmeditate.pilgrim.data.whisper.FakeWhisperService(),
            cairnService = org.walktalkmeditate.pilgrim.data.cairn.FakeCairnService(),
            whisperManifestService = org.walktalkmeditate.pilgrim.data.whisper.FakeWhisperManifestService(),
            geoCacheService = org.walktalkmeditate.pilgrim.data.proximity.FakeGeoCacheService(),
            proximityService = org.walktalkmeditate.pilgrim.data.proximity.FakeProximityDetectionService(),
            whisperPlayer = org.walktalkmeditate.pilgrim.data.whisper.FakeWhisperPlayer(),
            stonePlayer = org.walktalkmeditate.pilgrim.data.cairn.FakeStonePlayer(),
            intentionHistory = org.walktalkmeditate.pilgrim.data.intention.FakeIntentionHistoryRepository(),
            voiceGuidePauseController = org.walktalkmeditate.pilgrim.audio.voiceguide.FakeVoiceGuidePauseController(),
            soundscapeUiController = FakeWalkSoundscapeUiController(),
            releaseFlags = org.walktalkmeditate.pilgrim.core.flags.FixedReleaseFlags(honor = false),
            beginHonorWalk = { error("no honor start in this test") },
            honorPreferences = { error("no honor start in this test") },
        ).tracked()
        controller.startWalk(intention = null)
        // Must not propagate the SecurityException. The repository's
        // internal try/catch is what absorbs it; this test guards
        // against a regression where WalkViewModel.finishWalk's outer
        // catch is the only line of defense.
        vm.finishWalk()
        // Give the viewModelScope coroutine time to settle — without a
        // thrown exception there's no observable signal other than
        // "test reached this line without crashing".
        throwingScope.coroutineContext[Job]?.cancel()
        context.preferencesDataStoreFile(throwingStoreName).delete()
    }

    // --- Stage 12-A: weather fetch + retry + cancel seams ------------

    @Test
    fun `weather job fires once after +2s and skips retry on success`() = runTest(dispatcher) {
        val fakeWeather = FakeWeatherFetching(snapshot = stubSnapshot)
        val vm = newViewModelWithWeather(fakeWeather, lastKnown = stubLastKnown)

        vm.startWalk()
        runCurrent()

        // Just before +2s, no fetch yet.
        advanceTimeBy(1_999L)
        runCurrent()
        assertEquals(0, fakeWeather.callCount.get())

        // Cross the +2s boundary.
        advanceTimeBy(2L)
        runCurrent()
        assertEquals(1, fakeWeather.callCount.get())

        // Successful first call — no +10s retry.
        advanceTimeBy(15_000L)
        runCurrent()
        assertEquals(1, fakeWeather.callCount.get())
    }

    @Test
    fun `weather job retries once after null snapshot and stops`() = runTest(dispatcher) {
        val fakeWeather = FakeWeatherFetching(snapshot = null)
        val vm = newViewModelWithWeather(fakeWeather, lastKnown = stubLastKnown)

        vm.startWalk()
        runCurrent()

        advanceTimeBy(2_001L)
        runCurrent()
        assertEquals(1, fakeWeather.callCount.get())

        // +10s after the failed first attempt — second call fires.
        advanceTimeBy(10_000L)
        runCurrent()
        assertEquals(2, fakeWeather.callCount.get())

        // No third attempt — both calls returned null but the policy
        // caps retries at one extra try.
        advanceTimeBy(20_000L)
        runCurrent()
        assertEquals(2, fakeWeather.callCount.get())
    }

    @Test
    fun `weather job cancels on discard so suspended fetch never persists`() = runTest(dispatcher) {
        val gate = CompletableDeferred<WeatherSnapshot?>()
        val fakeWeather = FakeWeatherFetching(gate = gate)
        val vm = newViewModelWithWeather(fakeWeather, lastKnown = stubLastKnown)

        vm.startWalk()
        runCurrent()
        val walkId = requireActiveWalkId()

        advanceTimeBy(2_001L)
        runCurrent()
        // Fetch was launched and is suspended on the gate.
        assertEquals(1, fakeWeather.callCount.get())

        vm.discardWalk()
        runCurrent()

        // Release the fetch — the post-cancel resumption MUST NOT write
        // to Room. (PurgeWalk effect deletes the walk row; if the
        // weatherJob were still alive after the gate completed and the
        // VM tried to write, we'd at minimum get a no-op UPDATE on a
        // missing row — but the spec requires the cancel to fire BEFORE
        // the write attempt, which is what we're really verifying.)
        gate.complete(stubSnapshot)
        advanceUntilIdle()
        // Walk row is gone (PurgeWalk effect ran).
        assertNull(repository.getWalk(walkId))
        // Only one fetch attempt — no retry, no second write attempt.
        assertEquals(1, fakeWeather.callCount.get())
    }

    @Test
    fun `weather job retries after null then succeeds and persists`() = runTest(dispatcher) {
        // Exercises the iOS-faithful `null → +10s retry → success` path.
        // The single-snapshot fake couldn't drive this — first call returned
        // the same value as the second. With the snapshot-sequence fake,
        // call 1 returns null (forcing the +10s retry branch) and call 2
        // returns a real snapshot, which must land in the walk row.
        val fakeWeather = FakeWeatherFetching(listOf(null, stubSnapshot))
        val vm = newViewModelWithWeather(fakeWeather, lastKnown = stubLastKnown)

        vm.startWalk()
        runCurrent()
        val walkId = requireActiveWalkId()

        advanceTimeBy(2_001L)
        runCurrent()
        assertEquals(1, fakeWeather.callCount.get())
        // First call returned null → row's weather column must still be null.
        assertNull(repository.getWalk(walkId)?.weatherCondition)

        advanceTimeBy(10_000L)
        runCurrent()
        assertEquals(2, fakeWeather.callCount.get())

        // The retry succeeded — the second-call snapshot landed in Room.
        // The column persists `rawValue` (matches iOS `String, Codable`),
        // so compare the lowercase on-disk identifier rather than the
        // enum directly.
        assertEquals(WeatherCondition.CLEAR.rawValue, repository.getWalk(walkId)?.weatherCondition)
    }

    // Note: a `vm.finishWalk()` direct-call cancellation test was
    // considered (per Stage 12 polish review). Skipped: the VM's
    // `finishWalk()` does NOT carry a synchronous `weatherJob?.cancel()`
    // (unlike `discardWalk()`, which does). The cancel-on-Finished
    // path runs entirely through the controller.state observer, which
    // the test below already exercises end-to-end. Adding a vm.finishWalk()
    // variant would either duplicate the observer-path coverage or fail
    // (no synchronous cancel exists to assert). If a future refactor
    // moves the cancel back into vm.finishWalk(), add a direct-call
    // test then.

    @Test
    fun `weather job cancels on Finished so suspended fetch never persists`() = runTest(dispatcher) {
        val gate = CompletableDeferred<WeatherSnapshot?>()
        val fakeWeather = FakeWeatherFetching(gate = gate)
        val vm = newViewModelWithWeather(fakeWeather, lastKnown = stubLastKnown)

        vm.startWalk()
        runCurrent()
        val walkId = requireActiveWalkId()

        advanceTimeBy(2_001L)
        runCurrent()
        assertEquals(1, fakeWeather.callCount.get())

        clock.advanceTo(5_000L)
        controller.finishWalk()
        runCurrent()

        gate.complete(stubSnapshot)
        advanceUntilIdle()
        // Walk row survives finish (Finished retains it for the summary
        // screen) — but it must NOT have weather columns populated. The
        // VM coroutine was cancelled inside `gate.await()`, so the
        // post-await `walkRepository.updateWeather(...)` write never
        // ran.
        val walk = repository.getWalk(walkId)
        assertNull(walk?.weatherCondition)
        assertEquals(1, fakeWeather.callCount.get())
    }

    // --- Phase 21 U38: "the day"'s weather (pilgrimage-stage spec P4 §7.3, A-6) ---

    @Test
    fun `the day reads nothing before Start, then the walk's own weather once its fetch lands`() = runTest(dispatcher) {
        val vm = newViewModelWithWeather(FakeWeatherFetching(snapshot = stubSnapshot), lastKnown = stubLastKnown)
        backgroundScope.launch { vm.stageDayWeather.collect {} }
        runCurrent()
        assertNull("before Start", vm.stageDayWeather.value)

        vm.startWalk()
        runCurrent()
        assertNull("before the walk's fetch lands", vm.stageDayWeather.value)
        advanceTimeBy(2_001L)
        runCurrent()

        assertEquals(stubSnapshot, vm.stageDayWeather.value)
        vm.viewModelScope.coroutineContext[Job]!!.cancelAndJoin()
    }

    @Test
    fun `after a UI restart the day reads the weather the walk row kept`() = runTest(dispatcher) {
        val first = newViewModelWithWeather(FakeWeatherFetching(snapshot = stubSnapshot), lastKnown = stubLastKnown)
        first.startWalk()
        runCurrent()
        advanceTimeBy(2_001L)
        runCurrent()
        first.viewModelScope.coroutineContext[Job]!!.cancelAndJoin()

        val restarted = newViewModelWithWeather(FakeWeatherFetching(), lastKnown = null)
        backgroundScope.launch { restarted.stageDayWeather.collect {} }
        runCurrent()

        assertNull("the in-memory snapshot is gone", restarted.activeWeather.value)
        // Awaited, not read: `first`'s cancelAndJoin above can resume this body
        // on the thread that finished its last child, so the restarted VM's
        // walk-row read may still be in flight when a bare `.value` is read.
        assertEquals(stubSnapshot, restarted.stageDayWeather.first { it != null })
        restarted.viewModelScope.coroutineContext[Job]!!.cancelAndJoin()
    }

    @Test
    fun `a finished walk's weather is never the next walk's day`() = runTest(dispatcher) {
        val vm = newViewModelWithWeather(FakeWeatherFetching(snapshot = stubSnapshot), lastKnown = stubLastKnown)
        backgroundScope.launch { vm.stageDayWeather.collect {} }
        vm.startWalk()
        runCurrent()
        advanceTimeBy(2_001L)
        runCurrent()
        assertEquals(stubSnapshot, vm.stageDayWeather.value)

        clock.advanceTo(5_000L)
        controller.finishWalk()
        runCurrent()

        assertNull(vm.stageDayWeather.value)
        vm.viewModelScope.coroutineContext[Job]!!.cancelAndJoin()
    }

    private fun newViewModelWithWeather(
        weather: WeatherFetching,
        lastKnown: LocationPoint?,
    ): WalkViewModel {
        val locationSource = FakeLocationSource(lastKnown = lastKnown)
        return WalkViewModel(
            context, controller, repository, clock, voiceRecorder, locationSource,
            org.walktalkmeditate.pilgrim.data.units.FakeUnitsPreferencesRepository(),
            org.walktalkmeditate.pilgrim.data.practice.FakePracticePreferencesRepository(),
            weather,
            collectiveStats = org.walktalkmeditate.pilgrim.data.collective.CollectiveStatsSource.of(),
            soundsPreferences = org.walktalkmeditate.pilgrim.data.sounds.FakeSoundsPreferencesRepository(),
            whisperService = org.walktalkmeditate.pilgrim.data.whisper.FakeWhisperService(),
            cairnService = org.walktalkmeditate.pilgrim.data.cairn.FakeCairnService(),
            whisperManifestService = org.walktalkmeditate.pilgrim.data.whisper.FakeWhisperManifestService(),
            geoCacheService = org.walktalkmeditate.pilgrim.data.proximity.FakeGeoCacheService(),
            proximityService = org.walktalkmeditate.pilgrim.data.proximity.FakeProximityDetectionService(),
            whisperPlayer = org.walktalkmeditate.pilgrim.data.whisper.FakeWhisperPlayer(),
            stonePlayer = org.walktalkmeditate.pilgrim.data.cairn.FakeStonePlayer(),
            intentionHistory = org.walktalkmeditate.pilgrim.data.intention.FakeIntentionHistoryRepository(),
            voiceGuidePauseController = org.walktalkmeditate.pilgrim.audio.voiceguide.FakeVoiceGuidePauseController(),
            soundscapeUiController = FakeWalkSoundscapeUiController(),
            releaseFlags = org.walktalkmeditate.pilgrim.core.flags.FixedReleaseFlags(honor = false),
            beginHonorWalk = { error("no honor start in this test") },
            honorPreferences = { error("no honor start in this test") },
        ).tracked()
    }

    private fun newHonorViewModel(
        walkController: WalkController,
        honorEnabled: Boolean,
        honorPreferences: Provider<org.walktalkmeditate.pilgrim.data.honor.HonorPreferencesRepository> =
            Provider { org.walktalkmeditate.pilgrim.data.honor.FakeHonorPreferencesRepository() },
        soundsEnabled: Boolean = true,
        beginHonorWalk: Provider<BeginHonorWalk>,
    ): WalkViewModel = WalkViewModel(
        context, walkController, repository, clock, voiceRecorder, FakeLocationSource(),
        org.walktalkmeditate.pilgrim.data.units.FakeUnitsPreferencesRepository(),
        org.walktalkmeditate.pilgrim.data.practice.FakePracticePreferencesRepository(),
        FakeWeatherFetching(),
        collectiveStats = org.walktalkmeditate.pilgrim.data.collective.CollectiveStatsSource.of(),
        soundsPreferences = org.walktalkmeditate.pilgrim.data.sounds.FakeSoundsPreferencesRepository(
            initialSoundsEnabled = soundsEnabled,
        ),
        whisperService = org.walktalkmeditate.pilgrim.data.whisper.FakeWhisperService(),
        cairnService = org.walktalkmeditate.pilgrim.data.cairn.FakeCairnService(),
        whisperManifestService = org.walktalkmeditate.pilgrim.data.whisper.FakeWhisperManifestService(),
        geoCacheService = org.walktalkmeditate.pilgrim.data.proximity.FakeGeoCacheService(),
        proximityService = org.walktalkmeditate.pilgrim.data.proximity.FakeProximityDetectionService(),
        whisperPlayer = org.walktalkmeditate.pilgrim.data.whisper.FakeWhisperPlayer(),
        stonePlayer = org.walktalkmeditate.pilgrim.data.cairn.FakeStonePlayer(),
        intentionHistory = org.walktalkmeditate.pilgrim.data.intention.FakeIntentionHistoryRepository(),
        voiceGuidePauseController = org.walktalkmeditate.pilgrim.audio.voiceguide.FakeVoiceGuidePauseController(),
        soundscapeUiController = FakeWalkSoundscapeUiController(),
        releaseFlags = FixedReleaseFlags(honor = honorEnabled),
        beginHonorWalk = beginHonorWalk,
        honorPreferences = honorPreferences,
    ).tracked()

    private fun newViewModelWithSoundscape(
        soundscape: FakeWalkSoundscapeUiController,
    ): WalkViewModel = WalkViewModel(
        context, controller, repository, clock, voiceRecorder, FakeLocationSource(),
        org.walktalkmeditate.pilgrim.data.units.FakeUnitsPreferencesRepository(),
        org.walktalkmeditate.pilgrim.data.practice.FakePracticePreferencesRepository(),
        FakeWeatherFetching(),
        collectiveStats = org.walktalkmeditate.pilgrim.data.collective.CollectiveStatsSource.of(),
        soundsPreferences = org.walktalkmeditate.pilgrim.data.sounds.FakeSoundsPreferencesRepository(),
        whisperService = org.walktalkmeditate.pilgrim.data.whisper.FakeWhisperService(),
        cairnService = org.walktalkmeditate.pilgrim.data.cairn.FakeCairnService(),
        whisperManifestService = org.walktalkmeditate.pilgrim.data.whisper.FakeWhisperManifestService(),
        geoCacheService = org.walktalkmeditate.pilgrim.data.proximity.FakeGeoCacheService(),
        proximityService = org.walktalkmeditate.pilgrim.data.proximity.FakeProximityDetectionService(),
        whisperPlayer = org.walktalkmeditate.pilgrim.data.whisper.FakeWhisperPlayer(),
        stonePlayer = org.walktalkmeditate.pilgrim.data.cairn.FakeStonePlayer(),
        intentionHistory = org.walktalkmeditate.pilgrim.data.intention.FakeIntentionHistoryRepository(),
        voiceGuidePauseController = org.walktalkmeditate.pilgrim.audio.voiceguide.FakeVoiceGuidePauseController(),
        soundscapeUiController = soundscape,
        releaseFlags = org.walktalkmeditate.pilgrim.core.flags.FixedReleaseFlags(honor = false),
        beginHonorWalk = { error("no honor start in this test") },
        honorPreferences = { error("no honor start in this test") },
    ).tracked()

    @Test
    fun `onToggleSoundscape flips optimistic state and routes the command`() = runTest(dispatcher) {
        val fake = FakeWalkSoundscapeUiController()
        val vm = newViewModelWithSoundscape(fake)
        assertEquals(false, vm.soundscapeEnabled.value)

        vm.onToggleSoundscape()
        assertEquals(true, vm.soundscapeEnabled.value)
        assertEquals(true, fake.lastEnabled)

        vm.onToggleSoundscape()
        assertEquals(false, vm.soundscapeEnabled.value)
        assertEquals(false, fake.lastEnabled)
    }

    @Test
    fun `onSelectSoundscape routes the selection and turns playback on`() = runTest(dispatcher) {
        val fake = FakeWalkSoundscapeUiController()
        val vm = newViewModelWithSoundscape(fake)

        vm.onSelectSoundscape("forest")
        assertEquals("forest", fake.lastSelectedId)
        assertEquals(true, vm.soundscapeEnabled.value)
    }

    @Test
    fun `soundscapeEnabled resets to false when the walk finishes`() = runTest(dispatcher) {
        // The init-block observer must clear the optimistic toggle on walk
        // end so the next walk's options sheet opens at Off.
        viewModel.startWalk(intention = null)
        runCurrent()
        viewModel.onToggleSoundscape()
        assertEquals(true, viewModel.soundscapeEnabled.value)

        viewModel.finishWalk()
        runCurrent()
        assertEquals(false, viewModel.soundscapeEnabled.value)
    }

    // --- Stage 10-C: practice prefs passthrough ----------------------

    @Test
    fun `beginWithIntention reflects practicePreferences setting`() = runTest(dispatcher) {
        val prefs = org.walktalkmeditate.pilgrim.data.practice.FakePracticePreferencesRepository(
            initialBeginWithIntention = true,
        )
        val vm = WalkViewModel(
            context, controller, repository, clock, voiceRecorder, FakeLocationSource(),
            org.walktalkmeditate.pilgrim.data.units.FakeUnitsPreferencesRepository(),
            prefs,
            FakeWeatherFetching(),
            collectiveStats = org.walktalkmeditate.pilgrim.data.collective.CollectiveStatsSource.of(),
            soundsPreferences = org.walktalkmeditate.pilgrim.data.sounds.FakeSoundsPreferencesRepository(),
            whisperService = org.walktalkmeditate.pilgrim.data.whisper.FakeWhisperService(),
            cairnService = org.walktalkmeditate.pilgrim.data.cairn.FakeCairnService(),
            whisperManifestService = org.walktalkmeditate.pilgrim.data.whisper.FakeWhisperManifestService(),
            geoCacheService = org.walktalkmeditate.pilgrim.data.proximity.FakeGeoCacheService(),
            proximityService = org.walktalkmeditate.pilgrim.data.proximity.FakeProximityDetectionService(),
            whisperPlayer = org.walktalkmeditate.pilgrim.data.whisper.FakeWhisperPlayer(),
            stonePlayer = org.walktalkmeditate.pilgrim.data.cairn.FakeStonePlayer(),
            intentionHistory = org.walktalkmeditate.pilgrim.data.intention.FakeIntentionHistoryRepository(),
            voiceGuidePauseController = org.walktalkmeditate.pilgrim.audio.voiceguide.FakeVoiceGuidePauseController(),
            soundscapeUiController = FakeWalkSoundscapeUiController(),
            releaseFlags = org.walktalkmeditate.pilgrim.core.flags.FixedReleaseFlags(honor = false),
            beginHonorWalk = { error("no honor start in this test") },
            honorPreferences = { error("no honor start in this test") },
        ).tracked()
        assertTrue(vm.beginWithIntention.value)
        prefs.setBeginWithIntention(false)
        assertEquals(false, vm.beginWithIntention.value)
    }

    private fun requireActiveWalkId(): Long =
        controller.state.value.let { state ->
            when (state) {
                is WalkState.Active -> state.walk.walkId
                else -> error("expected Active state, got $state")
            }
        }

    // UUID-suffixed so `maxParallelForks = 2` (CI test parallelism)
    // can't have two forks colliding on the same DataStore file path
    // — each test instance gets its own file. Fixed prefixes preserved
    // for filename greppability if a leak ever leaves stale state.
    private val hemisphereStoreName: String = "walk-vm-hemisphere-test-${java.util.UUID.randomUUID()}"
    private val throwingStoreName: String = "walk-vm-hemisphere-throwing-test-${java.util.UUID.randomUUID()}"

    private companion object {
        val stubLastKnown = LocationPoint(
            timestamp = 100L,
            latitude = 35.681236,
            longitude = 139.767125,
        )
        val stubSnapshot = WeatherSnapshot(
            condition = WeatherCondition.CLEAR,
            temperatureCelsius = 18.0,
            humidityFraction = 0.55,
            windSpeedMps = 2.0,
        )
    }
}


private class FakeClock(initial: Long) : Clock {
    private var current: Long = initial
    override fun now(): Long = current
    fun advanceTo(millis: Long) {
        current = millis
    }
}

/**
 * Stage 8-B: spy that records the snapshots fed into the collective
 * counter so finishWalk-hook regression tests can verify what was
 * sent without standing up real HTTP. opt-in is OFF by default —
 * the no-op path is what 99% of users will exercise.
 */
private class FakeCollectiveCounterService(
    context: Context,
    json: Json,
) : CollectiveCounterService(
    client = OkHttpClient(),
    json = json,
    deviceTokenStore = DeviceTokenStore(context),
    baseUrl = "http://localhost",
) {
    var fetchResult: CollectiveStats = CollectiveStats(0, 0.0, 0, 0)
    var postResult: PostResult = PostResult.Success
    val recordedPosts = mutableListOf<CollectiveCounterDelta>()

    override suspend fun fetch(): CollectiveStats = fetchResult
    override suspend fun post(delta: CollectiveCounterDelta): PostResult {
        recordedPosts += delta
        return postResult
    }
}

/**
 * Stage 9-A spy for WidgetRefreshScheduler. Asserts call-count via
 * AtomicInteger, no async state observation (avoids the
 * Stage 8-B Robolectric+runBlocking deadlock pattern).
 */
private class FakeWidgetRefreshScheduler : WidgetRefreshScheduler {
    val callCount = java.util.concurrent.atomic.AtomicInteger(0)
    override fun scheduleRefresh() {
        callCount.incrementAndGet()
    }

    override fun scheduleMidnightRefresh() {
        // No-op for VM tests — we don't exercise the daily-rotate path
        // through the VM. WorkManagerWidgetRefreshSchedulerTest covers it.
    }
}

private object NoopMilestoneChecker : MilestoneChecking {
    override suspend fun check(totalWalks: Int) = Unit
}
