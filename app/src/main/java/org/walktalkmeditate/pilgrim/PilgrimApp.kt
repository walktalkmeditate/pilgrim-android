// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim

import android.app.Application
import android.util.Log
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.mapbox.common.MapboxOptions
import dagger.hilt.android.HiltAndroidApp
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Provider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.walktalkmeditate.pilgrim.audio.MeditationBellObserver
import org.walktalkmeditate.pilgrim.audio.OrphanSweeperScheduler
import org.walktalkmeditate.pilgrim.audio.honor.ShareIdRedactingMedia3Logger
import org.walktalkmeditate.pilgrim.audio.voiceguide.VoiceGuideOrchestrator
import org.walktalkmeditate.pilgrim.core.emaki.EmakiShelf
import org.walktalkmeditate.pilgrim.core.flags.ReleaseFlags
import org.walktalkmeditate.pilgrim.core.ink.InkHomeKeeper
import org.walktalkmeditate.pilgrim.core.ink.InkScrollShelf
import org.walktalkmeditate.pilgrim.core.ink.InkWallKeeper
import org.walktalkmeditate.pilgrim.data.appearance.AppearancePreferencesRepository
import org.walktalkmeditate.pilgrim.data.collective.CollectiveRepoScope
import org.walktalkmeditate.pilgrim.data.collective.CollectiveRepository
import org.walktalkmeditate.pilgrim.data.collective.routes.CollectiveRouteCatalogService
import org.walktalkmeditate.pilgrim.data.launcher.IconSwitcher
import org.walktalkmeditate.pilgrim.data.sounds.SoundsPreferencesSeeder
import org.walktalkmeditate.pilgrim.data.soundscape.SoundscapeAutoDownloadObserver
import org.walktalkmeditate.pilgrim.data.units.UnitSystem
import org.walktalkmeditate.pilgrim.data.units.UnitsPreferencesRepository
import org.walktalkmeditate.pilgrim.data.voiceguide.VoiceGuideDownloadObserver
import org.walktalkmeditate.pilgrim.data.walk.WalkMetricsBackfillCoordinator
import org.walktalkmeditate.pilgrim.ui.ink.InkPreferences
import org.walktalkmeditate.pilgrim.ui.ink.papers
import org.walktalkmeditate.pilgrim.walk.InkHomecoming
import org.walktalkmeditate.pilgrim.walk.WalkCompanions
import org.walktalkmeditate.pilgrim.walk.WalkFinalizationObserver
import org.walktalkmeditate.pilgrim.walk.WalkFinalizationScope
import org.walktalkmeditate.pilgrim.walk.WalkLifecycleObserver
import org.walktalkmeditate.pilgrim.walk.WalkRecovery
import org.walktalkmeditate.pilgrim.walk.honor.HonorFinalizer
import org.walktalkmeditate.pilgrim.walk.seek.SeekOrchestrator
import org.walktalkmeditate.pilgrim.widget.InkHomeWidget

@HiltAndroidApp
class PilgrimApp : Application(), Configuration.Provider {

    // Every UI-only @Inject is wrapped in `Provider<T>` so the
    // tracker process (which early-returns from onCreate before any
    // .get() is called) never builds the underlying instance + its
    // downstream graph. Cuts tracker rss by ~30-60 MB of objects
    // (observer coroutine scopes, voice-guide / soundscape DataStore
    // subscriptions, ML Kit / Mapbox-init side effects). WorkManager's
    // configuration getter is one of the deferred consumers — tracker
    // never initializes WorkManager so workerFactory stays uninstantiated.
    @Inject lateinit var workerFactoryProvider: Provider<HiltWorkerFactory>
    @Inject lateinit var orphanSweeperSchedulerProvider: Provider<OrphanSweeperScheduler>

    /**
     * U6: iOS parity `MainCoordinator.init()`'s unconditional
     * `Task { @MainActor in ThreadsBackfill.runIfNeeded() }` — called on
     * every process start regardless of the toggle or battery state;
     * [org.walktalkmeditate.pilgrim.core.threads.ThreadsBackfillScheduler.ensureScheduled]'s
     * own KEEP-policy enqueue and [org.walktalkmeditate.pilgrim.core.threads.ThreadsBackfillWorker]'s
     * internal guards decide whether real work happens, not this call
     * site. Without it the backfill never runs at all.
     */
    @Inject lateinit var threadsBackfillSchedulerProvider:
        Provider<org.walktalkmeditate.pilgrim.core.threads.ThreadsBackfillScheduler>

