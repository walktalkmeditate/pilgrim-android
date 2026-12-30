// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.walktalkmeditate.pilgrim.audio.VoicePlaybackController
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudio
import org.walktalkmeditate.pilgrim.core.ink.InkBranch
import org.walktalkmeditate.pilgrim.core.ink.InkHomeKeeper
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.data.WalkRepository
import org.walktalkmeditate.pilgrim.data.appearance.AppearanceMode
import org.walktalkmeditate.pilgrim.data.appearance.AppearancePreferencesRepository
import org.walktalkmeditate.pilgrim.data.collective.CollectiveRepository
import org.walktalkmeditate.pilgrim.data.dao.WalkDao
import org.walktalkmeditate.pilgrim.data.entity.Walk
import org.walktalkmeditate.pilgrim.data.share.CachedShareStore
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

/** By day, and with the phone in the dark. */
internal fun papers(mode: AppearanceMode): Pair<InkPaper, InkPaper> = when (mode) {
    AppearanceMode.System -> InkPaper.LIGHT to InkPaper.DARK
    AppearanceMode.Light -> InkPaper.LIGHT to InkPaper.LIGHT
    AppearanceMode.Dark -> InkPaper.DARK to InkPaper.DARK
    AppearanceMode.Constellation -> InkPaper.CONSTELLATION to InkPaper.CONSTELLATION
}

/** Paints the land for the home screen, on every page of the app, while somebody has it open. */
@Composable
internal fun InkHomeAtWork(viewModel: InkViewModel = hiltViewModel()) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { viewModel.paintHome() } }
}

/** Holds the painted land through a rotation. */
@HiltViewModel
internal class InkViewModel @Inject constructor(private val studio: EmakiStudio, private val repository: WalkRepository,
    private val honorWalkRecords: HonorWalkRecords,
    private val player: VoicePlaybackController,
    private val files: VoiceRecordingFileSystem,
    private val walkDao: WalkDao,
    @param:ApplicationContext private val context: Context,
    unitsPreferences: UnitsPreferencesRepository,
    shares: CachedShareStore,
    collective: CollectiveRepository,
    private val home: InkHomeKeeper,
    private val appearance: AppearancePreferencesRepository,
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

    /**
     * Leaves the widget what it shows. Goes on for as long as it is called,
     * and that is while the app is open.
     */
    suspend fun paintHome() {
        combine(journal.state.map { it.land }.distinctUntilChanged(), appearance.appearanceMode, home.asked, ::Triple).collectLatest { (land, mode, asked) ->
            val roll = journal.roll
            if (land == null || roll == null) {
                // Whoever comes back to Settings has not been on the land yet.
                if (asked > 0 && journal.state.value.phase == InkJournal.Phase.OPENING) journal.open()
                return@collectLatest
            }
            // Path is what one is waiting for, and there is one brush.
            if (asked == 0) withTimeoutOrNull(PATIENCE) { path.state.first { it.images.isNotEmpty() } }
            home.refresh(roll, land, papers(mode))
        }
    }

    private var painted: Triple<InkBranch.Season, Boolean, InkBranchPicture>? = null

    /** Kept while the Journal is, so that coming back to it does not paint the branch again. */
    suspend fun branch(season: InkBranch.Season, isNight: Boolean): InkBranchPicture? {
        painted?.let { (forSeason, forNight, picture) -> if (forSeason == season && forNight == isNight) return picture }
        val picture = studio.branch(season, isNight)?.let { InkBranchPicture(it.leaves.asImageBitmap(), it.wood.asImageBitmap()) } ?: return null
        painted = Triple(season, isNight, picture)
        return picture
    }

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

    private companion object {
        const val MODE = "ink_mode"
        const val PATIENCE = 10_000L
    }

    suspend fun walkId(uuid: String): Long? = walkDao.getByUuid(uuid)?.id
}
