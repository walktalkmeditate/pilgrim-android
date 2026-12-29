// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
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
import java.time.LocalDate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.ink.InkBranch
import org.walktalkmeditate.pilgrim.core.ink.InkLand
import org.walktalkmeditate.pilgrim.core.ink.InkPage
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.core.ink.InkTouch
import org.walktalkmeditate.pilgrim.data.sounds.LocalSoundsEnabled
import org.walktalkmeditate.pilgrim.data.units.UnitSystem
import org.walktalkmeditate.pilgrim.ui.design.LocalReduceMotion
import org.walktalkmeditate.pilgrim.ui.home.GoshuinFab
import org.walktalkmeditate.pilgrim.ui.home.HomeViewModel
import org.walktalkmeditate.pilgrim.ui.home.scroll.HapticEvent
import org.walktalkmeditate.pilgrim.ui.home.scroll.JournalHapticDispatcher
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
    val seal by homeViewModel.latestSealSpec.collectAsStateWithLifecycle()
    val isDark = LocalPilgrimDarkTheme.current
    val paper = when {
        LocalIsConstellation.current -> InkPaper.CONSTELLATION
        isDark -> InkPaper.DARK
        else -> InkPaper.LIGHT
    }
    val stretch = inkStretch(LocalDensity.current.fontScale)
    val scope = rememberCoroutineScope()
    val isStill = LocalReduceMotion.current
    val hanging = remember(isStill) { InkHanging(isStill) }
    val context = LocalContext.current
    var opened by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(paper, stretch) { journal.use(paper, stretch) }
    LaunchedEffect(walks) { journal.open() }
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
                // The bar of the app lies over the land, and the branch hangs above it.
                val bar = BAR + bars.calculateBottomPadding()
                val soundsEnabled = rememberUpdatedState(LocalSoundsEnabled.current)
                val touches = remember(context) { JournalHapticDispatcher(context, soundsEnabledProvider = { soundsEnabled.value }) }
                InkLandList(state, land, units, hanging, bar, touches, onShow = journal::show) { uuid ->
                    touches.dispatch(HapticEvent.LightDot(0))
                    opened = uuid
                }
                val season = InkBranch.Season.on(LocalDate.now(), land.isSouthern)
                val picture by produceState<InkBranchPicture?>(null, season, paper) { value = viewModel.branch(season, isNight = paper != InkPaper.LIGHT) }
                InkBranchView(hanging, picture, seal, onOpenSeals = onEnterGoshuin, Modifier.padding(bottom = bar))
                // Gone from the land means closed, too: it may have been released or deleted from its summary.
                val scene = remember(opened, land, state.paper) { opened?.let(journal::scene) }
                BackHandler(enabled = scene != null) { opened = null }
                AnimatedContent(
                    scene, label = "opened walk", contentKey = { it != null },
                    transitionSpec = {
                        val size = if (isStill) 1f else 0.96f
                        (fadeIn(tween(450)) + scaleIn(tween(450), size)) togetherWith (fadeOut(tween(350)) + scaleOut(tween(350), size))
                    },
                ) { shown ->
                    if (shown == null) return@AnimatedContent
                    val uuid = remember { opened.orEmpty() }
                    val km = land.places.firstOrNull { it.walk.id == uuid }?.walk?.km ?: 0.0
                    val about by produceState<InkOpened?>(null, uuid, units, land) { value = viewModel.opened(uuid, km, units) ?: value }
                    InkWalkScreen(
                        shown, about, units, top = bars.calculateTopPadding(), bottom = bar, image = journal::image, onClose = { opened = null },
                        onOpenSummary = { scope.launch { viewModel.walkId(uuid)?.let(onEnterWalkSummary) } },
                    )
                }
            }
            InkJournal.Phase.EMPTY -> Words(stringResource(R.string.ink_empty), paper)
            InkJournal.Phase.FAILED -> {
                Words(stringResource(R.string.ink_failed), paper)
                // Without the land there is no branch, and the seals must stay within reach.
                val button by homeViewModel.latestSealBitmap.collectAsStateWithLifecycle()
                if (seal != null) {
                    GoshuinFab(button, onEnterGoshuin, Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 24.dp + BAR + bars.calculateBottomPadding()))
                }
            }
        }
    }
}