    /**
     * E2 cold-start reconcile for the launcher-icon switcher. When the
     * user picks an icon, [IconSwitcher.switchTo] intentionally leaves
     * the previously-running alias enabled so the live MainActivity
     * task is not torn down (which would evict the user to the home
     * screen). That stale alias is reaped here on the next cold start,
     * where no activity task exists yet so disabling it is safe.
     */
    @Inject lateinit var iconSwitcherProvider: Provider<IconSwitcher>

    /**
     * First-launch defaults for bell + soundscape selections. iOS
     * mirrors this via `AppDelegate.swift:61-73`. Must run BEFORE
     * [meditationBellObserver] starts collecting so the start/end
     * bell ids are non-null on the first meditation transition.
     */
    @Inject lateinit var soundsPreferencesSeederProvider: Provider<SoundsPreferencesSeeder>

    /**
     * Referenced in [onCreate] to force Hilt to instantiate the
     * `@Singleton` observer at app start. Without the reference, the
     * binding is lazy and the observer's `init { scope.launch { ... } }`
     * block would never run — bells would silently not fire.
     */
    @Inject lateinit var meditationBellObserverProvider: Provider<MeditationBellObserver>

    /**
     * App-scoped auto-select observer for the voice-guide picker —
     * calls `selectIfUnset` when a pack transitions to Downloaded so
     * the first successful download becomes the active guide. Started
     * explicitly (like a service) rather than via `init { launch }`
     * so the subscription is visible + cancellable from the owning
     * Application class.
     */
    @Inject lateinit var voiceGuideDownloadObserverProvider: Provider<VoiceGuideDownloadObserver>

    /**
     * App-scoped orchestrator for voice-guide prompt playback.
     * Watches the walk controller's state + the selected pack and
     * spawns per-session scheduler coroutines that call the
     * `VoiceGuidePlayer` at the right moments. Same start-once,
     * runs-for-process-lifetime shape as the bell observer + download
     * observer above.
     */
    @Inject lateinit var voiceGuideOrchestratorProvider: Provider<VoiceGuideOrchestrator>

    /**
     * U18: sends the guide's prompt and the recorder's take to `:tracker`
     * as the walk audio gates, and re-sends both when the walk's gate
     * generation changes. Sends nothing with the release flag off.
     */
    @Inject lateinit var uiAudioGatePublisherProvider: Provider<org.walktalkmeditate.pilgrim.audio.walk.UiAudioGatePublisher>

    /**
     * App-scoped auto-download observer for soundscapes. Matches
     * iOS's behavior of downloading all soundscapes in the background
     * as soon as the manifest is fetched — users never need to tap
     * download in the picker. Kicks a manifest sync on start so fresh
     * installs begin downloading immediately.
     */
    @Inject lateinit var soundscapeAutoDownloadObserverProvider: Provider<SoundscapeAutoDownloadObserver>

    /**
     * U9: app-scoped seek session owner. Boots the seek engine from the
     * setup's pending session when a seek walk starts, routes engine
     * events to sonar/haptics/persistence/map, and implements "Seek
     * anew". Started explicitly (like the voice-guide orchestrator) so
     * the walk-state subscription is visible + cancellable. UI process
     * only — the engine and every sense it drives live here; the
     * `:tracker` FGS keeps recording regardless.
     */
    @Inject lateinit var seekOrchestratorProvider: Provider<SeekOrchestrator>

    /**
     * U25: sends the walker's sonar settings to a seek walk's session in
     * `:tracker`, which can't read them. Sends nothing with the release flag off.
     */
    @Inject lateinit var seekPreferencesPublisherProvider:
        Provider<org.walktalkmeditate.pilgrim.walk.seek.SeekPreferencesPublisher>

    /**
     * Stage 8-B: collective counter. Boot-time fetch warms the cached
     * stats blob so Settings renders aggregates instantly on first
     * navigation. The 216s in-memory TTL inside the repo prevents a
     * config-change re-fetch storm — Application.onCreate fires once
     * per process so this is the right hook (matches iOS AppDelegate).
     */
    @Inject lateinit var collectiveRepositoryProvider: Provider<CollectiveRepository>

    @Inject @CollectiveRepoScope lateinit var collectiveScopeProvider: Provider<CoroutineScope>

    /**
     * U3: collective route-catalog CDN refresh. Fire-and-forget off the
     * launch path, mirroring iOS AppDelegate's post-setup `syncIfNeeded`
     * family. The service awaits its own initial load internally, so the
     * cache/bootstrap tier can never be stomped by a fast response.
     */
    @Inject lateinit var collectiveRouteCatalogServiceProvider: Provider<CollectiveRouteCatalogService>

