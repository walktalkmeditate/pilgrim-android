// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.times
import androidx.compose.ui.zIndex
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.ink.InkAir
import org.walktalkmeditate.pilgrim.core.ink.InkBranch
import org.walktalkmeditate.pilgrim.core.ink.InkLand
import org.walktalkmeditate.pilgrim.core.ink.InkPage
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.core.ink.InkScene
import org.walktalkmeditate.pilgrim.core.ink.InkSounds
import org.walktalkmeditate.pilgrim.core.ink.InkToday
import org.walktalkmeditate.pilgrim.core.ink.InkTouch
import org.walktalkmeditate.pilgrim.core.ink.InkWay
import org.walktalkmeditate.pilgrim.core.ink.next
import org.walktalkmeditate.pilgrim.data.sounds.LocalSoundsEnabled
import org.walktalkmeditate.pilgrim.data.units.UnitSystem
import org.walktalkmeditate.pilgrim.domain.WalkMode
import org.walktalkmeditate.pilgrim.ui.design.LocalReduceMotion
import org.walktalkmeditate.pilgrim.ui.home.GoshuinFab
import org.walktalkmeditate.pilgrim.ui.home.scroll.HapticEvent
import org.walktalkmeditate.pilgrim.ui.home.scroll.JournalHapticDispatcher
import org.walktalkmeditate.pilgrim.ui.theme.PilgrimSpacing
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimType

/**
 * The painted land with both its places, Path and the Journal. It lies under
 * the two tabs, so that a change of tab moves the land and not the screen.
 *
 * Ported from `Pilgrim/Scenes/Ink/{InkWorld,InkJournalView,InkLandController}.swift`.
 *
 * @param isOn false while the land goes, because Ink was switched off.
 * @param side where the walker wants to be, null while another screen lies over the land.
 * @param onArrive a finger brought the land to the other side.
 * @param opened the walk that is opened in the Journal, and [remembered] the one that is opened on Path.
 */
