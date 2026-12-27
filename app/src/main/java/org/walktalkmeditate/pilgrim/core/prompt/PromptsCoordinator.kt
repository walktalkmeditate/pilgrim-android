// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.prompt

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.compose.ui.graphics.vector.ImageVector
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.walktalkmeditate.pilgrim.core.celestial.CelestialSnapshot
import org.walktalkmeditate.pilgrim.core.celestial.CelestialSnapshotCalc
import org.walktalkmeditate.pilgrim.core.celestial.MoonCalc
import org.walktalkmeditate.pilgrim.core.celestial.Planet
import org.walktalkmeditate.pilgrim.core.flags.ReleaseFlags
import org.walktalkmeditate.pilgrim.core.prompt.voices.CustomPromptStyleVoice
import org.walktalkmeditate.pilgrim.core.threads.ThreadsAnalysisEnvironment
import org.walktalkmeditate.pilgrim.core.threads.ThreadsDossierBuilder
import org.walktalkmeditate.pilgrim.data.WalkRepository
import org.walktalkmeditate.pilgrim.data.entity.AltitudeSample
import org.walktalkmeditate.pilgrim.data.entity.RouteDataSample
import org.walktalkmeditate.pilgrim.data.entity.VoiceRecording
import org.walktalkmeditate.pilgrim.data.entity.Walk
import org.walktalkmeditate.pilgrim.data.entity.WalkEvent
import org.walktalkmeditate.pilgrim.data.entity.WalkPhoto
import org.walktalkmeditate.pilgrim.data.entity.Waypoint
import org.walktalkmeditate.pilgrim.data.honor.pilgrimage.PilgrimagePackageManager
import org.walktalkmeditate.pilgrim.data.practice.PracticePreferencesRepository
import org.walktalkmeditate.pilgrim.data.practice.ZodiacSystem
import org.walktalkmeditate.pilgrim.data.units.UnitSystem
import org.walktalkmeditate.pilgrim.data.units.UnitsPreferencesRepository
import org.walktalkmeditate.pilgrim.data.walk.AltitudeCalculator
import org.walktalkmeditate.pilgrim.data.walk.WalkMetricsMath
import org.walktalkmeditate.pilgrim.data.walk.deriveActivityIntervals
import org.walktalkmeditate.pilgrim.data.weather.WeatherCondition
import org.walktalkmeditate.pilgrim.domain.LocationPoint
import org.walktalkmeditate.pilgrim.domain.haversineMeters
import org.walktalkmeditate.pilgrim.domain.honor.HonorWayKind
import org.walktalkmeditate.pilgrim.domain.honor.WayStage
import org.walktalkmeditate.pilgrim.honor.HonorWalkRecords

/**
 * Single-entry-point facade for the Stage 13-XZ AI Prompts surface.
 *
 * Aggregates every dependency the post-walk prompts pipeline needs —
 * [WalkRepository] sub-fetches, [CustomPromptStyleStore] hot StateFlow,
 * [PhotoContextAnalyzer] (cached), [PromptGeocoder] (rate-limited),
 * [PromptGenerator] (built-in + custom voices), and the practice / units
 * preference reads — so the consuming `WalkSummaryViewModel` (Task 12)
 * gains one constructor parameter rather than six.
 *
 * `buildContext` orchestrates the full [ActivityContext] in parallel
 * via `coroutineScope` + `async`, then runs geocoding (rate-limited),
 * photo analysis (cached), and recent-walk-snippet aggregation. Per-walk
 * celestial / lunar / weather fields are pre-formatted inline so the
 * downstream [PromptAssembler] stays a pure-string composer.
 *
 * `generateAll` returns the six built-in prompts plus one prompt per
 * persisted [CustomPromptStyle], in the order the styles store reports
 * them.
 *
 * **Custom-icon resolution.** [resolveCustomPromptIcon] (in
 * `core/prompt/CustomPromptIcons.kt`) maps a [CustomPromptStyle.icon]
 * key (an iOS SF Symbol name persisted across platforms) to a Material
 * [ImageVector] for rendering on Android. The coordinator hands this
 * resolver to [PromptGenerator.generateCustom] so each generated prompt
 * carries the correct icon when surfaced by the listing / detail UI.
 */
