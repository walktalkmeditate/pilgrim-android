// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudio
import org.walktalkmeditate.pilgrim.core.ink.InkBranch
import org.walktalkmeditate.pilgrim.data.dao.WalkDao

/** Holds the painted Journal through a rotation. */
@HiltViewModel
internal class InkViewModel @Inject constructor(studio: EmakiStudio, private val walkDao: WalkDao) : ViewModel() {
    val journal = InkJournal(studio, viewModelScope)

    private var painted: Triple<InkBranch.Season, Boolean, InkBranchPicture>? = null

    /** Kept while the Journal is, so that coming back to it does not paint the branch again. */
    suspend fun branch(season: InkBranch.Season, isNight: Boolean): InkBranchPicture {
        painted?.let { (forSeason, forNight, picture) -> if (forSeason == season && forNight == isNight) return picture }
        val picture = withContext(Dispatchers.Default) {
            InkBranchPicture(InkBranch.paint(season, isNight).asImageBitmap(), InkBranch.paintTag(isNight).asImageBitmap())
        }
        painted = Triple(season, isNight, picture)
        return picture
    }

    suspend fun walkId(uuid: String): Long? = walkDao.getByUuid(uuid)?.id
}