@Composable
internal fun InkWorldScreen(
    list: LazyListState,
    isOn: Boolean,
    side: InkSide?,
    opened: MutableState<String?>,
    remembered: MutableState<String?>,
    onArrive: (InkSide) -> Unit,
    onBegin: (WalkMode) -> Unit,
    onEnterWalkSummary: (Long) -> Unit,
    onEnterGoshuin: () -> Unit,
    viewModel: InkViewModel = hiltViewModel(),
) {
    val journal = viewModel.journal
    val state by journal.state.collectAsStateWithLifecycle()
    val path by viewModel.path.state.collectAsStateWithLifecycle()
    val changes by viewModel.changes.collectAsStateWithLifecycle()
    val units by viewModel.units.collectAsStateWithLifecycle()
    val seal by viewModel.seal.collectAsStateWithLifecycle()
    val paper = inkPaper()
    val stretch = inkStretch(LocalDensity.current.fontScale)
    val scope = rememberCoroutineScope()
    val isStill = LocalReduceMotion.current
    val hanging = remember(isStill) { InkHanging(isStill) }
    val context = LocalContext.current

    LaunchedEffect(paper, stretch) { journal.use(paper, stretch) }
    LaunchedEffect(viewModel) { viewModel.lastWalks.collect { (anybody, own) -> viewModel.path.look(anybody, own) } }
    var year by rememberSaveable { mutableStateOf<Int?>(null) }
    // A link leads to a screen of its own, and it would open below the years.
    LaunchedEffect(side) { if (side != InkSide.JOURNAL) year = null }
    val haptics = LocalHapticFeedback.current
    val openYears = { wanted: Int ->
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        year = wanted
    }
    LaunchedEffect(changes) {
        viewModel.path.open()
        journal.open()
    }
    LifecycleResumeEffect(journal) {
        journal.resume()
        viewModel.path.resume()
        onPauseOrDispose {
            journal.rest()
            viewModel.path.rest()
        }
    }
    val isOnNow by rememberUpdatedState(isOn)
    DisposableEffect(viewModel) { onDispose { if (isOnNow) viewModel.path.shrink() else viewModel.close() } }
    LifecycleResumeEffect(side == InkSide.PATH) {
        // The sun moves on while somebody looks.
        val looking = scope.launch {
            while (side == InkSide.PATH) {
                viewModel.path.refresh()
                delay(300_000)
            }
        }
        onPauseOrDispose { looking.cancel() }
    }
    // Where the walker was last, for as long as the land is still seen under another screen.
    var lastSide by remember { mutableStateOf(side ?: InkSide.PATH) }
    if (side != null && side != lastSide) lastSide = side

    val bars = WindowInsets.systemBars.asPaddingValues()
    // The bar of the app lies over the land, and the branch hangs above it.
    val bar = BAR + bars.calculateBottomPadding()
    val clock = bars.calculateTopPadding()
    val land = state.land.takeIf { state.phase == InkJournal.Phase.OPEN }
    BoxWithConstraints(Modifier.behindBars(bars).fillMaxSize().background(InkColors.paper(paper))) {
        val density = LocalDensity.current
        val unit = maxWidth / EmakiCanvas.WIDTH
        val unitPx = with(density) { unit.toPx() }
        val foot = with(density) { maxHeight.roundToPx() }
        val clockPx = with(density) { clock.toPx() }
        val soundsEnabled = rememberUpdatedState(LocalSoundsEnabled.current)
        val touches = remember(context) { JournalHapticDispatcher(context, soundsEnabledProvider = { soundsEnabled.value }) }

        // The choices tell how much of the screen they need.
        var choicesTop by remember { mutableFloatStateOf(0f) }
        val room = remember(choicesTop, foot, unitPx, clockPx) {
            val tall = foot / unitPx.toDouble()
            // In the Journal they are not there, and need as much as they did before.
            path.today?.room?.takeIf { choicesTop == 0f && it.foot == tall }?.let { return@remember it }
            val stand = if (choicesTop > 0) max(tall * 0.45, choicesTop / unitPx - 42.0) else tall * 0.72
            InkToday.Room(stand = stand.roundToInt().toDouble(), foot = tall, clock = clockPx / unitPx.toDouble())
        }
        LaunchedEffect(room) { if (choicesTop > 0) viewModel.path.fit(room) }
        val way = remember(room, land) { 
            if (land == null) InkWay(room, last = room.foot)
            else InkWay(room, last = room.foot + room.clock + land.height - (land.door?.bend ?: 260.0), end = room.clock + land.height)
        }
        val topPage = land?.topPage(room.clock) ?: 0
        val first = land?.let { with(density) { (unit * (it.height - topPage * InkPage.HEIGHT).toFloat() + clock).roundToPx() } } ?: 0
        val page = with(density) { (unit * EmakiCanvas.HEIGHT).roundToPx() }
        val underWay = remember { InkUnderWay() }
        val ride = remember(list, way.takeIf { land != null }, unitPx, foot, first, page, isStill) {
            InkRide(list, way.takeIf { land != null }, unitPx, foot, first, page, isStill, underWay)
        }
        val images = rememberUpdatedState(state.images)
        ride.isPainted = { list.layoutInfo.visibleItemsInfo.all { item -> (item.key as? Int)?.let { it in images.value } ?: true } }
        val steps = remember(isStill) { InkSteps(isStill) }
        val isTouched = remember { mutableStateOf(false) }
        val beat = remember { InkBeat() }
        val prints = remember { InkPrints() }
        val isSaving by isSavingPower()

        val answers = remember { InkAnswers() }
        val audible = rememberUpdatedState(LocalSoundsEnabled.current)
        val watched = LocalLifecycleOwner.current.lifecycle
        val nowSide by rememberUpdatedState(side)
        val alone = stringResource(R.string.ink_only_walk)
        val silence = remember { InkSilence(context.applicationContext, viewModel.audio) { audible.value } }
        val ambience = remember(silence) { InkAmbience(silence, viewModel::sound, usual = { viewModel.soundscapeVolume }) }
        val isSeen = { nowSide == InkSide.JOURNAL && opened.value == null && year == null && watched.currentState == Lifecycle.State.RESUMED }
        val stroller = remember(steps, isStill) {
            InkStroller(
                scope, steps, answers, InkQuietVoice(), isStill, alone = alone, silence = silence, onTap = { touches.dispatch(HapticEvent.LightDot(0)) },
                isSeen = isSeen,
            ).apply {
                passing = { uuid -> viewModel.passing(uuid, isHeard = silence.isAllowed) }
                file = viewModel::recording
                onStrolled = viewModel::strolled
                onDrop = { number ->
                    ambience.drip(number)
                    scope.launch { ambience.dry() }
                }
            }
        }
        stroller.ground = land?.let { InkGround(it, way, ride, unitPx) }
        // Pictures stop with the screen, and a voice would go on without them.
        LifecycleResumeEffect(stroller) { onPauseOrDispose { stroller.stop() } }
        val focus = LocalFocusManager.current
        val asker = remember(stroller) {
            InkAsker(scope, stroller, before = viewModel.asked).also { asker ->
                asker.read = viewModel::said
                stroller.isDusk = { asker.isDusk }
            }
        }
        // Somebody who goes on to a summary or to the seals comes back to the same evening.
        DisposableEffect(asker) { onDispose { viewModel.asked = asker.word.takeIf { asker.isDusk } } }
        val dusk = rememberUpdatedState(duskStrength(asker))
        LaunchedEffect(asker, land) { asker.look() }
        // Path is where somebody is about to set out, and it is silent.
        LaunchedEffect(ambience, stroller) {
            ambience.run(isMoving = { list.isScrollInProgress }, isSomeoneSpeaking = stroller::isSpeaking) {
                stroller.ground?.takeIf { it.isInJournal && isSeen() }?.let { InkSounds.at(it.walker, it.land) }
            }
        }
        val view = LocalView.current
        DisposableEffect(stroller.isStrolling) {
            val isAwake = stroller.isStrolling
            if (isAwake) view.keepScreenOn = true
            onDispose { if (isAwake) view.keepScreenOn = false }
        }
        LaunchedEffect(side) {
            stroller.stop()
            if (side == InkSide.PATH) asker.day()
            steps.visit()
            // Where nothing moves by itself nobody looks back, and it has to be said without that.
            if (side == InkSide.JOURNAL && (isStill || isSaving)) {
                delay(1_600)
                steps.onLookBack()
            }
        }
        val holdThem = stringResource(R.string.ink_hold_walker)
        steps.onLookBack = {
            scope.launch {
                if (stroller.isStrolling || asker.isDusk || !viewModel.mayHint()) return@launch
                val ground = stroller.ground ?: return@launch
                val note = InkNote(holdThem, ground.way.walker(ground.ride.position) + 14 / unit.value + 60)
                stroller.hint = note
                delay(3_600)
                if (stroller.hint === note) stroller.hint = null
            }
        }

        var day by remember { mutableStateOf(LocalDate.now()) }
        LifecycleResumeEffect(Unit) {
            day = LocalDate.now()
            onPauseOrDispose { }
        }

        val hasLand = land != null
        var before by remember { mutableStateOf<InkSide?>(null) }
        LaunchedEffect(side, hasLand) {
            val from = before
            before = side
            // From another screen there is nothing to see of the way, and neither while the walks are being read.
            if (side != null && hasLand) if (from == null || from == side) ride.jump(side) else ride.go(side)
        }
        val wanted by rememberUpdatedState(side)
        LaunchedEffect(ride, hasLand) {
            if (!hasLand) return@LaunchedEffect
            ride.settle({ isTouched.value }) { here ->
                steps.rest()
                if (ride.unrest() == null && wanted != null && wanted != here) onArrive(here)
            }
        }
        LaunchedEffect(ride, way, path.shown ?: path.today, land) {
            var last = ride.position
            snapshotFlow { ride.position }.collect { position ->
                val today = path.shown ?: path.today
                if (position != last) beat.touch()
                if (today != null) {
                    val feet = way.walker(position)
                    val trail = { y: Double -> inkTrail(y, today, land) }
                    steps.stand(feet, way, trail)
                    val day = if (feet < today.end) today.dayOfYear else land?.day(today.up(feet))
                    if (!isStill && day != null && InkAir.of(day, isDark = false) == InkAir.SNOW) prints.pass(feet, System.nanoTime() / 1e9, trail)
                }
                // The hand moves the branch by itself, and the ride has none.
                if (ride.isRiding || stroller.isStrolling) hanging.push(position - last)
                last = position
            }
        }

        val usual = ScrollableDefaults.flingBehavior()
        val decay = rememberSplineBasedDecay<Float>()
        val fling = remember(ride, usual, decay) { ride.fling(usual, decay) }
        val push = remember(hanging, unitPx) {
            object : NestedScrollConnection {
                // Every bit the land really moved, by hand or on its own.
                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    hanging.push(-consumed.y / unitPx.toDouble())
                    return Offset.Zero
                }
            }
        }
        Box(
            Modifier.fillMaxSize().touched(isTouched).held(stroller)
                // On a small screen the keyboard covers the lantern, and whoever touches the land wants to see it.
                .pointerInput(asker) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); if (asker.isDusk) focus.clearFocus() } }
                .pinched {
                    // Whoever steps back far enough sees the whole year.
                    if (land != null && ride.position >= way.journal * 0.9) {
                        val middle = land.height - (ride.position + foot / 2 / unitPx - room.foot - room.clock)
                        land.places.minByOrNull { abs(it.up - middle) }?.let { openYears(it.walk.start.atZone(ZoneId.systemDefault()).year) }
                    }
                }
                .nestedScroll(push)
                // A pull that begins on the choices moves the land all the same, and goes on when they have melted away.
                .scrollable(list, Orientation.Vertical, enabled = land != null, reverseDirection = true, flingBehavior = fling),
        ) {
            // On another day the newest moon may say something else.
            key(day) { InkLandList(state, land, topPage, units, list, ride, way, unit, clock, bar, fling, hanging, touches, stroller, day = { 1 - dusk.value }, onShow = journal::show, onOpenYears = { if (!stroller.isSwallowing && !asker.isDusk) openYears(it) }) { uuid ->
                if (stroller.isSwallowing || asker.isDusk) return@InkLandList
                touches.dispatch(HapticEvent.LightDot(0))
                opened.value = uuid
            } }
            InkPathPainting(path, { ride.position }, unitPx)
            InkPathLights(path, beat, { ride.position }, unitPx)
            InkLife(beat, prints, land, path.shown ?: path.today, paper, landTop = room.foot + room.clock, { ride.position }, unitPx)
            val isDarkening by remember { derivedStateOf { dusk.value > 0 } }
            if (isDarkening) InkDusk(paper) { dusk.value }
            InkWalkerView(path, land, way, steps, beat, { ride.position }, unitPx, dusk = { dusk.value })
            InkLamps(asker, stroller, unit, clock, bar) { uuid ->
                focus.clearFocus()
                touches.dispatch(HapticEvent.LightDot(0))
                opened.value = uuid
            }
            InkAnswersView(
                answers, if (paper == InkPaper.LIGHT) Color(0.16f, 0.33f, 0.45f) else InkColors.ink(paper), isStill, clock = clockPx,
                bar = with(density) { bar.toPx() }, position = { ride.position }, unit = unitPx,
            )
            InkStrollerWords(
                stroller, paper, unitPx, spoken = pilgrimType.heading.copy(fontSize = 21.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold),
                whispered = pilgrimType.body.copy(fontSize = 18.sp, lineHeight = 22.sp),
                walkerWords = if (land != null && side == InkSide.JOURNAL) stringResource(R.string.ink_walker) to stringResource(R.string.ink_walker_action) else null,
            )
            val isOnPath by remember(ride, way) { derivedStateOf { way.strength(ride.position) > 0 } }
            if (isOnPath) {
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        translationY = -(ride.position * unitPx).toFloat()
                        alpha = way.strength(ride.position).toFloat()
                    },
                ) {
                    // What can hardly be seen any more is not meant by a touch.
                    fun isMeant() = way.strength(ride.position) > 0.6
                    InkPathChoices(
                        path, paper, clock, bar, onTop = { choicesTop = it }, onChoose = { if (isMeant()) viewModel.choose(it) },
                        onBegin = { if (isMeant()) onBegin(it) }, onRemember = { if (isMeant()) remembered.value = it },
                    )
                }
            }
        }
        val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
        InkBeating(beat, isWanted = !isStill && !isSaving && side != null && lifecycle == Lifecycle.State.RESUMED && (if (side == InkSide.PATH) remembered else opened).value == null && year == null) {
            steps.pass(it, isMoving = list.isScrollInProgress || isTouched.value, isOnPath = ride.position < way.journal * 0.9)
        }
        val isNear by remember(ride, way) { derivedStateOf { ride.position < way.journal * 0.7 } }
        val isPathSeen = isNear && if (land == null) lastSide == InkSide.PATH else opened.value == null || lastSide == InkSide.PATH
        val isDarkAbove = asker.isDusk && opened.value == null || path.shown?.takeIf { isPathSeen }?.isDarkAbove ?: (paper != InkPaper.LIGHT)
        ClockColor(isDark = isDarkAbove)

        if (land != null) {
            val isInJournal by remember(ride, way) { derivedStateOf { way.arrived(ride.position) > 0 } }
            val season = InkBranch.Season.on(LocalDate.now(), land.isSouthern)
            val picture by produceState<InkBranchPicture?>(null, season, paper) { value = viewModel.branch(season, isNight = paper != InkPaper.LIGHT) }
            if (isInJournal) {
                InkBranchView(
                    hanging, picture, seal, hasAir = { beat.strength > 0 }, onOpenSeals = onEnterGoshuin,
                    Modifier.padding(bottom = bar).graphicsLayer { alpha = way.arrived(ride.position).toFloat() }, isLit = asker.isDusk,
                    onAsk = {
                        touches.dispatch(HapticEvent.LightDot(0))
                        asker.toggle()
                    },
                )
                InkAskFront(asker, paper, clock, isCovered = opened.value != null) { dusk.value }
            }
            // Gone from the land means closed, too: it may have been released or deleted from its summary.
            val here = if (lastSide == InkSide.JOURNAL) opened else remembered
            val scene = remember(here.value, land, state.paper) { here.value?.let(journal::scene) }
            // Back would otherwise close what nobody sees.
            LaunchedEffect(scene, here) { if (scene == null) here.value = null }
            AnimatedContent(
                scene?.let { InkShownWalk(it, here, here.value.orEmpty()) }, label = "opened walk", contentKey = { shown -> shown?.let { it.place to it.id } },
                transitionSpec = {
                    val size = if (isStill) 1f else 0.96f
                    (fadeIn(tween(450)) + scaleIn(tween(450), size)) togetherWith (fadeOut(tween(350)) + scaleOut(tween(350), size))
                },
            ) { shown ->
                if (shown == null) return@AnimatedContent
                val place = shown.place
                val uuid = shown.id
                val km = land.places.firstOrNull { it.walk.id == uuid }?.walk?.km ?: 0.0
                val about by produceState<InkOpened?>(null, uuid, units) { value = viewModel.opened(uuid, km, units) ?: value }
                InkWalkScreen(
                    shown.scene, about, units, top = clock, bottom = bar, image = journal::image,
                    way = stringResource(if (place === remembered) R.string.tab_path else R.string.tab_journal), onClose = { place.value = null },
                    onOpenSummary = { scope.launch { viewModel.walkId(uuid)?.let(onEnterWalkSummary) } },
                )
            }
        } else if (lastSide == InkSide.JOURNAL) {
            WithoutLand(state.phase, paper) {
                // Without the land there is no branch, and the seals must stay within reach.
                if (seal != null) GoshuinFab(null, onEnterGoshuin, Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 24.dp + bar))
            }
        }
        year?.let { first ->
            val years = remember(land != null) { viewModel.years() }
            if (journal.roll != null) InkYearsDialog(years, state.edition, first, paper, units, ambience = remember { InkAmbience(InkSilence(context.applicationContext, viewModel.audio) { audible.value }, viewModel::sound, usual = { viewModel.soundscapeVolume }) }, onClose = { year = null })
        }
        val isMisty by remember { derivedStateOf { underWay.mist.value > 0f } }
        if (isMisty) {
            Box(
                Modifier.fillMaxSize().graphicsLayer { alpha = underWay.mist.value }.background(InkColors.paper(paper))
                    // Whoever touches it means the walker, who is on the way to the next walk.
                    .pointerInput(stroller) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false); stroller.stop() } }
                    .clickable(remember { MutableInteractionSource() }, indication = null) {},
            )
        }
    }
}

