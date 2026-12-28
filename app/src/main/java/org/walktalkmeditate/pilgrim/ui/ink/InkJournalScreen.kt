// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.times
import androidx.compose.ui.zIndex
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.ink.InkLand
import org.walktalkmeditate.pilgrim.core.ink.InkPage
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.data.units.UnitSystem
import org.walktalkmeditate.pilgrim.ui.home.GoshuinFab
import org.walktalkmeditate.pilgrim.ui.home.HomeViewModel
import org.walktalkmeditate.pilgrim.ui.theme.LocalIsConstellation
import org.walktalkmeditate.pilgrim.ui.theme.LocalPilgrimDarkTheme
import org.walktalkmeditate.pilgrim.ui.theme.PilgrimSpacing
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimType

/** The Journal with Ink on. Ported from `Pilgrim/Scenes/Ink/InkJournalView.swift`. */
@Composable
internal fun InkJournalScreen(
    onEnterWalkSummary: (Long) -> Unit,
    onEnterGoshuin: () -> Unit,
    viewModel: InkViewModel = hiltViewModel(),
    homeViewModel: HomeViewModel = hiltViewModel(),
) {
    val journal = viewModel.journal
    val state by journal.state.collectAsStateWithLifecycle()
    val walks by homeViewModel.journalState.collectAsStateWithLifecycle()
    val units by homeViewModel.distanceUnits.collectAsStateWithLifecycle()
    val seal by homeViewModel.latestSealBitmap.collectAsStateWithLifecycle()
    val isDark = LocalPilgrimDarkTheme.current
    val paper = when {
        LocalIsConstellation.current -> InkPaper.CONSTELLATION
        isDark -> InkPaper.DARK
        else -> InkPaper.LIGHT
    }
    val stretch = inkStretch(LocalDensity.current.fontScale)
    val scope = rememberCoroutineScope()

    LaunchedEffect(paper, stretch) { journal.use(paper, stretch) }
    LaunchedEffect(walks) { journal.open() }
    LaunchedEffect(isDark) { homeViewModel.setFabSealDark(isDark) }
    LifecycleResumeEffect(journal) {
        journal.resume()
        onPauseOrDispose { journal.rest() }
    }

    val bars = WindowInsets.systemBars.asPaddingValues()
    Box(Modifier.behindBars(bars).fillMaxSize().background(InkColors.paper(paper))) {
        val land = state.land
        when (state.phase) {
            InkJournal.Phase.OPENING -> Unit
            InkJournal.Phase.OPEN -> if (land != null) {
                InkLandList(state, land, units, onShow = journal::show) { uuid ->
                    scope.launch { viewModel.walkId(uuid)?.let(onEnterWalkSummary) }
                }
            }
            InkJournal.Phase.EMPTY -> Words(stringResource(R.string.ink_empty), paper)
            InkJournal.Phase.FAILED -> Words(stringResource(R.string.ink_failed), paper)
        }
        if (state.phase == InkJournal.Phase.OPEN) {
            GoshuinFab(seal = seal, onClick = onEnterGoshuin, Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 96.dp + bars.calculateBottomPadding()))
        }
    }
}

/** The app keeps every screen between the bars. The land goes on behind them. */
private fun Modifier.behindBars(bars: PaddingValues) = layout { measurable, constraints ->
    val top = bars.calculateTopPadding().roundToPx()
    val bottom = bars.calculateBottomPadding().roundToPx()
    val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = constraints.maxHeight + top + bottom))
    layout(placeable.width, constraints.maxHeight) { placeable.place(0, -top) }
}

/** Larger words need more land. */
internal fun inkStretch(fontScale: Float): Double = if (fontScale <= 1.3f) 1.0 else 1 + (fontScale - 1.3) * 0.75

@Composable
private fun Words(text: String, paper: InkPaper) {
    Box(Modifier.fillMaxSize().padding(PilgrimSpacing.big), contentAlignment = Alignment.Center) {
        Text(text, style = pilgrimType.body, color = InkColors.ink(paper), textAlign = TextAlign.Center)
    }
}

/**
 * The land as a list of its pages, newest on top. A single tall column would
 * be simpler, but Compose cannot measure one longer than about 260,000 pixels.
 */
@Composable
private fun InkLandList(
    state: InkJournal.State,
    land: InkLand,
    units: UnitSystem,
    onShow: (IntRange) -> Unit,
    onOpenWalk: (String) -> Unit,
) {
    val list = rememberLazyListState()
    val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val numbers = remember(land) { (land.pageCount - 1 downTo 0).toList() }
    val newest = land.places.lastOrNull()?.walk?.id
    // The list keeps the page it shows by its number. Whoever is at the top wants to stay there when a walk is added.
    LaunchedEffect(newest) { if (list.firstVisibleItemIndex <= 1) list.scrollToItem(0) }
    LaunchedEffect(list, numbers) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.map { it.key as Int } }.distinctUntilChanged().collect { seen ->
            if (seen.isNotEmpty()) onShow(seen.min()..seen.max())
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val unit = maxWidth / EmakiCanvas.WIDTH
        LazyColumn(state = list, modifier = Modifier.fillMaxSize().testTag("ink_journal")) {
            items(numbers, key = { it }) { number ->
                val isTop = number == land.pageCount - 1
                // The page on top ends where the land does, with room for the clock.
                val shown = if (isTop) unit * (land.height - number * InkPage.HEIGHT).toFloat().coerceAtLeast(0f) + statusBar else unit * EmakiCanvas.HEIGHT
                InkPageItem(number, shown, unit, state, land, units, onOpenWalk)
            }
        }
    }
}

@Composable
private fun InkPageItem(
    number: Int,
    shown: Dp,
    unit: Dp,
    state: InkJournal.State,
    land: InkLand,
    units: UnitSystem,
    onOpenWalk: (String) -> Unit,
) {
    val whole = unit * EmakiCanvas.HEIGHT
    val bottom = number * InkPage.HEIGHT
    val top = bottom + InkPage.HEIGHT
    // Words that reach into the page below lie over it.
    Box(Modifier.fillMaxWidth().height(shown).zIndex(number.toFloat()), contentAlignment = Alignment.BottomCenter) {
        state.images[number]?.let { image ->
            Box(Modifier.matchParentSize().clipToBounds()) {
                Image(
                    image.asImageBitmap(), contentDescription = null, contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxWidth().wrapContentHeight(Alignment.Bottom, unbounded = true).height(whole),
                )
            }
        }
        Box(Modifier.fillMaxWidth().wrapContentHeight(Alignment.Bottom, unbounded = true).height(whole)) {
            fun y(up: Double) = unit * (top - up).toFloat()
            for (moon in land.moons.asReversed()) {
                if (moon.title >= bottom && moon.title < top) {
                    InkTitle(moon, land.places.count { it.moon == moon.index }, state.paper, unit, Modifier.offset(y = y(moon.title)))
                }
            }
            for (place in land.places.asReversed()) {
                if (place.up >= bottom && place.up < top) InkWalkSign(place, land.trail(place.up), y(place.up), unit, state.paper, units, onOpenWalk)
            }
        }
    }
}
