// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.background
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import kotlin.math.roundToInt
import org.walktalkmeditate.pilgrim.BuildConfig
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.ui.design.LocalReduceMotion
import org.walktalkmeditate.pilgrim.ui.ink.ClockColor
import org.walktalkmeditate.pilgrim.ui.ink.INK_TOP_WORDS
import org.walktalkmeditate.pilgrim.ui.ink.InkSettingsTop
import org.walktalkmeditate.pilgrim.ui.ink.InkHomeGuide
import org.walktalkmeditate.pilgrim.ui.ink.InkSwitchViewModel
import org.walktalkmeditate.pilgrim.ui.ink.InkThemes
import org.walktalkmeditate.pilgrim.ui.ink.InkViewsViewModel
import org.walktalkmeditate.pilgrim.ui.ink.LocalInkSwitch
import org.walktalkmeditate.pilgrim.ui.ink.behindBars
import org.walktalkmeditate.pilgrim.ui.ink.inkPaper
import org.walktalkmeditate.pilgrim.ui.settings.about.PilgrimLogo
import org.walktalkmeditate.pilgrim.ui.settings.connect.ConnectCard
import org.walktalkmeditate.pilgrim.ui.settings.data.DataCard
import org.walktalkmeditate.pilgrim.ui.settings.data.MapsRowViewModel
import org.walktalkmeditate.pilgrim.ui.settings.data.WaysRowViewModel
import org.walktalkmeditate.pilgrim.ui.settings.permissions.PermissionsCard
import org.walktalkmeditate.pilgrim.ui.settings.practice.PracticeCard
import org.walktalkmeditate.pilgrim.ui.settings.voice.VoiceCard
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimColors
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimType
import org.walktalkmeditate.pilgrim.ui.walk.ModelDownloadSheet
import org.walktalkmeditate.pilgrim.ui.walk.ModelDownloadViewModel
import org.walktalkmeditate.pilgrim.ui.walk.reliquary.isPhotosPermissionGranted
import org.walktalkmeditate.pilgrim.ui.walk.reliquary.photoPermissionsToRequest

/**
 * Settings scaffold. Card-based layout matching iOS exactly: no nav
 * bar, a centered "Settings" title at the top of the scroll content,
 * then cards spaced evenly down the page. Stage 10-A lands this
 * scaffolding plus AtmosphereCard + the existing CollectiveStats
 * card; subsequent stages absorb Voice Guides + Soundscapes into
 * proper cards (Voice card / Bells & Soundscapes card).
 *
 * Navigation is funneled through a single [SettingsAction] channel —
 * the host (PilgrimNavHost) routes each action to a navController
 * call or system Intent dispatch. New cards extend [SettingsAction]
 * without changing this signature.
 */
