// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.content.Context
import android.media.AudioManager
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.walktalkmeditate.pilgrim.audio.VoicePlaybackController
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudio
import org.walktalkmeditate.pilgrim.core.ink.InkBranch
import org.walktalkmeditate.pilgrim.core.ink.InkHomeKeeper
import org.walktalkmeditate.pilgrim.core.ink.InkPassing
import org.walktalkmeditate.pilgrim.core.ink.InkSounds
import org.walktalkmeditate.pilgrim.core.threads.ThreadIntentionSuggestions
import org.walktalkmeditate.pilgrim.data.WalkRepository
import org.walktalkmeditate.pilgrim.data.appearance.AppearancePreferencesRepository
import org.walktalkmeditate.pilgrim.data.audio.AudioManifestService
import org.walktalkmeditate.pilgrim.data.collective.CollectiveRepository
import org.walktalkmeditate.pilgrim.data.dao.VoiceRecordingDao
import org.walktalkmeditate.pilgrim.data.dao.WalkDao
import org.walktalkmeditate.pilgrim.data.entity.VoiceRecording
import org.walktalkmeditate.pilgrim.data.entity.Walk
import org.walktalkmeditate.pilgrim.data.share.CachedShareStore
import org.walktalkmeditate.pilgrim.data.sounds.SoundsPreferencesRepository
import org.walktalkmeditate.pilgrim.data.soundscape.SoundscapeFileStore
import org.walktalkmeditate.pilgrim.data.units.UnitSystem
import org.walktalkmeditate.pilgrim.data.units.UnitsPreferencesRepository
import org.walktalkmeditate.pilgrim.data.voice.VoiceRecordingFileSystem
import org.walktalkmeditate.pilgrim.data.walk.WalkMetricsMath
import org.walktalkmeditate.pilgrim.domain.LocationPoint
import org.walktalkmeditate.pilgrim.domain.WalkMode
import org.walktalkmeditate.pilgrim.honor.HonorWalkRecords
import org.walktalkmeditate.pilgrim.ui.design.seals.SealSpec
import org.walktalkmeditate.pilgrim.ui.design.seals.sealSpec
import org.walktalkmeditate.pilgrim.ui.path.pickRandomQuote