/** An opened walk, and which side of the land it was opened on. Each side has its own. */
private class InkShownWalk(val scene: InkScene, val place: MutableState<String?>, val id: String)

/** Knows when a finger is on the land, whatever else it does there. */
private fun Modifier.touched(isTouched: MutableState<Boolean>) = pointerInput(isTouched) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        isTouched.value = true
        try {
            do { val event = awaitPointerEvent(PointerEventPass.Final) } while (event.changes.any { it.pressed })
        } finally {
            isTouched.value = false
        }
    }
}

/**
 * Two fingers that come together, once for each time they are set down. The
 * land may move with them until then. Afterward they mean nothing else, or a
 * walk below one of them would open, too.
 */
@Composable
internal fun Modifier.pinched(onPinch: () -> Unit): Modifier {
    val now by rememberUpdatedState(onPinch)
    return pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var first = 0f
            do {
                val fingers = awaitPointerEvent(PointerEventPass.Initial).changes.filter { it.pressed }
                if (fingers.size == 2) {
                    val apart = (fingers[0].position - fingers[1].position).getDistance()
                    if (first == 0f) first = apart
                    // Fingers that begin close together mean nothing by it.
                    if (first > 100.dp.toPx() && apart < first * 0.72f) {
                        now()
                        do { val rest = awaitPointerEvent(PointerEventPass.Initial).changes.onEach { it.consume() } } while (rest.any { it.pressed })
                        return@awaitEachGesture
                    }
                }
            } while (fingers.isNotEmpty())
        }
    }
}