    /**
     * Stage 9-B: subscribes to `WalkController.state` and runs the
     * post-finish side-effect bundle (transcription scheduling,
     * hemisphere refresh, collective contribution) on
     * every transition to Finished. Centralizing here means the
     * notification-action Finish path gets the same finalize
     * orchestration as the in-app Finish path. Eager `@Inject` so the
     * `init { scope.launch { ... } }` block runs at app start.
     */
    @Inject lateinit var walkFinalizationObserverProvider: Provider<WalkFinalizationObserver>

    @Inject internal lateinit var inkHomeKeeperProvider: Provider<InkHomeKeeper>
    @Inject internal lateinit var inkPreferencesProvider: Provider<InkPreferences>
    @Inject internal lateinit var inkWallKeeperProvider: Provider<InkWallKeeper>
    @Inject internal lateinit var inkScrollShelfProvider: Provider<InkScrollShelf>
    @Inject internal lateinit var inkHomecomingProvider: Provider<InkHomecoming>
    @Inject internal lateinit var emakiShelfProvider: Provider<EmakiShelf>
    @Inject lateinit var appearancePreferencesProvider: Provider<AppearancePreferencesRepository>
    @Inject lateinit var unitsPreferencesProvider: Provider<UnitsPreferencesRepository>

    /**
     * Stage 9.5-C: voice-recorder auto-stop on every in-progress →
     * terminal transition (Active|Meditating → Idle|Finished).
     * Lives separately from [walkFinalizationObserver] because that
     * observer only fires on Finished — leaving the discardWalk path
     * (Active → Idle, parent walk row already cascade-deleted) with a
     * leaked recorder + a guaranteed FK-violation if it tried to
     * insert. Eager `@Inject` so the `init { scope.launch { ... } }`
     * block runs at app start.
     */
    @Inject lateinit var walkLifecycleObserverProvider: Provider<WalkLifecycleObserver>

    /**
     * U6: two of the [org.walktalkmeditate.pilgrim.core.threads.AutoTranscriptionSkipState]'s
     * five clear-sites (walk start, walk cancel/discard) — see that
     * observer's KDoc for the full five-site mapping. Same eager-
     * instantiation reasoning as [walkLifecycleObserverProvider]: without
     * this reference the `init { scope.launch { ... } }` block never runs.
     */
    @Inject lateinit var autoTranscriptionSkipClearObserverProvider:
        Provider<org.walktalkmeditate.pilgrim.walk.AutoTranscriptionSkipClearObserver>

    @Inject lateinit var walkRepositoryProvider: Provider<org.walktalkmeditate.pilgrim.data.WalkRepository>

    /**
     * Any Walk row whose `end_timestamp IS NULL` is a walk the OS killed
     * without going through the normal `finishWalk` path. Runs before the
     * first screen of a process ([open]) so the Path tab can show a
     * transient banner — iOS-parity recovery UX. `MainActivity` runs it
     * again for a later launch in the same process.
     */
    @Inject lateinit var walkRecoveryProvider: Provider<WalkRecovery>
    @Inject lateinit var walkTrackingWatchdogProvider: Provider<org.walktalkmeditate.pilgrim.walk.WalkTrackingWatchdog>

    /**
     * U17: after recovery, the launch retries every Honor step still
     * pending and sweeps staging no walk needs. Flag-gated, and off the
     * launch path on the finalization scope.
     */
    @Inject lateinit var releaseFlagsProvider: Provider<ReleaseFlags>
    @Inject lateinit var honorFinalizerProvider: Provider<HonorFinalizer>
    @Inject @WalkFinalizationScope lateinit var walkFinalizationScopeProvider: Provider<CoroutineScope>