/** Holds the painted land through a rotation. */
@HiltViewModel
internal class InkViewModel @Inject constructor(private val studio: EmakiStudio, private val repository: WalkRepository,
    private val honorWalkRecords: HonorWalkRecords,
    private val player: VoicePlaybackController,
    private val files: VoiceRecordingFileSystem,
    private val walkDao: WalkDao,
    private val preferences: InkPreferences,
    val audio: AudioManager,
    private val sounds: SoundsPreferencesRepository,
    private val manifest: AudioManifestService,
    private val soundscapes: SoundscapeFileStore,
    private val recordings: VoiceRecordingDao,
    private val threads: ThreadIntentionSuggestions,
    @param:ApplicationContext private val context: Context,
    unitsPreferences: UnitsPreferencesRepository,
    shares: CachedShareStore,
    collective: CollectiveRepository,
    keeper: InkHomeKeeper,
    appearance: AppearancePreferencesRepository,
    private val saved: SavedStateHandle,
) : ViewModel() {
    val journal = InkJournal(studio, viewModelScope)

    /** The quotes are broken for the middle of a page. Beside the moon they find their own lines. */
    val path = InkPath(
        journal, studio, viewModelScope, quote = { mode -> pickRandomQuote(context, mode, honorEnabled = true).replace('\n', ' ') },
        first = WalkMode.fromWire(saved[MODE]),
    )
    val units: StateFlow<UnitSystem> = unitsPreferences.distanceUnits

    private val finished = repository.observeAllWalks().map { walks -> walks.filter { it.endTimestamp != null } }.distinctUntilChanged()

    /**
     * Counts up when the walks, or their shared pages, became others. Only
     * while somebody looks at the land: a walk that is on writes to the same
     * table twice a minute, for hours.
     */
    val changes: StateFlow<Int> = combine(finished, shares.observeAll()) { walks, pages -> walks to pages }.distinctUntilChanged()
        .runningFold(0) { count, _ -> count + 1 }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** When anybody walked last, and when the walker did. */
    val lastWalks: Flow<Pair<Instant?, Instant?>> = combine(collective.stats, finished) { stats, walks ->
        stats?.lastWalk to walks.mapNotNull { it.endTimestamp }.maxOrNull()?.let(Instant::ofEpochMilli)
    }.distinctUntilChanged()

    /** The latest walk's. */
    val seal: StateFlow<SealSpec?> = combine(finished.map { walks -> walks.maxByOrNull { it.endTimestamp ?: it.startTimestamp } }.distinctUntilChanged(), units) { walk, units ->
        walk?.let { sealOf(it, units) }
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private suspend fun sealOf(walk: Walk, units: UnitSystem): SealSpec {
        val route = repository.locationSamplesFor(walk.id).map { LocationPoint(timestamp = it.timestamp, latitude = it.latitude, longitude = it.longitude) }
        return repository.sealSpec(walk, route, honorWalkRecords.honoredWays(listOf(walk))[walk.id], units)
    }

    fun choose(mode: WalkMode) {
        saved[MODE] = mode.name
        path.choose(mode)
    }

    /** Ink was switched off, and this lives as long as the app is open. */
    fun close() {
        path.close()
        journal.close()
        painted = null
    }

    /** What the widget shows. */
    val home = InkHomeWork(journal, path, keeper, appearance.appearanceMode, repository.observeActiveWalk().map { it != null })

    private var painted: Triple<InkBranch.Season, Boolean, InkBranchPicture>? = null

    /** Kept while the Journal is, so that coming back to it does not paint the branch again. */
    suspend fun branch(season: InkBranch.Season, isNight: Boolean): InkBranchPicture? {
        painted?.let { (forSeason, forNight, picture) -> if (forSeason == season && forNight == isNight) return picture }
        val picture = studio.branch(season, isNight)?.let { InkBranchPicture(it.leaves.asImageBitmap(), it.wood.asImageBitmap(), lantern()) } ?: return null
        painted = Triple(season, isNight, picture)
        return picture
    }

    private var lantern: Pair<ImageBitmap, ImageBitmap>? = null

    private suspend fun lantern(): Pair<ImageBitmap, ImageBitmap>? =
        lantern ?: studio.hangingLantern()?.let { (day, night) -> day.asImageBitmap() to night.asImageBitmap() }?.also { lantern = it }

    fun years() = InkYears(journal, studio)

    /** Null when the walk is gone. */
    suspend fun opened(uuid: String, km: Double, units: UnitSystem): InkOpened? = withContext(Dispatchers.IO) {
        val walk = walkDao.getByUuid(uuid) ?: return@withContext null
        val (_, sat) = repository.activitySumsFor(walk.id, walk)
        InkOpened(
            walk = walk, km = km, activeSeconds = WalkMetricsMath.computeActiveDurationSeconds(walk, repository.walkEventsFor(walk.id)), sitSeconds = sat,
            seal = sealOf(walk, units),
            voices = InkVoices(repository.voiceRecordingsFor(walk.id).sortedBy { it.startTimestamp }, player, viewModelScope, files::fileExists),
        )
    }

    /** What is heard and read when the walker comes by. */
    suspend fun passing(uuid: String, isHeard: Boolean): InkPassing? = withContext(Dispatchers.IO) {
        val walk = walkDao.getByUuid(uuid) ?: return@withContext null
        val said = repository.voiceRecordingsFor(walk.id).sortedBy { it.startTimestamp }.map { recording ->
            InkPassing.Recording(
                recording.fileRelativePath, recording.durationMillis / 1000.0,
                recording.transcription?.takeIf { it != VoiceRecording.NO_SPEECH_PLACEHOLDER },
            )
        }
        InkPassing.of(said, isHeard, InkVoices::beginning, files::fileExists)
    }

    /** Null while the phone does not have it. Nothing is fetched for this. */
    fun sound(sound: InkSounds): File? = manifest.asset(sound.id)?.takeIf(soundscapes::isAvailable)?.let(soundscapes::fileFor)

    val soundscapeVolume: Float get() = sounds.soundscapeVolume.value

    /** The word at dusk, while somebody is on another screen. Kept nowhere else. */
    var asked: String? = null

    /** For asking the land: what was written down on each walk, and the words that come back. */
    suspend fun said(): Pair<Map<String, List<String>>, List<String>> {
        val said = recordings.saidOnWalks().filter { it.words != VoiceRecording.NO_SPEECH_PLACEHOLDER }.groupBy({ it.walk }, { it.words })
        return said to threads.everything()
    }

    fun recording(path: String): File = files.absolutePath(path)

    suspend fun mayHint(): Boolean = preferences.mayHint()

    fun strolled() {
        viewModelScope.launch { preferences.strolled() }
    }

    private companion object { const val MODE = "ink_mode" }

    suspend fun walkId(uuid: String): Long? = walkDao.getByUuid(uuid)?.id
}