@Singleton
open class PromptsCoordinator internal constructor(
    private val repository: WalkRepository,
    private val customStyleStore: CustomPromptStyleStore,
    private val photoContextAnalyzer: PhotoContextAnalyzer,
    private val geocoder: PromptGeocoder,
    private val promptGenerator: PromptGenerator,
    private val practicePreferences: PracticePreferencesRepository,
    private val unitsPreferences: UnitsPreferencesRepository,
    @ApplicationContext private val appContext: Context,
    /**
     * U9: the dossier builder consulted once per [buildContext] call.
     * [ThreadsDossierBuilder.build] already gates itself on the
     * `threadsAfterWalks` toggle and returns `null` on any content
     * shortfall — [buildContext] additionally swallows any THROWN
     * failure (silent-failure, matching iOS's own "a call site that
     * forgets the bundle ships a dossier-less prompt, never an error").
     */
    private val threadsDossierBuilder: ThreadsDossierBuilder,
    /**
     * U9: language detection over the joined transcript, feeding
     * [ActivityContext.detectedLanguageCode] — the single resolution
     * point [generateAll] threads into every prompt style via
     * [PromptGenerator.resolvedDerivations] (BEH-77: derived once,
     * reused across every style).
     */
    private val mlKitLanguageIdClient: MlKitLanguageIdClient,
    /**
     * Installs [org.walktalkmeditate.pilgrim.core.threads.TranscriptNlp] /
     * [org.walktalkmeditate.pilgrim.core.threads.VaderSentiment] before
     * [buildContext] hands back a context [generateAll] will run
     * [AttentionDirectives.detect] against. That detector is deliberately
     * toggle-independent (the recurring-word / intention-echo directives
     * fire regardless of [org.walktalkmeditate.pilgrim.core.threads.ThreadsPreferencesRepository.threadsAfterWalks]),
     * so it cannot rely on [threadsDossierBuilder]'s own internal install —
     * that one only runs on a toggle-ON, cache-miss, English recording,
     * leaving three real gaps this call closes: toggle OFF, an
     * all-cache-hit walk after a process restart, and an all-non-English
     * history.
     */
    private val threadsAnalysisEnvironment: ThreadsAnalysisEnvironment,
    /** Honor reads as a practice only with the release flag on (AE12). */
    private val releaseFlags: ReleaseFlags,
    /** Fills an honor walk's story with its Way's title, as iOS's prompt screen does from the Ways store. */
    private val honorWalkRecords: HonorWalkRecords,
    /**
     * The route on the phone, for a stage's route name: the package
     * manager's read-only lookup, which gives `installed()`'s answer
     * without finishing an interrupted Replace (owner decision 11; that
     * cleanup is the launch's and the route page's). Asked only for a stage.
     */
    private val installedRoute: suspend () -> PilgrimagePackageManager.Installed?,
    /**
     * CPU-bound dispatcher for the [buildContext] orchestration. The body
     * does CPU work (per-sample haversine for `routeSpeeds`, celestial /
     * lunar math, recent-walk snippet truncation) that would otherwise
     * block Main when called from `viewModelScope.launch` (which defaults
     * to Main). Suspend Room calls + the geocoder's own
     * `withContext(Dispatchers.IO)` already hop off this dispatcher
     * internally, so [Dispatchers.Default] is correct for the orchestration
     * itself.
     *
     * [generateAll] hops on the same dispatcher for the same reason:
     * [AttentionDirectives.detect] runs several full lemmatization passes
     * over the walk's transcripts, and it reaches Main through the exact
     * `viewModelScope.launch` path above. The hop lives here rather than at
     * each ViewModel call site so a future caller cannot reintroduce the
     * regression by forgetting it.
     *
     * Production wires [Dispatchers.Default] via the [Inject]-annotated
     * secondary constructor; tests pass a `TestDispatcher` so virtual time
     * stays deterministic.
     */
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {

    /**
     * Hilt-only constructor — Dagger does not honor Kotlin default
     * parameter values, so the test-seam parameter above can't be the
     * `@Inject` entry point. Production reaches the same default through
     * this constructor; tests use the `internal` primary constructor
     * directly.
     */
    @Inject
    constructor(
        repository: WalkRepository,
        customStyleStore: CustomPromptStyleStore,
        photoContextAnalyzer: PhotoContextAnalyzer,
        geocoder: PromptGeocoder,
        promptGenerator: PromptGenerator,
        practicePreferences: PracticePreferencesRepository,
        unitsPreferences: UnitsPreferencesRepository,
        @ApplicationContext appContext: Context,
        threadsDossierBuilder: ThreadsDossierBuilder,
        mlKitLanguageIdClient: MlKitLanguageIdClient,
        threadsAnalysisEnvironment: ThreadsAnalysisEnvironment,
        releaseFlags: ReleaseFlags,
        honorWalkRecords: HonorWalkRecords,
        packages: Provider<PilgrimagePackageManager>,
    ) : this(
        repository = repository,
        customStyleStore = customStyleStore,
        photoContextAnalyzer = photoContextAnalyzer,
        geocoder = geocoder,
        promptGenerator = promptGenerator,
        practicePreferences = practicePreferences,
        unitsPreferences = unitsPreferences,
        appContext = appContext,
        threadsDossierBuilder = threadsDossierBuilder,
        mlKitLanguageIdClient = mlKitLanguageIdClient,
        threadsAnalysisEnvironment = threadsAnalysisEnvironment,
        releaseFlags = releaseFlags,
        honorWalkRecords = honorWalkRecords,
        installedRoute = { packages.get().installedRoute() },
        defaultDispatcher = Dispatchers.Default,
    )

    /** Hot StateFlow surface from the underlying store. */
    open val customStyles: StateFlow<List<CustomPromptStyle>> get() = customStyleStore.styles

    /**
     * Build the full [ActivityContext] for [walkId] — orchestrates every
     * sub-fetch (location samples, recordings, events, waypoints,
     * photos, photo analysis, geocoding, recent-walk snippets, celestial
     * snapshot, lunar phase) and pre-formats the weather string.
     *
     * Returns null when no walk row exists for [walkId].
     */
    open suspend fun buildContext(
        walkId: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): ActivityContext? = withContext(defaultDispatcher) {
        // Unconditional, ahead of everything else in this function: see
        // threadsAnalysisEnvironment's KDoc above for the three gaps this
        // closes (toggle off, warm-cache-after-restart, all-non-English).
        threadsAnalysisEnvironment.ensureInstalled()

        val walk = repository.getWalk(walkId) ?: return@withContext null

        val fetches = coroutineScope {
            val samplesAsync = async { repository.locationSamplesFor(walkId) }
            val recordingsAsync = async { repository.voiceRecordingsFor(walkId) }
            val waypointsAsync = async { repository.waypointsFor(walkId) }
            val photosAsync = async { repository.photosFor(walkId) }
            val eventsAsync = async { repository.walkEventsFor(walkId) }
            val altitudesAsync = async { repository.altitudeSamplesFor(walkId) }
            val recentAsync = async {
                repository.recentFinishedWalksBefore(walk.startTimestamp, RECENT_WALKS_LOOKBACK)
            }
            SubFetches(
                locationSamples = samplesAsync.await(),
                recordings = recordingsAsync.await(),
                waypoints = waypointsAsync.await(),
                photos = photosAsync.await(),
                events = eventsAsync.await(),
                altitudeSamples = altitudesAsync.await(),
                recentWalks = recentAsync.await(),
            )
        }
        val locationSamples = fetches.locationSamples
        val recordings = fetches.recordings
        val waypoints = fetches.waypoints
        val photos = fetches.photos
        val recentWalksRaw = fetches.recentWalks

        val routeSamples = locationSamples.toRouteSamples()
        val placeNames = geocodePlaceNames(locationSamples)
        val photoContexts = analyzePhotos(photos, routeSamples)
        // Sittings come from the walk's events (#223), in start order like
        // iOS's `sorted { $0.startDate < $1.startDate }`.
        val meditationContexts = deriveActivityIntervals(
            events = fetches.events,
            walkId = walkId,
            closeAt = walk.endTimestamp,
        )
            .map { interval ->
                MeditationContext(
                    startDate = interval.startTimestamp,
                    endDate = interval.endTimestamp,
                    durationSeconds = (interval.endTimestamp - interval.startTimestamp) / 1000L,
                )
            }
        val recordingContexts = recordings.map { recording ->
            RecordingContext(
                uuid = recording.uuid,
                timestamp = recording.startTimestamp,
                startCoordinate = RouteSampleProjection.closestCoordinate(routeSamples, recording.startTimestamp),
                endCoordinate = RouteSampleProjection.closestCoordinate(routeSamples, recording.endTimestamp),
                wordsPerMinute = recording.wordsPerMinute,
                text = recording.transcription.orEmpty(),
            )
        }
        val waypointContexts = waypoints.mapNotNull { wp ->
            val label = wp.label ?: return@mapNotNull null
            WaypointContext(
                label = label,
                icon = wp.icon,
                timestamp = wp.timestamp,
                coordinate = LatLng(wp.latitude, wp.longitude),
            )
        }
        val recentSnippets = recentWalkSnippets(recentWalksRaw, zone)
        val celestialEnabled = practicePreferences.celestialAwarenessEnabled.value
        val zodiacSystem = practicePreferences.zodiacSystem.value
        val celestial = if (celestialEnabled) {
            CelestialSnapshotCalc.snapshot(walk.startTimestamp, zone, zodiacSystem)
        } else {
            null
        }
        val lunarPhase = MoonCalc.moonPhase(Instant.ofEpochMilli(walk.startTimestamp))
        val imperial = unitsPreferences.distanceUnits.value == UnitSystem.Imperial
        val weather = ContextFormatter.formatWeather(walk, weatherLabelResolver(), imperial)
        val routeSpeeds = computeRouteSpeeds(locationSamples)
        val practice = WalkPracticeModel.practice(fetches.events, releaseFlags.honor)
        // iOS `PromptListView.practice` (`PromptListView.swift:226-236@7c200bf`):
        // the Way costs a store read, and only for an honor walk.
        val honorStory = practice.honorStory?.let { story ->
            val way = honorWalkRecords.record(walkId, walk.uuid).way
            val stage = way?.stage
            story.copy(
                wayTitle = way?.title,
                routeName = stage?.let { routeName(it) },
                stageLabel = stage?.let { "stage ${it.index + 1} of ${it.count}" },
                isOwnWalk = way?.kind == HonorWayKind.OWN,
            )
        }
        val pauses = pauseContexts(walk, fetches.events)
        val (ascent, descent) = AltitudeCalculator.computeAscentDescent(fetches.altitudeSamples)
        val threadsDossier = buildThreadsDossierSafely(walkId)
        val detectedLanguageCode = if (recordingContexts.isEmpty()) {
            null
        } else {
            detectLanguageSafely(recordingContexts.joinToString(separator = " ") { it.text })
        }

        return@withContext ActivityContext(
            recordings = recordingContexts,
            meditations = meditationContexts,
            durationSeconds = WalkMetricsMath.computeActiveDurationSeconds(walk, fetches.events),
            distanceMeters = walk.distanceMeters ?: 0.0,
            startTimestamp = walk.startTimestamp,
            placeNames = placeNames,
            routeSpeeds = routeSpeeds,
            recentWalkSnippets = recentSnippets,
            intention = walk.intention,
            waypoints = waypointContexts,
            weather = weather,
            lunarPhase = lunarPhase,
            celestial = celestial,
            photoContexts = photoContexts,
            narrativeArc = if (photoContexts.isEmpty()) null else NarrativeArc.EMPTY,
            mode = practice.mode,
            seekStory = practice.seekStory,
            pauses = pauses,
            ascentMeters = ascent,
            descentMeters = descent,
            threadsDossier = threadsDossier,
            detectedLanguageCode = detectedLanguageCode,
            honorStory = honorStory,
        )
    }

    /**
     * iOS `routeName(for:)` (`PromptListView.swift:239-246@7c200bf`): the
     * route's own name while its package is the one on the phone, else the
     * slug the stage carries, so the journal still names the route after
     * the package is removed. With two routes mid-Replace, the lookup's
     * first may be the other one, and the slug is said (P3 §15).
     */
    private suspend fun routeName(stage: WayStage): String =
        installedRoute()?.takeIf { it.routeId == stage.routeId }?.route?.name ?: stage.routeId

    /**
     * Silent-failure by design (matching [ThreadsDossierBuilder.build]'s
     * own "no bundle → no error, just no block" shape): any THROWN
     * failure here must not break the rest of prompt-context assembly —
     * a walker never sees "prompts are unavailable" because the on-
     * device linguistic analysis pipeline hiccuped.
     */
    private suspend fun buildThreadsDossierSafely(walkId: Long): String? = try {
        threadsDossierBuilder.build(walkId)?.text
    } catch (ce: CancellationException) {
        throw ce
    } catch (e: Exception) {
        Log.w(TAG, "threads dossier build failed for walk $walkId; prompts continue without it", e)
        null
    }

    /**
     * Detection failure (including "no on-device model yet") reads
     * identically to "nothing detected" — [AttentionDirectives] and
     * [PromptGenerator.resolvedDerivations] already treat a `null` code
     * as "assume English", so there is no separate error state to
     * surface here.
     */
    private suspend fun detectLanguageSafely(joinedTranscript: String): String? = try {
        mlKitLanguageIdClient.detect(joinedTranscript)
    } catch (ce: CancellationException) {
        throw ce
    } catch (e: Exception) {
        // Never log the transcript or any detected-language value here.
        Log.w(TAG, "language detection failed; prompts continue without a detected language", e)
        null
    }

    /**
     * Convenience: build the context and render every built-in prompt
     * plus one per persisted custom style. Returns empty when no walk
     * matches [walkId]. Callers that have already built the context
     * should prefer the [generateAll] overload that takes the context
     * directly to avoid re-running geocoding + photo analysis.
     */
    open suspend fun generateAll(walkId: Long, zone: ZoneId = ZoneId.systemDefault()): List<GeneratedPrompt> {
        val context = buildContext(walkId, zone) ?: return emptyList()
        return generateAll(context, zone)
    }

    /**
     * Render every built-in prompt plus one per persisted custom style
     * for an already-built [context]. Used by the VM's `openPromptsSheet`
     * path so the expensive `buildContext` (geocoding + photo analysis +
     * recent-walk celestial summaries) runs exactly once per first-open.
     *
     * Reads the custom-style list from [customStyleStore.styles.value] —
     * callers that just persisted a save/delete should prefer the
     * [generateAll] overload that takes an explicit `customStyles`
     * parameter, since the StateFlow may not have re-emitted by the time
     * the persist suspend returns.
     */
    open suspend fun generateAll(
        context: ActivityContext,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<GeneratedPrompt> = generateAll(context, customStyleStore.styles.value, zone)

    /**
     * Render every built-in prompt plus one per [customStyles] entry for
     * an already-built [context]. Used by the prompts-listing rebuild
     * path after a save/delete: the caller has the post-write style list
     * in hand and reads it directly here, sidestepping the DataStore
     * StateFlow's emission lag.
     */
    open suspend fun generateAll(
        context: ActivityContext,
        customStyles: List<CustomPromptStyle>,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<GeneratedPrompt> = withContext(defaultDispatcher) {
        val imperial = unitsPreferences.distanceUnits.value == UnitSystem.Imperial
        val weatherLabel = weatherLabelResolver()
        // Resolved ONCE here — not per style — so [context.detectedLanguageCode]'s
        // directives/language-name derivation reaches EVERY style,
        // built-in AND custom alike (U9: previously only the built-ins'
        // own internal resolution ran, and only with a null code).
        val resolved = promptGenerator.resolvedDerivations(context, detectedLanguageCode = context.detectedLanguageCode)
        val builtins = promptGenerator.generateAll(
            activityContext = context,
            imperial = imperial,
            weatherLabel = weatherLabel,
            zone = zone,
            directives = resolved.directives,
            detectedLanguageName = resolved.languageName,
        )
        val customs = customStyles.map { custom ->
            promptGenerator.generateCustom(
                customStyle = custom,
                activityContext = context,
                imperial = imperial,
                customIconResolver = ::resolveCustomPromptIconLocal,
                weatherLabel = weatherLabel,
                zone = zone,
                directives = resolved.directives,
                detectedLanguageName = resolved.languageName,
            )
        }
        return@withContext builtins + customs
    }

    /**
     * Persist [style] and return the post-write style list. The return
     * value is authoritative — see [CustomPromptStyleStore.save].
     */
    open suspend fun saveCustomStyle(style: CustomPromptStyle): List<CustomPromptStyle> =
        customStyleStore.save(style)

    /**
     * Delete [style] and return the post-write style list. The return
     * value is authoritative — see [CustomPromptStyleStore.delete].
     */
    open suspend fun deleteCustomStyle(style: CustomPromptStyle): List<CustomPromptStyle> =
        customStyleStore.delete(style)

    /** Wraps a custom style as a [WalkPromptVoice] for callers that want to assemble manually. */
    fun customVoiceFor(style: CustomPromptStyle): WalkPromptVoice = CustomPromptStyleVoice(style)

    private suspend fun geocodePlaceNames(samples: List<RouteDataSample>): List<PlaceContext> {
        val start = samples.firstOrNull() ?: return emptyList()
        val end = samples.lastOrNull()
        val startCoord = LatLng(start.latitude, start.longitude)
        val startPlace = geocoder.geocodeStart(startCoord)
        val endPlace = if (end != null && end !== start) {
            val distance = haversineMeters(start.toLocationPoint(), end.toLocationPoint())
            geocoder.geocodeEnd(LatLng(end.latitude, end.longitude), distance)
        } else {
            null
        }
        return listOfNotNull(startPlace, endPlace)
    }

    private suspend fun analyzePhotos(
        photos: List<WalkPhoto>,
        samples: List<RouteSample>,
    ): List<PhotoContextEntry> = coroutineScope {
        photos.mapIndexed { idx, photo ->
            idx to async { photoContextAnalyzer.analyze(Uri.parse(photo.photoUri)) }
        }.map { (idx, deferred) ->
            val photo = photos[idx]
            val anchorMs = photo.takenAt ?: photo.pinnedAt
            PhotoContextEntry(
                index = idx,
                distanceIntoWalkMeters = RouteSampleProjection.distanceAtTimestamp(samples, anchorMs),
                time = anchorMs,
                coordinate = RouteSampleProjection.closestCoordinate(samples, anchorMs),
                context = deferred.await(),
            )
        }
    }

    private suspend fun recentWalkSnippets(
        recentWalks: List<Walk>,
        zone: ZoneId,
    ): List<WalkSnippet> {
        if (recentWalks.isEmpty()) return emptyList()
        val celestialEnabled = practicePreferences.celestialAwarenessEnabled.value
        val zodiacSystem = practicePreferences.zodiacSystem.value
        val snippets = mutableListOf<WalkSnippet>()
        for (walk in recentWalks) {
            if (snippets.size == MAX_RECENT_SNIPPETS) break
            val recordings = repository.voiceRecordingsFor(walk.id)
            val transcripts = recordings.mapNotNull { it.transcription?.takeIf { text -> text.isNotBlank() } }
            if (transcripts.isEmpty()) continue
            val preview = transcripts
                .joinToString(separator = " ")
                .truncatedAtWordBoundary()
            val celestialSummary = if (celestialEnabled) {
                summarizeCelestial(walk, zone, zodiacSystem)
            } else {
                null
            }
            snippets += WalkSnippet(
                date = walk.startTimestamp,
                placeName = null,
                weatherCondition = walk.weatherCondition,
                celestialSummary = celestialSummary,
                transcriptionPreview = preview,
            )
        }
        return snippets
    }

    private fun summarizeCelestial(walk: Walk, zone: ZoneId, system: ZodiacSystem): String? {
        val snapshot: CelestialSnapshot = CelestialSnapshotCalc.snapshot(walk.startTimestamp, zone, system)
        val sun = snapshot.position(Planet.Sun) ?: return null
        val moon = snapshot.position(Planet.Moon) ?: return null
        val tropical = system == ZodiacSystem.Tropical
        val sunSign = (if (tropical) sun.tropical else sun.sidereal).sign.displayName
        val moonSign = (if (tropical) moon.tropical else moon.sidereal).sign.displayName
        return "Sun in $sunSign, Moon in $moonSign"
    }

    /**
     * Maps [WalkMetricsMath.pauseSpans] into [PauseContext]s — the same
     * PAUSED/RESUMED automaton [WalkMetricsMath.computeActiveDurationSeconds]
     * subtracts, so the pause story and the active-duration math can
     * never drift.
     */
    private fun pauseContexts(walk: Walk, events: List<WalkEvent>): List<PauseContext> =
        WalkMetricsMath.pauseSpans(walk, events).map { span ->
            PauseContext(
                startDate = span.startMs,
                durationSeconds = span.durationMillis / 1_000L,
            )
        }

    private fun computeRouteSpeeds(samples: List<RouteDataSample>): List<Double> =
        samples.zipWithNext().mapNotNull { (a, b) ->
            val dtSeconds = (b.timestamp - a.timestamp) / 1000.0
            if (dtSeconds <= 0.0) return@mapNotNull null
            val distance = haversineMeters(a.toLocationPoint(), b.toLocationPoint())
            distance / dtSeconds
        }

    private fun weatherLabelResolver(): (WeatherCondition) -> String =
        { appContext.getString(it.labelRes) }

    /**
     * Indirection to the package-level [resolveCustomPromptIcon] so the
     * `::` member-reference at the [generateAll] call site stays clean
     * (a top-level reference would need a fully-qualified path).
     */
    private fun resolveCustomPromptIconLocal(iconKey: String): ImageVector =
        resolveCustomPromptIcon(iconKey)

    private companion object {
        const val TAG = "PromptsCoordinator"
        const val RECENT_WALKS_LOOKBACK = 20
        const val MAX_RECENT_SNIPPETS = 3
    }
}

private data class SubFetches(
    val locationSamples: List<RouteDataSample>,
    val recordings: List<VoiceRecording>,
    val waypoints: List<Waypoint>,
    val photos: List<WalkPhoto>,
    val events: List<WalkEvent>,
    val altitudeSamples: List<AltitudeSample>,
    val recentWalks: List<Walk>,
)

private fun List<RouteDataSample>.toRouteSamples(): List<RouteSample> = map {
    RouteSample(timestampMs = it.timestamp, latitude = it.latitude, longitude = it.longitude)
}

private fun RouteDataSample.toLocationPoint(): LocationPoint =
    LocationPoint(timestamp = timestamp, latitude = latitude, longitude = longitude)