    /**
     * Stage 11-A: drains stale walk-metrics cache columns for legacy
     * rows seeded NULL by MIGRATION_4_5 and for walks where the
     * finalize-hook crashed before invoking the cache. Started here so
     * the collector survives the whole process — `start()` is
     * idempotent (AtomicBoolean), so a re-call after a config change
     * is a safe no-op.
     */
    @Inject lateinit var walkMetricsBackfillCoordinatorProvider: Provider<WalkMetricsBackfillCoordinator>

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactoryProvider.get())
            .setMinimumLoggingLevel(Log.INFO)
            .build()

    override fun onCreate() {
        super.onCreate()
        // Both processes play shared voices, whose paths carry share ids.
        ShareIdRedactingMedia3Logger.install()
        // WalkTrackingService runs in the `:tracker` process (manifest
        // android:process=":tracker") so the UI process being OEM-killed
        // mid-walk no longer kills GPS tracking. The tracker process
        // instantiates its own PilgrimApp / Hilt graph; we skip every
        // UI-side init below so its rss stays lean (~50MB target vs
        // ~440MB in UI) and the eager observers don't double-fire side
        // effects across processes.
        //
        // Hilt's @AndroidEntryPoint Service still injects deps via the
        // per-process SingletonComponent — no PilgrimApp.onCreate side
        // effects are required for the service to operate.
        //
        // Even the Mapbox token init below is gated: tracker never
        // creates a MapView, so loading the Mapbox common SDK (which
        // happens transitively when [MapboxOptions] is touched) is
        // wasted rss there.
        if (!isMainProcess()) {
            Log.i(TAG, "onCreate: skipping UI inits in non-main process ${getProcessName()}")
            return
        }

        // Every `.get()` below forces Hilt to construct the underlying
        // singleton + its dependency graph. Tracker process early-
        // returned above, so it never reaches these calls and the
        // associated graph (observer coroutine scopes, voice-guide /
        // soundscape DataStore subscriptions, etc.) never instantiates
        // there — that's the rss savings.
        //
        // Only what a process without a screen needs. The wallpaper, the
        // hourly widget, the watchdog's alarm and a walk that ends in
        // `:tracker` start one as well. The rest waits in [open].

        // Force Hilt to instantiate the walk-finalization observer so
        // its `init { scope.launch { ... } }` block subscribes to the
        // controller state flow for the whole process.
        walkFinalizationObserverProvider.get()

        // A walk may begin and end without a screen, and the painted
        // widget shows it.
        val inkHome = inkHomeKeeperProvider.get()
        val inkHomeScope = walkFinalizationScopeProvider.get()
        inkHomeScope.launch {
            val walks = walkRepositoryProvider.get()
            val active = walks.observeActiveWalk().map { walk -> walk?.startTimestamp?.let(Instant::ofEpochMilli) }
            val finished = walks.observeAllWalks().map { all -> all.filter { it.endTimestamp != null }.map { it.id } }
            inkHome.follow(active, inkPreferencesProvider.get().isOn, finished) {
                walks.lastStart()?.let { InkHomeKeeper.Place(it.latitude, it.longitude) }
            }
        }
        InkHomeWidget.followPaper(this, inkHome, inkHomeScope)
        followScroll(inkHomeScope)
        inkHomeScope.launch(Dispatchers.IO) { InkHomeWidget.forgetNumbers(this@PilgrimApp) }

        // Force Hilt to instantiate the walk-lifecycle observer so
        // its `init { scope.launch { ... } }` block subscribes to the
        // controller state flow. Without this, voice auto-stop on the
        // discardWalk path (Active → Idle) silently fails.
        walkLifecycleObserverProvider.get()

        // U6: force Hilt to instantiate the skip-clear observer so its
        // `init { scope.launch { ... } }` block subscribes to the
        // controller state flow for the whole process.
        autoTranscriptionSkipClearObserverProvider.get()

        // The wallpaper drops what it holds of a walk that is forgotten,
        // whether or not anybody looks at it.
        inkHomeScope.launch { inkWallKeeperProvider.get().follow() }

        // Without a screen the walk's companions come only for a walk
        // that `:tracker` really records. See [WalkCompanions].
        inkHomeScope.launch {
            companions.awaitRecording(walkRepositoryProvider.get().observeActiveWalk()) {
                org.walktalkmeditate.pilgrim.service.WalkTrackingService.isFgsAlive(this@PilgrimApp)
            }
            withContext(Dispatchers.Main) {
                // The process before this one died in the middle of the walk, and its watch over the tracker goes on.
                if (companions.start()) walkTrackingWatchdogProvider.get().schedule()
            }
        }
    }

    /** The walk outside the app: what `:tracker` cannot read, and when the walker has been at home for long enough. */
    private fun followScroll(scope: CoroutineScope) {
        val isInk = inkPreferencesProvider.get().isOn
        scope.launch {
            val shelf = inkScrollShelfProvider.get()
            combine(isInk, appearancePreferencesProvider.get().appearanceMode, unitsPreferencesProvider.get().distanceUnits) { isOn, mode, units ->
                val (paper, darkPaper) = papers(mode)
                InkScrollShelf.Look(paper, darkPaper, isImperial = units == UnitSystem.Imperial).takeIf { isOn }
            }.collect { look -> if (look == null) shelf.hide() else shelf.show(look) }
        }
        scope.launch {
            val isWalking = walkRepositoryProvider.get().observeActiveWalk().map { it != null }
            inkHomecomingProvider.get().follow(isWalking, emakiShelfProvider.get().forgotten, isInk)
        }
    }

    private val companions = WalkCompanions(::startCompanions)

    private val hasOpened = AtomicBoolean(false)

    /**
     * The first Activity of this process is about to be created. Before
     * 2.3.0 all of this was in [onCreate], but the wallpaper, the hourly
     * widget and the watchdog start the process too, and they need neither
     * the network nor any of the sweeps, and must never end a walk
     * ([WalkRecovery]).
     *
     * @return false for every later one.
     */
    internal fun open(): Boolean {
        if (!hasOpened.compareAndSet(false, true)) return false
        // Mapbox reads the public access token (pk.xxx) here — the token
        // value is injected from local.properties at build time via
        // BuildConfig.MAPBOX_ACCESS_TOKEN. Empty token is accepted but
        // map tiles will fail to load; the placeholder map card handles
        // that visually until a valid token is configured.
        MapboxOptions.accessToken = BuildConfig.MAPBOX_ACCESS_TOKEN

        // First, or a walk that is over would still seem to go on for everything below.
        walkRecoveryProvider.get().recover()

        orphanSweeperSchedulerProvider.get().scheduleDaily()

        // U6: unconditional on every process start — the scheduler's KEEP
        // policy dedupes a redundant call while a sweep is already
        // enqueued/running, and the worker's own toggle/battery/
        // completion guards decide whether real work happens.
        threadsBackfillSchedulerProvider.get().ensureScheduled()

        companions.start()

        // Start the voice-guide auto-select observer for the app's
        // process lifetime. Its collection on `catalog.packStates`
        // lives on `VoiceGuideCatalogScope`, so no per-screen tether.
        voiceGuideDownloadObserverProvider.get().start()

        // Start the soundscape auto-download observer. Triggers a
        // manifest sync and enqueues background downloads for any
        // soundscape assets not already on disk (iOS parity).
        soundscapeAutoDownloadObserverProvider.get().start()

        // U3: refresh the collective route catalog once per process —
        // Application.onCreate matches iOS AppDelegate's once-per-launch
        // semantics, and the service's CAS dedup makes re-entry a no-op.
        collectiveRouteCatalogServiceProvider.get().syncIfNeeded()

        // Stage 8-B: warm the collective-counter cache once per
        // process. fetchIfStale is TTL-gated so a re-launch within
        // 216s is a no-op.
        val collectiveRepository = collectiveRepositoryProvider.get()
        collectiveScopeProvider.get().launch {
            try {
                collectiveRepository.fetchIfStale()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                Log.w(TAG, "boot fetchIfStale failed", t)
            }
        }

        // Stage 11-A: arm the cache backfill coordinator. Idempotent
        // start() — re-invocation is a no-op via AtomicBoolean.
        walkMetricsBackfillCoordinatorProvider.get().start()

        // After recovery, whether it ran or a live :tracker walk skipped
        // it: runAtLaunch only finishes walks already finished and keeps
        // the staging of any walk still on.
        if (releaseFlagsProvider.get().honor) {
            val honorFinalizer = honorFinalizerProvider.get()
            walkFinalizationScopeProvider.get().launch { honorFinalizer.runAtLaunch() }
        }

        // E2: reap any launcher alias left enabled by an in-place icon
        // switch in a previous session. Deferred to AFTER stale-walk
        // recovery so the controller's state is settled, then skipped
        // entirely while a walk is in progress: when the OS revives a
        // backgrounded long walk's process, churning launcher aliases on
        // every restart force-cycles the alias the user is mid-walk
        // under. recoverStaleWalks() finalizes any orphan walk to
        // Finished/Idle, so a remaining in-progress state here means the
        // process is genuinely hosting a live walk — leave the launcher
        // alone. IconSwitcher.reconcile()'s own current==persisted
        // no-op guard is the primary churn defense (covers the dominant
        // case even when this in-progress check can't); this gate adds
        // belt-and-braces for the live-walk window. setComponentEnabled
        // can throw SecurityException on hardened ROMs — swallow so a
        // fresh install still boots.
        // Under the :tracker process split, walkController.state in the
        // UI process derives from Room asynchronously — `.value` is
        // Idle until the first Room emission lands. The icon-reconcile
        // gate needs a stable answer, so probe Room directly via the
        // same blocking pattern recoverStaleWalks uses. `recoverStaleWalks`
        // above has already finalized any orphan walk, so any walk
        // still in `getActiveWalk()` is live in :tracker, or about to be.
        val activeWalk = runBlocking {
            walkRepositoryProvider.get().getActiveWalk()
        }
        val walkInProgress = activeWalk != null
        // Arm the watchdog on every cold launch where a walk is in
        // progress — covers the case where the UI process was o-killed
        // mid-walk, the FGS is still alive in :tracker or on its way
        // back, and the new UI process needs to resume watchdog duty.
        // Idempotent; cancels any prior schedule first.
        if (walkInProgress) {
            walkTrackingWatchdogProvider.get().schedule()
        } else {
            walkTrackingWatchdogProvider.get().cancel()
        }
        if (walkInProgress) {
            Log.i(TAG, "icon reconcile skipped: walk in progress")
        } else {
            try {
                iconSwitcherProvider.get().reconcile()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                Log.w(TAG, "icon reconcile failed", t)
            }
        }
        return true
    }

    private fun startCompanions() {
        // Seed bell + soundscape selection defaults on first launch
        // so MeditationBellObserver's null-id "None" guard doesn't
        // silence a fresh install. runBlocking matches the
        // recoverStaleWalks precedent — single DataStore.edit, <50ms.
        try {
            runBlocking {
                soundsPreferencesSeederProvider.get().seedDefaultsIfNeeded()
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            Log.w(TAG, "seedDefaultsIfNeeded failed", t)
        }

        // Force Hilt to instantiate the bell observer so its `init`
        // block subscribes to the walk-state flow for the whole app
        // process. Without this reference the `@Singleton` binding
        // stays lazy and bells silently don't fire.
        meditationBellObserverProvider.get()

        // The audio gates first, so the first prompt's level has a
        // publisher listening; a no-op with the release flag off.
        uiAudioGatePublisherProvider.get().start()

        // Start the voice-guide playback orchestrator. Observes the
        // walk-state flow + selected-pack flow and drives the player
        // via per-session scheduler coroutines on VoiceGuidePlaybackScope.
        voiceGuideOrchestratorProvider.get().start()

        // Start the seek orchestrator (U9). Observes the walk-state flow
        // and boots/tears down the seek engine per session; wander walks
        // cost one no-op state check per transition.
        seekOrchestratorProvider.get().start()
        seekPreferencesPublisherProvider.get().start()

        // The soundscape playback orchestrator is NOT started here. It
        // runs in the :tracker process (WalkTrackingService) so the
        // ambient loop survives a UI-process o-kill mid-meditation;
        // starting it here too would loop two ExoPlayers on the same
        // file whenever both processes are alive. (Auto-download below
        // stays in the UI process — downloads are UI-driven, anytime.)
    }

    /**
     * Identify the process this Application instance is running in.
     * `:tracker` (WalkTrackingService) gets a process name distinct
     * from the main UI process; gating PilgrimApp's UI-side inits on
     * this saves rss + avoids cross-process double-firing of eager
     * observers.
     *
     * [Application.getProcessName] is API 28+, matching our minSdk 28
     * — no fallback path needed.
     */
    private fun isMainProcess(): Boolean = getProcessName() == packageName

    /**
     * Drop the Coil image-memory cache when the system signals the UI
     * is off-screen / under pressure. Pinned-photo thumbnails on the
     * Walk Summary reliquary easily reach 10-50 MB each in cache; on a
     * long backgrounded walk that bloats `rss` and makes the process
     * a juicier target for OxygenOS's RAM manager (`o-kill(6)` —
     * killed walk 16 at 24:18 with rss=445 MB even with battery
     * exemption granted). Mapbox v11 manages its own MapView/tile
     * lifecycle via the host Lifecycle; Coil doesn't auto-trim on
     * background. The location FGS keeps tracking either way.
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        Log.i(TAG, "onTrimMemory level=$level")
        if (level >= TRIM_MEMORY_BACKGROUND) {
            runCatching {
                coil3.SingletonImageLoader.get(this).memoryCache?.clear()
            }.onFailure { Log.w(TAG, "Coil memory cache clear failed", it) }
        }
    }

    private companion object {
        const val TAG = "PilgrimApp"
    }
}
