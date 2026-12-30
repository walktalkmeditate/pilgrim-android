// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.home

import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.zIndex
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.flow.collectLatest
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.celestial.turningMarkerForToday
import org.walktalkmeditate.pilgrim.data.sounds.LocalSoundsEnabled
import org.walktalkmeditate.pilgrim.permissions.PermissionsViewModel
import org.walktalkmeditate.pilgrim.ui.design.LocalReduceMotion
import org.walktalkmeditate.pilgrim.ui.design.calligraphy.CalligraphyPath
import org.walktalkmeditate.pilgrim.ui.design.calligraphy.CalligraphyStrokeSpec
import org.walktalkmeditate.pilgrim.ui.design.calligraphy.DotPosition
import org.walktalkmeditate.pilgrim.ui.design.calligraphy.SeasonalInkFlavor
import org.walktalkmeditate.pilgrim.ui.design.calligraphy.dotPositions
import org.walktalkmeditate.pilgrim.ui.design.calligraphy.toBaseColor
import org.walktalkmeditate.pilgrim.ui.home.animation.rememberJournalFadeIn
import org.walktalkmeditate.pilgrim.ui.home.banner.TurningDayBanner
import org.walktalkmeditate.pilgrim.ui.home.dot.WalkDot
import org.walktalkmeditate.pilgrim.ui.home.dot.WalkDotMath
import org.walktalkmeditate.pilgrim.ui.home.dot.walkDotColor
import org.walktalkmeditate.pilgrim.ui.home.dot.walkThreadColor
import org.walktalkmeditate.pilgrim.ui.home.empty.EmptyJournalState
import org.walktalkmeditate.pilgrim.ui.home.expand.ExpandCardSheet
import org.walktalkmeditate.pilgrim.ui.home.header.JourneySummaryHeader
import org.walktalkmeditate.pilgrim.ui.home.markers.LunarMarkerDot
import org.walktalkmeditate.pilgrim.ui.home.markers.MilestoneMarker
import org.walktalkmeditate.pilgrim.ui.home.markers.computeDateDividers
import org.walktalkmeditate.pilgrim.ui.home.markers.computeLunarMarkers
import org.walktalkmeditate.pilgrim.ui.home.markers.computeMilestonePositions
import org.walktalkmeditate.pilgrim.ui.home.scenery.SceneryGenerator
import org.walktalkmeditate.pilgrim.ui.home.scenery.SceneryItem
import org.walktalkmeditate.pilgrim.ui.home.scenery.sceneryAgeAlpha
import org.walktalkmeditate.pilgrim.ui.home.scenery.sceneryCenterPx
import org.walktalkmeditate.pilgrim.ui.home.scenery.sceneryParallaxXPx
import org.walktalkmeditate.pilgrim.ui.home.scroll.DotHapticKind
import org.walktalkmeditate.pilgrim.ui.home.scroll.JournalHapticDispatcher
import org.walktalkmeditate.pilgrim.ui.home.scroll.ScrollHapticState
import org.walktalkmeditate.pilgrim.ui.ink.InkInvitation
import org.walktalkmeditate.pilgrim.ui.theme.LocalPilgrimDarkTheme
import org.walktalkmeditate.pilgrim.ui.theme.PilgrimSpacing
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimColors
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimDarkColors
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimLightColors
import org.walktalkmeditate.pilgrim.ui.theme.forHemisphere
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimType
import org.walktalkmeditate.pilgrim.ui.walk.WalkFormat

private val JOURNAL_ROW_HEIGHT = 90.dp
private val JOURNAL_TOP_INSET_DP = 40.dp
private val JOURNAL_MAX_MEANDER = 100.dp
// Match SettingsScreen title chrome: 16dp scaffold-content top inset
// + 8dp text top padding + 16dp text bottom padding.
private val JOURNAL_TITLE_OUTER_TOP = 16.dp
private val JOURNAL_TITLE_INNER_TOP = 8.dp
private val JOURNAL_TITLE_INNER_BOTTOM = 16.dp
// Heading text 17sp Cormorant ≈ 22dp visible glyph — outer top
// 16 + inner top 8 = 24dp above glyph; inner bottom 16dp below.
// Visible title glyph stops around 16+8+22 = ~46dp from screen top,
// so reserve 48dp for the leading Spacer (just past the glyph
// baseline). Anything more and content sits visibly under-padded
// relative to iOS.
private val JOURNAL_TITLE_TOTAL_HEIGHT = 48.dp
private val DISTANCE_LABEL_OFFSET_DP = 32.dp
private val DISTANCE_LABEL_Y_OFFSET_DP = 14.dp
private val MONTH_LABEL_MARGIN_DP = 36.dp

