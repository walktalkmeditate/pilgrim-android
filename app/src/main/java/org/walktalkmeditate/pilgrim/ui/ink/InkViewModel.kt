// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudio
import org.walktalkmeditate.pilgrim.data.dao.WalkDao

/** Holds the painted Journal through a rotation. */
@HiltViewModel
internal class InkViewModel @Inject constructor(studio: EmakiStudio, private val walkDao: WalkDao) : ViewModel() {
    val journal = InkJournal(studio, viewModelScope)

    suspend fun walkId(uuid: String): Long? = walkDao.getByUuid(uuid)?.id
}
