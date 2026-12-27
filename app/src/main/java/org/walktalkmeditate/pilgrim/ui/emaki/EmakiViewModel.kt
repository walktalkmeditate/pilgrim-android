// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.emaki

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPrint
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudio
import org.walktalkmeditate.pilgrim.data.dao.WalkDao
import org.walktalkmeditate.pilgrim.data.dao.WalkPhotoDao
import org.walktalkmeditate.pilgrim.data.units.UnitSystem
import org.walktalkmeditate.pilgrim.data.units.UnitsPreferencesRepository

/** Holds the paintings of one screen through a rotation. */
@HiltViewModel
internal class EmakiViewModel @Inject constructor(
    @ApplicationContext context: Context,
    studio: EmakiStudio,
    private val walkDao: WalkDao,
    private val photoDao: WalkPhotoDao,
    private val preferences: EmakiPreferences,
    unitsPreferences: UnitsPreferencesRepository,
) : ViewModel() {
    val unrolling = EmakiUnrolling(studio, viewModelScope, EmakiPrint(context)::image)

    val units: StateFlow<UnitSystem> = unitsPreferences.distanceUnits

    val hasScrolledBack: Flow<Boolean> = preferences.hasScrolledBack

    fun scrolledBack() {
        viewModelScope.launch { preferences.scrolledBack() }
    }

    /**
     * What the walker may change on the walk's own summary. Taken from the
     * database, because a painting begun before the change is saved would not have it.
     */
    fun changes(walkId: Long): Flow<List<String>> =
        combine(walkDao.observeFavicon(walkId), photoDao.observeForWalk(walkId)) { mark, photos ->
            listOf(mark.orEmpty()) + photos.map { it.photoUri }
        }.distinctUntilChanged()

    suspend fun walkId(uuid: String): Long? = walkDao.getByUuid(uuid)?.id
}