/**
 * Stage 14 Journal screen. Layout:
 *  - Sticky "Pilgrim Log" title at the very top with minimal margin.
 *  - Everything below scrolls together: JourneySummaryHeader, the
 *    calligraphy thread, dots, distance labels, month markers.
 *
 * Calligraphy + dots layered in a Box sized to N walks × 90 dp + top
 * inset; dots are positioned at the same `(x, y)` formula
 * `CalligraphyPath.dotPositions` uses so the line passes through
 * every dot. Stage 3-E pattern, upgraded to canvas-with-overlay so
 * adding lunar / milestone / scenery overlays in 14-C/14-D doesn't
 * require a layout reshuffle.
 *
 * `Column.verticalScroll` rather than LazyColumn for now: bucket 14-D
 * will revisit virtualization. Typical user has < 100 walks, so the
 * eager-render cost is acceptable.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    permissionsViewModel: PermissionsViewModel,
    onEnterWalkSummary: (Long) -> Unit,
    onEnterGoshuin: () -> Unit,
    homeViewModel: HomeViewModel = hiltViewModel(),
) {
    @Suppress("UNUSED_VARIABLE")
    val unused = permissionsViewModel
    val journalState by homeViewModel.journalState.collectAsStateWithLifecycle()
    val hemisphere by homeViewModel.hemisphere.collectAsStateWithLifecycle()
    val units by homeViewModel.distanceUnits.collectAsStateWithLifecycle()
    val latestSealBitmap by homeViewModel.latestSealBitmap.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val soundsEnabled = LocalSoundsEnabled.current
    val soundsEnabledState = rememberUpdatedState(soundsEnabled)
    val dispatcher = remember(context) {
        JournalHapticDispatcher(
            context = context,
            soundsEnabledProvider = { soundsEnabledState.value },
        )
    }
    val density = LocalDensity.current
    val verticalSpacingPx = with(density) { JOURNAL_ROW_HEIGHT.toPx() }
    val topInsetPx = with(density) { JOURNAL_TOP_INSET_DP.toPx() }
    val maxMeanderPx = with(density) { JOURNAL_MAX_MEANDER.toPx() }
    val dotThresholdPx = with(density) { 20.dp.toPx() }
    val milestoneThresholdPx = with(density) { 25.dp.toPx() }
    val largeDotCutoffPx = with(density) { 15.dp.toPx() }
    val labelOffsetPx = with(density) { DISTANCE_LABEL_OFFSET_DP.toPx() }
    val labelYOffsetPx = with(density) { DISTANCE_LABEL_Y_OFFSET_DP.toPx() }
    val monthMarginPx = with(density) { MONTH_LABEL_MARGIN_DP.toPx() }

    val loaded = journalState as? JournalUiState.Loaded
    val snapshots = loaded?.snapshots ?: emptyList()
    val sizesPx = remember(snapshots) {
        snapshots.map { with(density) { WalkDotMath.dotSize(it.durationSec).dp.toPx() } }
    }
    val inkBase = SeasonalInkFlavor.Ink.toBaseColor()
    val mossBase = SeasonalInkFlavor.Moss.toBaseColor()
    val rustBase = SeasonalInkFlavor.Rust.toBaseColor()
    val dawnBase = SeasonalInkFlavor.Dawn.toBaseColor()
    val baseColors = remember(inkBase, mossBase, rustBase, dawnBase) {
        mapOf(
            SeasonalInkFlavor.Ink to inkBase,
            SeasonalInkFlavor.Moss to mossBase,
            SeasonalInkFlavor.Rust to rustBase,
            SeasonalInkFlavor.Dawn to dawnBase,
        )
    }
    // RAW (un-shifted) palette for per-walk dot/thread coloring. The walk
    // color must be shifted ONCE at the walk's own date (iOS resolves the
    // raw asset and shifts `on: snapshot.startDate`), so it cannot start
    // from `pilgrimColors`, which is already shifted at today.
    val darkTheme = LocalPilgrimDarkTheme.current
    val rawBase = remember(darkTheme) {
        if (darkTheme) pilgrimDarkColors() else pilgrimLightColors()
    }
    val reduceMotion = LocalReduceMotion.current

    // Push the active theme into the VM so the FAB-seal renderer resolves
    // the light/dark variant of the favicon-family palette ink.
    LaunchedEffect(darkTheme) { homeViewModel.setFabSealDark(darkTheme) }
    val fadeInState = rememberJournalFadeIn(reduceMotion = reduceMotion)
    val expandedId by homeViewModel.expandedSnapshotId.collectAsStateWithLifecycle()
    val expandedCelestial by homeViewModel.expandedCelestialSnapshot.collectAsStateWithLifecycle()
    val currentTurning = turningMarkerForToday().forHemisphere(hemisphere)
    // Connecting thread: turning accent × 0.85 on solstice/equinox days,
    // else the season base (moss/rust/dawn/ink) + a Moderate seasonal
    // shift. iOS InkScrollView.swift:657-674.
    val strokes: List<CalligraphyStrokeSpec> = remember(snapshots, hemisphere, rawBase) {
        snapshots.map { snap ->
            CalligraphyStrokeSpec(
                uuid = snap.uuid,
                startMillis = snap.startMs,
                distanceMeters = snap.distanceM,
                averagePaceSecPerKm = snap.averagePaceSecPerKm,
                ink = walkThreadColor(snap.startMs, rawBase, hemisphere),
            )
        }
    }
    // Dots are brighter than the thread: the turning accent at full
    // opacity, else the season base + a Full seasonal shift. iOS
    // WalkDotView.swift:166-180.
    val dotColors: List<Color> = remember(snapshots, hemisphere, rawBase) {
        snapshots.map { snap -> walkDotColor(snap.startMs, rawBase, hemisphere) }
    }
    val dotYsPx = remember(snapshots, topInsetPx, verticalSpacingPx) {
        snapshots.indices.map {
            topInsetPx + verticalSpacingPx * it + verticalSpacingPx / 2f
        }
    }
    val dotKinds = remember(snapshots) { snapshots.map(::dotHapticKind) }
    val hapticState = remember(snapshots, dotThresholdPx, milestoneThresholdPx, largeDotCutoffPx) {
        ScrollHapticState(
            dotPositionsPx = dotYsPx,
            dotSizesPx = sizesPx,
            milestonePositionsPx = emptyList(),
            dotKinds = dotKinds,
            largeDotCutoffPx = largeDotCutoffPx,
            dotThresholdPx = dotThresholdPx,
            milestoneThresholdPx = milestoneThresholdPx,
        )
    }

    val scrollState = rememberScrollState()
    LaunchedEffect(scrollState, hapticState) {
        snapshotFlow { scrollState.value }.collectLatest { offsetPx ->
            // viewportCenter in journal-canvas space.
            val vH = scrollState.viewportSize.toFloat()
            val centerPx = offsetPx + vH / 2f
            val event = hapticState.handleViewportCenterPx(centerPx)
            dispatcher.dispatch(event)
        }
    }

    val titleHeightDp = JOURNAL_TITLE_TOTAL_HEIGHT
    val hazeState = remember { HazeState() }
    Box(modifier = Modifier.fillMaxSize()) {
        // Scroll content lives at the back of the stack. hazeSource
        // is applied per-scroll-container (the Loaded Column) so the
        // title overlay's hazeEffect captures the actual scrolling
        // layer. Empty/Loading branches don't scroll and don't need it.
        Box(modifier = Modifier.fillMaxSize()) {
                when (val s = journalState) {
                    JournalUiState.Loading -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = pilgrimColors.stone,
                            )
                        }
                    }
                    JournalUiState.Empty -> {
                        EmptyJournalState(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(PilgrimSpacing.big),
                        )
                    }
                    is JournalUiState.Loaded -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .hazeSource(hazeState)
                                .verticalScroll(scrollState)
                                .padding(bottom = 120.dp),
                        ) {
                            // Reserve vertical space equal to the floating
                            // title's measured height so the first scroll
                            // entry sits just below the header at rest;
                            // scrolling reveals content sliding under the
                            // semi-transparent title.
                            Spacer(Modifier.height(titleHeightDp))
                            // Stage 14-BCD task 2: turning-day banner. Zero
                            // height when today is not an equinox/solstice.
                            TurningDayBanner(
                                marker = currentTurning,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            // Scrolls past as user scrolls down.
                            val nowMs = remember(s.summary) { System.currentTimeMillis() }
                            JourneySummaryHeader(
                                summary = s.summary,
                                units = units,
                                nowMs = nowMs,
                            )

                            // Calligraphy + dots + per-dot distance
                            // labels + month markers, all laid out in a
                            // single Box sized to the canvas total.
                            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                                val widthPx = with(density) { maxWidth.toPx() }
                                val canvasHeight = JOURNAL_TOP_INSET_DP +
                                    JOURNAL_ROW_HEIGHT * s.snapshots.size
                                // Stage 14-BCD task 9: compute dot
                                // positions once for the canvas, then
                                // share them with overlay calculators.
                                val dotPositionsList: List<DotPosition> =
                                    remember(strokes, widthPx) {
                                        dotPositions(
                                            strokes = strokes,
                                            widthPx = widthPx,
                                            verticalSpacingPx = verticalSpacingPx,
                                            topInsetPx = topInsetPx,
                                            maxMeanderPx = maxMeanderPx,
                                        )
                                    }
                                val meanderXs = remember(dotPositionsList) {
                                    dotPositionsList.map { it.centerXPx }
                                }
                                val lunarMarkers =
                                    remember(s.snapshots, dotPositionsList, widthPx) {
                                        computeLunarMarkers(
                                            s.snapshots,
                                            dotPositionsList,
                                            widthPx,
                                        )
                                    }
                                val milestoneMarkers =
                                    remember(s.snapshots, dotPositionsList) {
                                        computeMilestonePositions(
                                            s.snapshots,
                                            dotPositionsList,
                                        )
                                    }
                                val dateDividers = remember(
                                    s.snapshots,
                                    dotPositionsList,
                                    widthPx,
                                    monthMarginPx,
                                ) {
                                    computeDateDividers(
                                        snapshots = s.snapshots,
                                        dotPositions = dotPositionsList,
                                        viewportWidthPx = widthPx,
                                        monthMarginPx = monthMarginPx,
                                        locale = Locale.getDefault(),
                                        zone = ZoneId.systemDefault(),
                                    )
                                }
                                // iOS InkScrollView.swift:75 applies
                                // `.blur(radius: 0.6)` for a soft-ink
                                // feel. API 31+ only on Android.
                                val calligraphyBlur =
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                        Modifier.blur(0.6.dp, BlurredEdgeTreatment.Unbounded)
                                    } else {
                                        Modifier
                                    }

                                val rustColor = pilgrimColors.rust
                                val dawnColor = pilgrimColors.dawn
                                val fallbackInk = pilgrimColors.ink
                                val fogColor = pilgrimColors.fog
                                val microStyle = pilgrimType.micro
                                val captionStyle = pilgrimType.caption

                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(canvasHeight),
                                ) {
                                    // Stage 14-BCD task 7: cascading
                                    // fade-in. Lambda-form graphicsLayer
                                    // (NOT Modifier.alpha) per Stage 5-A.
                                    // Per-frame alpha must be captured
                                    // into a Composable-scope local since
                                    // dotAlpha/segmentAlpha are themselves
                                    // @Composable (they call
                                    // animateFloatAsState).
                                    val segmentAlpha0 = fadeInState.segmentAlpha(0)
                                    CalligraphyPath(
                                        strokes = strokes,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .graphicsLayer { alpha = segmentAlpha0 }
                                            .then(calligraphyBlur),
                                        verticalSpacing = JOURNAL_ROW_HEIGHT,
                                        topInset = JOURNAL_TOP_INSET_DP,
                                        maxMeander = JOURNAL_MAX_MEANDER,
                                    )
                                    s.snapshots.forEachIndexed { index, snap ->
                                        val dotSizeDp = WalkDotMath.dotSize(snap.durationSec)
                                        val xPx = meanderXs.getOrNull(index)
                                            ?: (widthPx / 2f)
                                        val yPx = dotYsPx.getOrNull(index)
                                            ?: (verticalSpacingPx * index)
                                        val opacity = WalkDotMath.dotOpacity(
                                            index,
                                            s.snapshots.size,
                                        )
                                        val labelAlpha = WalkDotMath.labelOpacity(
                                            index,
                                            s.snapshots.size,
                                        )
                                        val perDotAlpha = fadeInState.dotAlpha(index)
                                        val perSceneryAlpha = fadeInState.sceneryAlpha(index)
                                        val isDotRightOfCenter = xPx > widthPx / 2f
                                        val labelXPx = if (isDotRightOfCenter) {
                                            xPx - labelOffsetPx
                                        } else {
                                            xPx + labelOffsetPx
                                        }
                                        val labelYPx = yPx + labelYOffsetPx
                                        val distanceText = remember(snap.distanceM, units) {
                                            val l = WalkFormat.distanceLabel(snap.distanceM, units)
                                            "${l.value}${l.unit}"
                                        }

                                        // Animated scenery — drawn
                                        // behind the dot. Keyed on the
                                        // whole snapshot: the placement
                                        // also depends on threshold /
                                        // foundPlaces / isSeek (U14) and
                                        // isHonor / honorArrivals.
                                        val scenery = remember(snap) {
                                            SceneryGenerator.pick(snap)
                                        }
                                        if (scenery != null) {
                                            // iOS InkScrollView+Scenery.swift:19-23@c1745e8 —
                                            // 32 + variation × 24. (a658b5fb's 20-36 dp
                                            // shrink reverted after side-by-side QA.)
                                            val sceneryBaseSizeDp = 32f
                                            val sceneryVariation = remember(snap.uuid) {
                                                SceneryGenerator.sizeVariation01(snap)
                                            }
                                            val scenerySizeDp = sceneryBaseSizeDp + sceneryVariation.toFloat() * 24f
                                            val scenerySizePx = with(density) { scenerySizeDp.dp.toPx() }
                                            val sceneryBoxPx = scenerySizePx * 2f
                                            // Dot-relative placement — an offset from the
                                            // dot's own canvas center, never an absolute
                                            // scroll coordinate (iOS 3f9d3db bug class;
                                            // U16 spec § 4).
                                            val sceneryCenter = sceneryCenterPx(
                                                dotXPx = xPx,
                                                dotYPx = yPx,
                                                scenerySizePx = scenerySizePx,
                                                side = scenery.side,
                                                jitterPx = with(density) { scenery.offset.dp.toPx() },
                                                clearancePx = with(density) { 40.dp.toPx() },
                                                liftPx = with(density) { 4.dp.toPx() },
                                            )
                                            // The item ages with its walk (the dot's own
                                            // fade); seeking gates refuse the fade — old
                                            // stone grows older, not fainter (6e80a91).
                                            val sceneryAge = sceneryAgeAlpha(scenery.gateKind, opacity)
                                            val parallaxWeightPx =
                                                with(density) { scenery.type.parallaxWeightDp.dp.toPx() }
                                            Box(
                                                modifier = Modifier
                                                    .offset {
                                                        IntOffset(
                                                            (sceneryCenter.x - sceneryBoxPx / 2f).toInt(),
                                                            (sceneryCenter.y - sceneryBoxPx / 2f).toInt(),
                                                        )
                                                    }
                                                    .size(scenerySizeDp.dp * 2f)
                                                    .graphicsLayer {
                                                        alpha = perSceneryAlpha * sceneryAge
                                                        // Per-type depth of field. Lambda-form
                                                        // scroll reads (Stage 5-A): the scroll
                                                        // invalidates only this layer's
                                                        // placement, never composition. Stays
                                                        // live under reduce-motion — iOS
                                                        // applies its .visualEffect
                                                        // unconditionally (scroll-driven, not
                                                        // autonomous).
                                                        translationX = sceneryParallaxXPx(
                                                            sceneryCenterYPx = sceneryCenter.y,
                                                            scrollOffsetPx = scrollState.value.toFloat(),
                                                            viewportHeightPx = scrollState.viewportSize.toFloat(),
                                                            weightPx = parallaxWeightPx,
                                                        )
                                                    }
                                                    .semantics { contentDescription = "" },
                                            ) {
                                                SceneryItem(
                                                    placement = scenery,
                                                    snapshot = snap,
                                                    sizeDp = scenerySizeDp.dp,
                                                    hemisphere = hemisphere,
                                                )
                                            }
                                        }
                                        val dotColor = dotColors.getOrNull(index)
                                            ?: fallbackInk
                                        // WalkDot's outer box is
                                        // max(44dp, 3.5×size) for live dots
                                        // and a fixed 44dp for archived
                                        // rings (iOS a11y tap-target frame),
                                        // so center on half the ACTUAL box.
                                        val dotBoxHalfPx = with(density) {
                                            (WalkDotMath.dotBoxDp(dotSizeDp, snap.isArchived) / 2f).dp.toPx()
                                        }
                                        WalkDot(
                                            snapshot = snap,
                                            sizeDp = dotSizeDp,
                                            color = dotColor,
                                            talkColor = rustColor,
                                            meditateColor = dawnColor,
                                            opacity = opacity,
                                            isNewest = index == 0,
                                            isArchived = snap.isArchived,
                                            contentDescription = "walk dot $index",
                                            onTap = {
                                                homeViewModel.setExpandedSnapshotId(snap.id)
                                            },
                                            modifier = Modifier
                                                .offset {
                                                    IntOffset(
                                                        (xPx - dotBoxHalfPx).toInt(),
                                                        (yPx - dotBoxHalfPx).toInt(),
                                                    )
                                                }
                                                .graphicsLayer { alpha = perDotAlpha },
                                        )
                                        Text(
                                            text = distanceText,
                                            style = microStyle,
                                            color = fogColor.copy(alpha = 0.5f * labelAlpha),
                                            modifier = Modifier
                                                .offset {
                                                    IntOffset(
                                                        labelXPx.toInt(),
                                                        labelYPx.toInt(),
                                                    )
                                                }
                                                .graphicsLayer { alpha = perDotAlpha }
                                                .semantics {
                                                    contentDescription = ""
                                                },
                                        )
                                    }

                                    // Stage 14-BCD task 5: extracted
                                    // date dividers. Replaces the
                                    // inline showMonth + monthText block.
                                    dateDividers.forEach { divider ->
                                        val dividerAlpha = fadeInState.dotAlpha(divider.idTag)
                                        Text(
                                            text = divider.text,
                                            style = captionStyle,
                                            color = fogColor.copy(alpha = 0.5f),
                                            modifier = Modifier
                                                .offset {
                                                    IntOffset(
                                                        divider.xPx.toInt(),
                                                        divider.yPx.toInt(),
                                                    )
                                                }
                                                .graphicsLayer { alpha = dividerAlpha }
                                                .semantics {
                                                    contentDescription = ""
                                                },
                                        )
                                    }

                                    // Stage 14-BCD task 3: lunar markers.
                                    // Half of the 10dp marker, in px, so the
                                    // dot centers on the meander point on
                                    // every density. Prior raw `5f` literal
                                    // was px, not dp-converted, which
                                    // off-centered the marker by ~10px on
                                    // 3x-density screens.
                                    val lunarHalfPx = with(LocalDensity.current) { 5.dp.toPx() }
                                    lunarMarkers.forEachIndexed { idx, marker ->
                                        val lunarAlpha = fadeInState.dotAlpha(idx)
                                        Box(
                                            modifier = Modifier
                                                .offset {
                                                    IntOffset(
                                                        (marker.xPx - lunarHalfPx).toInt(),
                                                        (marker.yPx - lunarHalfPx).toInt(),
                                                    )
                                                }
                                                .size(10.dp)
                                                .graphicsLayer { alpha = lunarAlpha },
                                        ) {
                                            LunarMarkerDot(
                                                isFullMoon = marker.illumination > 0.5,
                                            )
                                        }
                                    }

                                    // Stage 14-BCD task 4: milestone bars.
                                    milestoneMarkers.forEachIndexed { idx, m ->
                                        val milestoneAlpha = fadeInState.dotAlpha(idx)
                                        MilestoneMarker(
                                            distanceM = m.distanceM,
                                            units = units,
                                            modifier = Modifier
                                                .offset {
                                                    IntOffset(0, m.yPx.toInt())
                                                }
                                                .fillMaxWidth()
                                                .graphicsLayer { alpha = milestoneAlpha },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

        // iOS-parity sticky title — Box-shaped backdrop blur extends
        // 24dp past the title bottom so the progressive gradient has
        // room to fade fully to zero. Tint is forced transparent so
        // there's no residual color at the gradient tail; combined
        // with intensity=0 the bottom of the strip is truly invisible
        // and there's no hard edge line. Title text overlays via
        // zIndex so it sits cleanly inside the upper blur region.
        val parchmentColor = pilgrimColors.parchment
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(JOURNAL_TITLE_TOTAL_HEIGHT + 12.dp)
                .zIndex(1f)
                .hazeEffect(state = hazeState) {
                    progressive = HazeProgressive.verticalGradient(
                        startIntensity = 1f,
                        endIntensity = 0f,
                    )
                    backgroundColor = parchmentColor
                    tints = listOf(HazeTint(Color.Transparent))
                    noiseFactor = 0f
                },
        )
        Text(
            text = stringResource(R.string.home_title),
            style = pilgrimType.heading,
            color = pilgrimColors.ink,
            modifier = Modifier
                .fillMaxWidth()
                .zIndex(2f)
                .padding(top = JOURNAL_TITLE_OUTER_TOP)
                .padding(
                    top = JOURNAL_TITLE_INNER_TOP,
                    bottom = JOURNAL_TITLE_INNER_BOTTOM,
                ),
            textAlign = TextAlign.Center,
        )

        // Stage 14-BCD task 9: ExpandCardSheet observation. Outside the
        // scroll Column so the modal sheet floats over the entire screen.
        // Stale-id guard handles a walk being deleted while the sheet
        // is open.
        LaunchedEffect(snapshots, expandedId) {
            val id = expandedId
            if (id != null && snapshots.none { it.id == id }) {
                homeViewModel.setExpandedSnapshotId(null)
            }
        }
        val expandedSnap = expandedId?.let { id ->
            snapshots.firstOrNull { it.id == id }
        }
        // Hold the LAST non-null snapshot in remember so the
        // AnimatedVisibility exit animation has a snapshot to render
        // while sliding out — after the user taps dismiss, expandedId
        // flips to null, so without this cache the card would
        // disappear instantly with no exit motion.
        val lastSnapshot = androidx.compose.runtime.remember {
            androidx.compose.runtime.mutableStateOf<WalkSnapshot?>(null)
        }
        if (expandedSnap != null) lastSnapshot.value = expandedSnap
        val renderSnap = lastSnapshot.value
        // iOS spring(0.25) approximated with a medium-stiffness Compose
        // spring; slide-from-bottom + fade matches the iOS transition
        // `.move(edge: .bottom).combined(with: .opacity)`.
        androidx.compose.animation.AnimatedVisibility(
            visible = expandedSnap != null && renderSnap != null,
            enter = androidx.compose.animation.slideInVertically(
                animationSpec = androidx.compose.animation.core.spring(
                    dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
                    stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow,
                ),
                initialOffsetY = { it },
            ) + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.slideOutVertically(
                animationSpec = androidx.compose.animation.core.tween(durationMillis = 220),
                targetOffsetY = { it },
            ) + androidx.compose.animation.fadeOut(),
            // iOS InkScrollView.swift:45,317-322@v1.6.0 — the dismiss
            // backdrop spans the full viewport so a tap anywhere
            // outside the card closes it. The 88.dp lift above the
            // floating pill nav now lives on the inner card Box inside
            // ExpandCardSheet. zIndex(2f) forces the modal in front of
            // the FAB despite declaration order; the FAB block is
            // mutually exclusive (visible only when expandedId == null).
            modifier = Modifier
                .fillMaxSize()
                .zIndex(2f),
        ) {
            renderSnap?.let { snap ->
                val seasonColor = walkDotColor(snap.startMs, rawBase, hemisphere)
                ExpandCardSheet(
                    snapshot = snap,
                    celestial = expandedCelestial,
                    seasonColor = seasonColor,
                    units = units,
                    isShared = snap.isShared,
                    onViewDetails = { id ->
                        homeViewModel.setExpandedSnapshotId(null)
                        onEnterWalkSummary(id)
                    },
                    onDismissRequest = { homeViewModel.setExpandedSnapshotId(null) },
                )
            }
        }

        // Goshuin FAB. iOS GoshuinFAB.swift@db4196e:
        //   Circle .fill(parchmentTertiary) .frame(56, 56)
        //     .overlay(Circle().stroke(stone.opacity(0.3), lineWidth: 1))
        //     .shadow(color: .black.opacity(0.2), radius: 10, y: 5)
        //   thumbnail Image .frame(44, 44) .clipShape(Circle())
        // iOS v1.6.0 — hide while a walk popup is expanded so the seal
        // doesn't float above the modal. AnimatedVisibility cross-fades
        // the transition.
        androidx.compose.animation.AnimatedVisibility(
            visible = expandedId == null,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 12.dp, bottom = 96.dp, top = PilgrimSpacing.big, start = PilgrimSpacing.big),
            enter = androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.fadeOut(),
        ) {
            GoshuinFab(seal = latestSealBitmap, onClick = onEnterGoshuin)
        }
        // The seal is in the other corner.
        val walks = (journalState as? JournalUiState.Loaded)?.snapshots?.size ?: 0
        InkInvitation(walks, isHidden = expandedId != null, Modifier.align(Alignment.BottomStart).padding(start = PilgrimSpacing.normal, end = 80.dp, bottom = 96.dp))
    }
}

/** The way into the seals and the paintings, from either Journal. */
@Composable
internal fun GoshuinFab(seal: ImageBitmap?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val label = stringResource(R.string.home_action_view_goshuin)
    Box(
        modifier = modifier
            .shadow(elevation = 6.dp, shape = CircleShape)
            .size(56.dp)
            .clip(CircleShape)
            .background(pilgrimColors.parchmentTertiary)
            .border(width = 1.dp, color = pilgrimColors.stone.copy(alpha = 0.3f), shape = CircleShape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        if (seal != null) {
            Image(
                painter = BitmapPainter(seal),
                contentDescription = null,
                modifier = Modifier.size(44.dp).clip(CircleShape),
            )
        } else {
            Icon(
                imageVector = Icons.Outlined.Explore,
                contentDescription = null,
                tint = pilgrimColors.stone,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/**
 * Gates and cairns speak their own touch — same decision order as
 * SceneryGenerator.pick's deterministic branch, duplicated exactly as
 * iOS duplicates it in configureHaptics
 * (InkScrollView.swift:692-697@7c200bf). The staffs share the cairn's
 * touch. DotHapticKindLockstepTest pins the two sites against each other
 * so a one-sided edit can't ship a gate haptic with no gate on screen.
 */
internal fun dotHapticKind(snapshot: WalkSnapshot): DotHapticKind = when {
    snapshot.threshold != null -> DotHapticKind.Gate
    snapshot.isSeek && snapshot.foundPlaces > 0 -> DotHapticKind.Cairn
    snapshot.isHonor && snapshot.honorArrivals > 0 -> DotHapticKind.Cairn
    else -> DotHapticKind.Plain
}