/** From the lower edge of the screen to the top of the app's own bar. */
private val BAR = 72.dp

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
    hanging: InkHanging,
    bar: Dp,
    touches: JournalHapticDispatcher,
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
        val density = LocalDensity.current
        val unitPx = with(density) { unit.toPx() }
        // How high the top of the bar is on the land.
        val barUp = {
            list.layoutInfo.visibleItemsInfo.lastOrNull()?.let { page ->
                (page.key as Int) * InkPage.HEIGHT + (page.offset + page.size - list.layoutInfo.viewportEndOffset + with(density) { bar.toPx() }) / unitPx
            }
        }
        LaunchedEffect(list, land, unitPx, hanging) {
            // Whenever the land lies still at another height, also where nobody scrolled.
            snapshotFlow { if (list.isScrollInProgress) null else barUp() }.filterNotNull().collect { edge ->
                hanging.settle(land.words.filter { it.right > InkBranch.REACH }.map { it.bottom - edge..it.top - edge })
            }
        }
        // Walks are felt as they pass the middle of the screen, and gates and cairns have a touch of their own.
        LaunchedEffect(list, land, unitPx) {
            val reach = with(density) { 20.dp.toPx() } / unitPx.toDouble()
            snapshotFlow {
                val page = list.layoutInfo.visibleItemsInfo.lastOrNull()
                if (page == null || !list.isScrollInProgress) return@snapshotFlow null
                val middle = (list.layoutInfo.viewportStartOffset + list.layoutInfo.viewportEndOffset) / 2
                land.place((page.key as Int) * InkPage.HEIGHT + (page.offset + page.size - middle) / unitPx, within = reach)
            }.filterNotNull().distinctUntilChanged().collect { index ->
                touches.dispatch(
                    when (InkTouch.of(land.places[index])) {
                        InkTouch.GATE -> HapticEvent.GateDot(index)
                        InkTouch.CAIRN -> HapticEvent.CairnDot(index)
                        InkTouch.LONG -> HapticEvent.HeavyDot(index)
                        InkTouch.PLAIN -> HapticEvent.LightDot(index)
                    },
                )
            }
        }
        // Every bit the land really moved, by hand or on its own.
        val push = remember(hanging, unitPx) {
            object : NestedScrollConnection {
                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    hanging.push(-consumed.y / unitPx.toDouble())
                    return Offset.Zero
                }
            }
        }
        val clock = with(density) { statusBar.toPx() }
        val fading = with(density) { 16.dp.toPx() }
        // Words are gone before they reach the clock. `down` is where they stand on their page.
        fun strength(number: Int, down: Float): Float {
            val page = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == number } ?: return 1f
            return ((page.offset + page.size - EmakiCanvas.HEIGHT * unitPx + down - clock) / fading).coerceIn(0f, 1f)
        }
        LazyColumn(state = list, modifier = Modifier.fillMaxSize().nestedScroll(push).testTag("ink_journal")) {
            items(numbers, key = { it }) { number ->
                val isTop = number == land.pageCount - 1
                // The page on top ends where the land does, with room for the clock.
                val shown = if (isTop) unit * (land.height - number * InkPage.HEIGHT).toFloat().coerceAtLeast(0f) + statusBar else unit * EmakiCanvas.HEIGHT
                InkPageItem(number, shown, unit, state, land, units, { strength(number, it) }, onOpenWalk)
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
    strength: (down: Float) -> Float,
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
                    val down = y(moon.title)
                    InkTitle(
                        moon, land.places.count { it.moon == moon.index }, state.paper, unit,
                        Modifier.offset(y = down).graphicsLayer { alpha = strength(down.toPx()) },
                    )
                }
            }
            for (place in land.places.asReversed()) {
                if (place.up >= bottom && place.up < top) {
                    InkWalkSign(place, land.wordsMiddle(place), y(place.up), unit, state.paper, units, strength, onOpenWalk)
                }
            }
        }
    }
}
