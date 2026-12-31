// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.walktalkmeditate.pilgrim.core.ink.InkHomeKeeper
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.data.appearance.AppearanceMode

/** Leaves the widget what it shows. Goes on for as long as it is called, and that is while the app is open. */
internal class InkHomeWork(
    private val journal: InkJournal, private val path: InkPath, private val keeper: InkHomeKeeper, private val modes: Flow<AppearanceMode>,
    private val isWalking: Flow<Boolean>, private val patience: Long = 10_000,
) {
    suspend fun paint() = coroutineScope {
        // An import, a new moon or another season is not heard of here. So everything is looked at again
        // whenever somebody comes back to the app, and when a walk ends, saved or not.
        launch { isWalking.distinctUntilChanged().collect { if (!it && journal.roll != null) journal.open() } }
        // The same land once more is another matter after something was forgotten: its pictures are gone.
        val lands = journal.state.map { it.land to it.edition }.distinctUntilChanged()
        combine(lands, modes, keeper.asked, ::Triple).collectLatest { (read, mode, asked) ->
            val land = read.first
            val roll = journal.roll
            if (land == null || roll == null) {
                // Whoever comes back to Settings has not been on the land yet.
                if (asked > 0 && journal.state.value.phase == InkJournal.Phase.OPENING) journal.open()
                return@collectLatest
            }
            // Path is what one is waiting for, and there is one brush.
            if (asked == 0) withTimeoutOrNull(patience) { path.state.first { it.images.isNotEmpty() } }
            keeper.refresh(roll, land, papers(mode))
        }
    }
}

/** By day, and with the phone in the dark. */
internal fun papers(mode: AppearanceMode): Pair<InkPaper, InkPaper> = when (mode) {
    AppearanceMode.System -> InkPaper.LIGHT to InkPaper.DARK
    AppearanceMode.Light -> InkPaper.LIGHT to InkPaper.LIGHT
    AppearanceMode.Dark -> InkPaper.DARK to InkPaper.DARK
    AppearanceMode.Constellation -> InkPaper.CONSTELLATION to InkPaper.CONSTELLATION
}

/** On every page of the app, while somebody has it open. */
@Composable
internal fun InkHomeAtWork(viewModel: InkViewModel = hiltViewModel()) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { viewModel.home.paint() } }
}