@Composable
internal fun SettingsScreen(
    onAction: (SettingsAction) -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
    modelDownloadViewModel: ModelDownloadViewModel = hiltViewModel(),
    waysRowViewModel: WaysRowViewModel = hiltViewModel(),
    mapsRowViewModel: MapsRowViewModel = hiltViewModel(),
    inkSwitchViewModel: InkSwitchViewModel = hiltViewModel(),
    inkViewsViewModel: InkViewsViewModel = hiltViewModel(),
) {
    val inkEnabled by inkSwitchViewModel.isOn.collectAsStateWithLifecycle()
    val showsWays by waysRowViewModel.shown.collectAsStateWithLifecycle()
    val waysTotals by waysRowViewModel.totals.collectAsStateWithLifecycle()
    val mapsDetail by mapsRowViewModel.detail.collectAsStateWithLifecycle()
    // iOS counts on each appearance of the card; returning from the list re-enters here.
    LaunchedEffect(Unit) {
        waysRowViewModel.refresh()
        mapsRowViewModel.refresh()
    }
    val stats by viewModel.stats.collectAsStateWithLifecycle()
    val routeCatalog by viewModel.routeCatalog.collectAsStateWithLifecycle()
    val optIn by viewModel.optIn.collectAsStateWithLifecycle()
    val appearanceMode by viewModel.appearanceMode.collectAsStateWithLifecycle()
    val soundsEnabled by viewModel.soundsEnabled.collectAsStateWithLifecycle()
    val distanceUnits by viewModel.distanceUnits.collectAsStateWithLifecycle()
    val beginWithIntention by viewModel.beginWithIntention.collectAsStateWithLifecycle()
    val celestialAwareness by viewModel.celestialAwarenessEnabled.collectAsStateWithLifecycle()
    val zodiacSystem by viewModel.zodiacSystem.collectAsStateWithLifecycle()
    val walkReliquary by viewModel.walkReliquaryEnabled.collectAsStateWithLifecycle()
    val autoPlayWhisper by viewModel.autoPlayWhisperOnProximity.collectAsStateWithLifecycle()
    val voiceCardState by viewModel.voiceCardState.collectAsStateWithLifecycle()
    // U11: model delivery state for the VoiceCard row + download sheet
    // (parity spec docs/parity/2026-07-26-port-download-ux-u11.md,
    // section 1). Rides the shared ModelDownloadViewModel rather than
    // SettingsViewModel so the row and the sheet read one source.
    val whisperModelState by modelDownloadViewModel.modelState.collectAsStateWithLifecycle()
    var showModelDownloadSheet by rememberSaveable { mutableStateOf(false) }
    val practiceSummary by viewModel.practiceSummary.collectAsStateWithLifecycle()
    val milestone by viewModel.milestone.collectAsStateWithLifecycle()
    // iOS parity: enabling the reliquary requests photo access. The
    // note shows only when that request is denied. Screen-level
    // transient state; survives rotation via rememberSaveable.
    var showPhotosDeniedNote by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val photoPermContract = remember {
        ActivityResultContracts.RequestMultiplePermissions()
    }
    val photoPermLauncher = rememberLauncherForActivityResult(photoPermContract) {
        val granted = isPhotosPermissionGranted(context)
        viewModel.onPhotoPermissionResult(granted)
        // The revert goes through the ViewModel, not onSetWalkReliquary,
        // so the note survives it, as iOS intends.
        showPhotosDeniedNote = !granted
    }
    // rememberLazyListState wraps a rememberSaveable internally — without
    // it, rotating the device would yank the user back to the top of
    // Settings instead of preserving their scroll position.
    val listState = rememberLazyListState()
    val isInk = inkEnabled == true
    val paper = inkPaper()
    val inkViews = inkViewsViewModel.views
    val views by inkViews.state.collectAsStateWithLifecycle()
    LaunchedEffect(isInk, paper) { if (isInk) inkViews.paint(paper) else if (inkEnabled == false) inkViews.forget() }
    DisposableEffect(inkViewsViewModel) {
        inkViewsViewModel.keep()
        onDispose { inkViewsViewModel.letGo() }
    }
    var isHomeShown by rememberSaveable { mutableStateOf(false) }
    val inkSwitch = LocalInkSwitch.current
    val isStill = LocalReduceMotion.current
    var inkSwitchPlace by remember { mutableStateOf(Offset.Zero) }
    // The switch follows the finger, and the page a little later. Until then a second touch must mean the opposite of the first.
    var askedInk by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(inkEnabled) { if (inkEnabled == askedInk) askedInk = null }
    val bars = WindowInsets.systemBars.asPaddingValues()
    val clock = bars.calculateTopPadding()
    LaunchedEffect(Unit) { viewModel.fetchOnAppear() }
    Scaffold(
        // Stage 9.5-A: PilgrimNavHost's outer Scaffold already consumed
        // the system bar insets; nesting this Scaffold with the default
        // contentWindowInsets = WindowInsets.safeDrawing would re-apply
        // them and add a visible gap above the bottom nav + below the
        // status bar. Pass WindowInsets(0) so the inner Scaffold doesn't
        // double-count.
        contentWindowInsets = WindowInsets(0),
        // With Ink on, today's mountains reach up behind the clock.
        modifier = if (isInk) Modifier.behindBars(bars) else Modifier,
        containerColor = pilgrimColors.parchment,
    ) { padding ->
        // Reserve just past the glyph baseline (16+8+22 ≈ 48dp) — same
        // tuned constant as HomeScreen so the first card sits flush
        // below the title without iOS-mismatch over-padding.
        val titleHeightDp = 48.dp
        val hazeState = remember { HazeState() }
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            val wholeLand = (maxWidth * INK_TOP_WORDS - clock - titleHeightDp).coerceAtLeast(0.dp)
            // On a wide screen the top of its sky is left out, or there would be nothing but mountains.
            val land = if (isInk) wholeLand.coerceAtMost(maxHeight * 0.45f) else 0.dp
            // The land comes and goes above, and the switch stays under the finger.
            val landPx = with(LocalDensity.current) { land.toPx() }
            val laid = remember { arrayOf<Float?>(null) }
            // Before the list is measured again, or it would already have moved on to another item.
            SideEffect {
                if (inkEnabled == null) return@SideEffect
                val more = landPx - (laid[0] ?: landPx)
                laid[0] = landPx
                if (more != 0f && listState.firstVisibleItemIndex == 0) {
                    listState.requestScrollToItem(0, (listState.firstVisibleItemScrollOffset + more).roundToInt().coerceAtLeast(0))
                }
            }
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .hazeSource(hazeState),
                state = listState,
                contentPadding = PaddingValues(top = titleHeightDp + (if (isInk) clock else 0.dp), bottom = 120.dp + (if (isInk) bars.calculateBottomPadding() else 0.dp)),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
            item {
                Box {
                    if (isInk) {
                        InkSettingsTop(views, paper, Modifier.layout { measurable, constraints ->
                            // It takes no room, and begins at the top of the screen.
                            val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
                            layout(placeable.width, 0) { placeable.place(0, -(titleHeightDp + clock + wholeLand - land).roundToPx()) }
                        })
                    }
                PracticeSummaryHeader(
                    modifier = Modifier.padding(top = land),
                    walkCount = practiceSummary.walkCount,
                    totalDistanceMeters = practiceSummary.totalDistanceMeters,
                    totalMeditationSeconds = practiceSummary.totalMeditationSeconds,
                    firstWalkInstant = practiceSummary.firstWalkInstant,
                    distanceUnits = distanceUnits,
                    collectiveStats = stats,
                    routeCatalog = routeCatalog,
                    milestone = milestone,
                    onMilestoneShown = viewModel::onMilestoneShown,
                    onMilestoneDismiss = viewModel::dismissMilestone,
                )
                }
            }
            item {
                PracticeCard(
                    beginWithIntention = beginWithIntention,
                    onSetBeginWithIntention = viewModel::setBeginWithIntention,
                    celestialAwareness = celestialAwareness,
                    onSetCelestialAwareness = viewModel::setCelestialAwarenessEnabled,
                    zodiacSystem = zodiacSystem,
                    onSetZodiacSystem = viewModel::setZodiacSystem,
                    distanceUnits = distanceUnits,
                    onSetDistanceUnits = viewModel::setDistanceUnits,
                    walkWithCollective = optIn,
                    onSetWalkWithCollective = viewModel::setOptIn,
                    autoPlayWhisper = autoPlayWhisper,
                    onSetAutoPlayWhisper = viewModel::setAutoPlayWhisperOnProximity,
                    walkReliquary = walkReliquary,
                    onSetWalkReliquary = { enabled ->
                        // Persist ON now; the permission callback reverts
                        // it on denial and shows the note. iOS writes
                        // only after a grant, but likewise snaps the
                        // switch back off on denial and keeps the note
                        // (`PracticeCard.swift:95-98@7c200bf`).
                        viewModel.setWalkReliquaryEnabled(enabled)
                        when {
                            !enabled -> showPhotosDeniedNote = false
                            isPhotosPermissionGranted(context) ->
                                showPhotosDeniedNote = false
                            else -> photoPermLauncher.launch(
                                photoPermissionsToRequest(),
                            )
                        }
                    },
                    showPhotosDeniedNote = showPhotosDeniedNote,
                )
            }
            // iOS card order: Practice → Atmosphere → Voice → Permissions
            // → Data → Connect → About. Stage 10-D originally landed
            // VoiceCard before AtmosphereCard; reordered here for iOS
            // pixel-parity per user request.
            item {
                AtmosphereCard(
                    currentMode = appearanceMode,
                    soundsEnabled = soundsEnabled,
                    onSetSoundsEnabled = viewModel::setSoundsEnabled,
                    onAction = onAction,
                    inkEnabled = askedInk ?: inkEnabled ?: false,
                    onSetInkEnabled = { isOn ->
                        askedInk = isOn
                        inkSwitch?.turn(isOn, inkSwitchPlace, isStill) { inkSwitchViewModel.set(isOn) } ?: inkSwitchViewModel.set(isOn)
                    },
                    onPlaceInkSwitch = { inkSwitchPlace = it },
                    themes = if (isInk) ({ InkThemes(views, appearanceMode, viewModel::setAppearanceMode) }) else null,
                    onOpenHome = if (isInk) ({ isHomeShown = true }) else null,
                )
            }
            item {
                VoiceCard(
                    state = voiceCardState,
                    modelState = whisperModelState,
                    onSetVoiceGuideEnabled = viewModel::setVoiceGuideEnabled,
                    onSetAutoTranscribe = viewModel::setAutoTranscribe,
                    onSetThreadsEnabled = viewModel::setThreadsEnabled,
                    onOpenVoiceGuides = { onAction(SettingsAction.OpenVoiceGuides) },
                    onOpenRecordings = { onAction(SettingsAction.OpenRecordings) },
                    onOpenModelDownload = { showModelDownloadSheet = true },
                )
            }
            item {
                PermissionsCard(onAction = onAction)
            }
            item {
                DataCard(
                    onAction = onAction,
                    showsWays = showsWays,
                    waysTotals = waysTotals,
                    showsMaps = showsWays,
                    mapsDetail = mapsDetail,
                )
            }
            item {
                ConnectCard(onAction = onAction)
            }
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .settingsCard()
                        .clickable(onClickLabel = stringResource(R.string.settings_about_pilgrim)) {
                            onAction(SettingsAction.OpenAbout)
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PilgrimLogo(size = 24.dp, breathing = true)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.settings_about_pilgrim),
                        style = pilgrimType.body,
                        color = pilgrimColors.ink,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = BuildConfig.VERSION_NAME.removeSuffix("-debug"),
                        style = pilgrimType.caption,
                        color = pilgrimColors.fog,
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = pilgrimColors.fog,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            }

            // iOS-parity sticky title — Box-shaped backdrop blur extends
            // 24dp past the title bottom; transparent tint + zero noise
            // make the gradient tail fully invisible (no hard edge).
            val parchmentColor = pilgrimColors.parchment
            // The sky needs no name over it, and the tab below has it. Farther down, paper lies behind the clock again.
            val top = with(LocalDensity.current) { land.toPx() }
            val isUnderSky by remember(top) { derivedStateOf { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < top } }
            if (isInk) ClockColor(isDark = views.today?.isDarkAbove?.takeIf { isUnderSky } ?: (paper != InkPaper.LIGHT))
            if (isInk) {
                if (!isUnderSky) Box(
                    Modifier.fillMaxWidth().height(clock + 24.dp).zIndex(1f)
                        .background(Brush.verticalGradient(0f to parchmentColor, 0.6f to parchmentColor, 1f to parchmentColor.copy(alpha = 0f))),
                )
            } else Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(titleHeightDp + 12.dp)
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
            if (!isInk) Text(
                text = stringResource(R.string.settings_title),
                style = pilgrimType.heading,
                color = pilgrimColors.ink,
                modifier = Modifier
                    .fillMaxWidth()
                    .zIndex(2f)
                    .padding(top = 16.dp)
                    .padding(top = 8.dp, bottom = 16.dp),
                textAlign = TextAlign.Center,
            )
        }
    }

    if (isHomeShown && isInk) InkHomeGuide(paper, onDismiss = { isHomeShown = false })

    if (showModelDownloadSheet) {
        ModelDownloadSheet(
            onDismiss = { showModelDownloadSheet = false },
            viewModel = modelDownloadViewModel,
        )
    }
}

