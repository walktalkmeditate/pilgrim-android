// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.content.Context
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudio
import org.walktalkmeditate.pilgrim.core.ink.InkBranch
import org.walktalkmeditate.pilgrim.audio.VoicePlaybackController
import org.walktalkmeditate.pilgrim.data.WalkRepository
import org.walktalkmeditate.pilgrim.data.dao.WalkDao
import org.walktalkmeditate.pilgrim.data.units.UnitSystem
import org.walktalkmeditate.pilgrim.data.voice.VoiceRecordingFileSystem
import org.walktalkmeditate.pilgrim.data.walk.WalkMetricsMath
import org.walktalkmeditate.pilgrim.domain.LocationPoint
import org.walktalkmeditate.pilgrim.honor.HonorWalkRecords
import org.walktalkmeditate.pilgrim.ui.design.seals.sealSpec
import org.walktalkmeditate.pilgrim.ui.path.pickRandomQuote

/** Holds the painted land through a rotation. */
@HiltViewModel
internal class InkViewModel @Inject constructor(private val studio: EmakiStudio, private val repository: WalkRepository,
    private val honorWalkRecords: HonorWalkRecords,
    private val player: VoicePlaybackController,
    private val files: VoiceRecordingFileSystem,
    private val walkDao: WalkDao,
    @param:ApplicationContext private val context: Context,
) : ViewModel() {
    val journal = InkJournal(studio, viewModelScope)

    /** The quotes are broken for the middle of a page. Beside the moon they find their own lines. */
    val path = InkPath(journal, studio, viewModelScope, quote = { mode -> pickRandomQuote(context, mode, honorEnabled = true).replace('\n', ' ') })

    private var painted: Triple<InkBranch.Season, Boolean, InkBranchPicture>? = null

    /** Kept while the Journal is, so that coming back to it does not paint the branch again. */
    suspend fun branch(season: InkBranch.Season, isNight: Boolean): InkBranchPicture? {
        painted?.let { (forSeason, forNight, picture) -> if (forSeason == season && forNight == isNight) return picture }
        val picture = studio.branch(season, isNight)?.let { InkBranchPicture(it.leaves.asImageBitmap(), it.wood.asImageBitmap()) } ?: return null
        painted = Triple(season, isNight, picture)
        return picture
    }

    /** Null when the walk is gone. */
    suspend fun opened(uuid: String, km: Double, units: UnitSystem): InkOpened? = withContext(Dispatchers.IO) {
        val walk = walkDao.getByUuid(uuid) ?: return@withContext null
        val route = repository.locationSamplesFor(walk.id).map { LocationPoint(timestamp = it.timestamp, latitude = it.latitude, longitude = it.longitude) }
        val (_, sat) = repository.activitySumsFor(walk.id, walk)
        InkOpened(
            walk = walk, km = km, activeSeconds = WalkMetricsMath.computeActiveDurationSeconds(walk, repository.walkEventsFor(walk.id)), sitSeconds = sat,
            seal = repository.sealSpec(walk, route, honorWalkRecords.honoredWays(listOf(walk))[walk.id], units),
            voices = InkVoices(repository.voiceRecordingsFor(walk.id).sortedBy { it.startTimestamp }, player, viewModelScope, files::fileExists),
        )
    }

    suspend fun walkId(uuid: String): Long? = walkDao.getByUuid(uuid)?.id
}