/** The Journal while the walks are read, before the first one, or when they could not be read. */
@Composable
private fun WithoutLand(phase: InkJournal.Phase, paper: InkPaper, seals: @Composable BoxScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(InkColors.paper(paper)).clickable(remember { MutableInteractionSource() }, indication = null) {}) {
        when (phase) {
            InkJournal.Phase.EMPTY -> Words(stringResource(R.string.ink_empty), paper)
            InkJournal.Phase.FAILED -> {
                Words(stringResource(R.string.ink_failed), paper)
                seals()
            }
            else -> Unit
        }
    }
}

/** From the lower edge of the screen to the top of the app's own bar. */
private val BAR = 72.dp

/** The app keeps every screen between the bars. The land goes on behind them. */
internal fun Modifier.behindBars(bars: PaddingValues) = layout { measurable, constraints ->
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
 * The land as a list of its pages, newest on top, under the empty screen that
 * is Path. A single tall column would be simpler, but Compose cannot measure
 * one longer than about 260,000 pixels.
 */
@Composable
private fun InkLandList(
    state: InkJournal.State,
    land: InkLand?,
    topPage: Int,
    units: UnitSystem,
    list: LazyListState,
    ride: InkRide,
    way: InkWay,
    unit: Dp,
    clock: Dp,
    bar: Dp,
    fling: FlingBehavior,
    hanging: InkHanging,
    touches: JournalHapticDispatcher,
    stroller: InkStroller,
    day: () -> Float,
    onShow: (IntRange) -> Unit,
    onOpenYears: (Int) -> Unit,
    onOpenWalk: (String) -> Unit,
) {
    val numbers = remember(land, topPage) { if (land == null) emptyList() else (topPage downTo 0).toList() }
    val newest = land?.places?.lastOrNull()?.walk?.id
    // The list keeps the page it shows by its number. Whoever is at the top of the Journal wants to stay there when a walk is added.
    var known by remember { mutableStateOf(newest) }
    LaunchedEffect(newest) {
        if (known != null && newest != known && list.firstVisibleItemIndex in 1..2) list.scrollToItem(1)
        known = newest
    }
    LaunchedEffect(list, numbers) {
        // On Path the top of the Journal is what comes next.
        snapshotFlow { list.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? Int } }.distinctUntilChanged().collect { seen ->
            if (seen.isNotEmpty()) onShow(seen.min()..seen.max()) else if (numbers.isNotEmpty()) onShow(numbers.first()..numbers.first())
        }
    }
    val density = LocalDensity.current
    val unitPx = with(density) { unit.toPx() }
    if (land != null) {
        // How high on the land something is that lies [down] pixels from the top of the screen.
        val up = { down: Float -> land.height - (ride.position + down / unitPx - way.room.foot - way.room.clock) }
        LaunchedEffect(ride, land, hanging) {
            // Whenever the land lies still at another height, also where nobody scrolled.
            snapshotFlow { if (list.isScrollInProgress) null else up(list.layoutInfo.viewportEndOffset - with(density) { bar.toPx() }) }.filterNotNull().collect { edge ->
                hanging.settle((land.words + land.suns.map { it.sign }).filter { it.right > InkBranch.REACH }.map { it.bottom - edge..it.top - edge })
            }
        }
        // Walks are felt as they pass the middle of the screen, and gates and cairns have a touch of their own.
        LaunchedEffect(ride, land) {
            val reach = with(density) { 20.dp.toPx() } / unitPx.toDouble()
            snapshotFlow {
                if (!list.isScrollInProgress || ride.isRiding || stroller.isStrolling || ride.position <= way.journal) null
                else land.place(up(list.layoutInfo.viewportEndOffset / 2f), within = reach)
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
    }
    val clockPx = with(density) { clock.toPx() }
    val fading = with(density) { 16.dp.toPx() }
    // While somebody speaks, everything that is written steps back.
    val others by animateFloatAsState(if (stroller.said == null) 1f else 0.12f, tween(700), label = "others")
    // Words are gone before they reach the clock. `down` is where they stand on their page.
    fun strength(number: Int, down: Float): Float {
        val page = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == number } ?: return 1f
        return ((page.offset + page.size - EmakiCanvas.HEIGHT * unitPx + down - clockPx) / fading).coerceIn(0f, 1f)
    }
    LazyColumn(state = list, modifier = Modifier.fillMaxSize().testTag("ink_journal"), flingBehavior = fling, userScrollEnabled = land != null) {
        item(key = "path") { Spacer(Modifier.fillParentMaxSize()) }
        if (land != null) items(numbers, key = { it }) { number ->
            // The page on top ends where the land does, with room for the clock.
            val shown = if (number == topPage) unit * (land.height - number * InkPage.HEIGHT).toFloat() + clock else unit * EmakiCanvas.HEIGHT
            InkPageItem(number, shown, unit, state, land, units, { strength(number, it) * others * day() }, stroller, onOpenYears, onOpenWalk)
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
    stroller: InkStroller,
    onOpenYears: (Int) -> Unit,
    onOpenWalk: (String) -> Unit,
) {
    val whole = unit * EmakiCanvas.HEIGHT
    val bottom = number * InkPage.HEIGHT
    val top = bottom + InkPage.HEIGHT
    // Words that reach into the page below lie over it.
    Box(Modifier.fillMaxWidth().height(shown).zIndex(number.toFloat()), contentAlignment = Alignment.BottomCenter) {
        state.images[number]?.let { image ->
            // What was painted again comes up through what was there.
            Crossfade(image, Modifier.matchParentSize().clipToBounds(), tween(if (LocalReduceMotion.current) 0 else 500), label = "page") { image ->
                Image(
                    image.asImageBitmap(), contentDescription = null, contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxWidth().wrapContentHeight(Alignment.Bottom, unbounded = true).height(whole),
                )
            }
        }
        // What waits for the day is not spoken either.
        val spoken = if (stroller.isDusk()) Modifier.clearAndSetSemantics {} else Modifier
        Box(Modifier.fillMaxWidth().wrapContentHeight(Alignment.Bottom, unbounded = true).height(whole).then(spoken)) {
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
            for (sun in land.suns) {
                if (sun.sign.top < bottom || sun.sign.top >= top) continue
                val down = y(sun.sign.top)
                InkTurningSign(sun, down, unit, state.paper, Modifier.graphicsLayer { alpha = strength(down.toPx()) })
            }
            for (index in land.placesOn(number).asReversed()) {
                val place = land.places[index]
                val next = remember(land, index) { land.next(place) }
                InkWalkSign(place, land.wordsMiddle(place), y(place.up), unit, state.paper, units, strength, onNext = next?.let { { stroller.goTo(it) } }, onOpen = onOpenWalk)
            }
            val door = land.door?.takeIf { it.up >= bottom && it.up < top }
            if (door != null) {
                val start = land.places.first().walk.start
                InkDoorSign(start, y(door.up + 170), y(door.up - 95), unit, state.paper, strength) { onOpenYears(start.atZone(ZoneId.systemDefault()).year) }
            }
        }
    }
}
