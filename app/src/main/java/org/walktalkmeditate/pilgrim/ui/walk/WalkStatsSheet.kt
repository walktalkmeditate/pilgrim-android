// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.walk

import android.Manifest
import android.content.res.Resources
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.SelfImprovement
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.data.sounds.LocalSoundsEnabled
import org.walktalkmeditate.pilgrim.data.units.UnitSystem
import org.walktalkmeditate.pilgrim.domain.WalkState
import org.walktalkmeditate.pilgrim.domain.isInProgress
import org.walktalkmeditate.pilgrim.permissions.PermissionChecks
import org.walktalkmeditate.pilgrim.ui.honor.ListeningChip
import org.walktalkmeditate.pilgrim.ui.honor.WayRelation
import org.walktalkmeditate.pilgrim.ui.honor.WayStampNotice
import org.walktalkmeditate.pilgrim.ui.theme.PilgrimSpacing
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimColors
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimType
import org.walktalkmeditate.pilgrim.ui.walk.summary.RouteSegmentColors

/**
 * Bottom-sheet overlay for the Active Walk screen. Two detents
 * ([SheetState.Minimized] / [SheetState.Expanded]).
 *
 * [SheetContentSwitcher] composes only the variant matching the
 * current detent, so the sheet's measured height tracks that variant:
 * the minimized row is short (~70dp), the expanded surface is taller
 * (~340dp). The screen's `sheetInsetDp` switches between the two
 * height constants to keep the map's `bottomInsetDp` matched to the
 * visible sheet in either detent. Tearing down the expanded variant on
 * collapse only re-inits ephemeral UI side-effects (the mic button's
 * error timer + permission launcher); the recording state lives in
 * VoiceRecorder + WalkViewModel and survives the composition swap.
 */
@Composable
fun WalkStatsSheet(
    state: SheetState,
    onStateChange: (SheetState) -> Unit,
    walkState: WalkState,
    totalElapsedMillis: Long,
    distanceMeters: Double,
    walkMillis: Long,
    talkMillis: Long,
    meditateMillis: Long,
    recorderState: VoiceRecorderUiState,
    audioLevelFlow: StateFlow<Float>,
    recordingsCount: Int,
    units: UnitSystem,
    steps: Int? = null,
    ascendMeters: Double? = null,
    intention: String? = null,
    onStartWalk: () -> Unit,
    onStartMeditation: () -> Unit,
    onEndMeditation: () -> Unit,
    onToggleRecording: () -> Unit,
    onPermissionDenied: () -> Unit,
    onDismissError: () -> Unit,
    onFinish: () -> Unit,
    // iOS parity (`WalkStatsSheet.swift:265-289@db4196e`): incrementing
    // this Int triggers a one-shot "wink" animation that lifts the
    // minimized sheet 6dp and settles back. Caller bumps it once when
    // the walk transitions ready/waiting → recording.
    peekHintTrigger: Int = 0,
    // An honor walk's minimized bar (parity spec E §10): the listening chip,
    // and "Remaining" or the soft-tap caption as its third stat. Null on
    // every other walk, which keeps its bar as it was.
    honor: HonorSheetStats? = null,
    onHonorPauseResume: () -> Unit = {},
    onHonorSkip: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val canDrag = walkState is WalkState.Active
    val haptic = LocalHapticFeedback.current
    val soundsEnabled = LocalSoundsEnabled.current
    val density = LocalDensity.current
    val thresholdPx = remember(density) { with(density) { DRAG_THRESHOLD_DP.toPx() } }
    val flickPx = remember(density) { with(density) { DRAG_FLICK_VELOCITY_DP.toPx() } }
    val clampPx = remember(density) { with(density) { DRAG_CLAMP_DP.toPx() } }
    val peekHintOffsetPx = remember(density) { with(density) { 6.dp.toPx() } }

    // Animatable so partial drags below the threshold spring back to 0
    // smoothly instead of snapping. snapTo (synchronous set) is used
    // during the drag tick; animateTo runs on release.
    val dragOffset = remember { Animatable(0f) }
    val coroutineScope = rememberCoroutineScope()

    // iOS sheet peek hint — wait 700ms (after the auto-collapse spring
    // has settled), lift 6dp over 280ms, hold 420ms, then spring back.
    // Skipped under ReduceMotion. Only winks when sheet is in the
    // minimized detent AND a drag is meaningful (canDrag). LaunchedEffect
    // re-keys on peekHintTrigger so each bump cancels any prior wink.
    val peekHintReduceMotion = org.walktalkmeditate.pilgrim.ui.design.LocalReduceMotion.current
    LaunchedEffect(peekHintTrigger) {
        if (peekHintTrigger == 0) return@LaunchedEffect
        if (peekHintReduceMotion) return@LaunchedEffect
        if (state != SheetState.Minimized || !canDrag) return@LaunchedEffect
        kotlinx.coroutines.delay(700L)
        if (state != SheetState.Minimized || !canDrag) return@LaunchedEffect
        dragOffset.animateTo(
            targetValue = -peekHintOffsetPx,
            animationSpec = androidx.compose.animation.core.tween(durationMillis = 280),
        )
        kotlinx.coroutines.delay(420L)
        dragOffset.animateTo(
            targetValue = 0f,
            animationSpec = androidx.compose.animation.core.spring(
                dampingRatio = 0.8f,
                stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow,
            ),
        )
    }
    // Cancel-before-launch the per-delta snapTo so at most one snap is
    // ever queued behind Animatable's internal mutex. Without this, a
    // fast flick gesture queues dozens of stale snapTo coroutines that
    // would interrupt the onDragStopped spring-back animation.
    var snapJob by remember { mutableStateOf<Job?>(null) }

    val currentState by rememberUpdatedState(state)
    val currentCanDrag by rememberUpdatedState(canDrag)
    val currentOnStateChange by rememberUpdatedState(onStateChange)

    val draggableState = rememberDraggableState { delta ->
        if (!currentCanDrag) return@rememberDraggableState
        val proposed = (dragOffset.value + delta).coerceIn(-clampPx, clampPx)
        val target = when {
            currentState == SheetState.Minimized && delta < 0 -> proposed
            currentState == SheetState.Expanded && delta > 0 -> proposed
            else -> dragOffset.value
        }
        snapJob?.cancel()
        snapJob = coroutineScope.launch { dragOffset.snapTo(target) }
    }

    val sheetShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { translationY = dragOffset.value }
            .draggable(
                state = draggableState,
                orientation = Orientation.Vertical,
                onDragStopped = { velocity ->
                    // Cancel any in-flight snapTo from the drag tick so
                    // it can't race with the cleanup below.
                    snapJob?.cancel()
                    if (!currentCanDrag) {
                        dragOffset.animateTo(0f, SNAP_BACK_SPEC)
                        return@draggable
                    }
                    val shouldExpand = currentState == SheetState.Minimized &&
                        (dragOffset.value < -thresholdPx || velocity < -flickPx)
                    val shouldCollapse = currentState == SheetState.Expanded &&
                        (dragOffset.value > thresholdPx || velocity > flickPx)
                    when {
                        shouldExpand -> {
                            if (soundsEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            // Instant snap so the state-change recomposition
                            // (which grows the sheet from ~88dp → ~340dp)
                            // is the only visible transition. Animating
                            // the offset BEFORE state change makes the
                            // user wait ~300ms before the sheet actually
                            // commits — perceived as lag.
                            dragOffset.snapTo(0f)
                            currentOnStateChange(SheetState.Expanded)
                        }
                        shouldCollapse -> {
                            if (soundsEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            dragOffset.snapTo(0f)
                            currentOnStateChange(SheetState.Minimized)
                        }
                        // Below threshold: spring back smoothly (rubber-band).
                        else -> dragOffset.animateTo(0f, SNAP_BACK_SPEC)
                    }
                },
            ),
    ) {
        // Manual upward shadow: Compose Surface(elevation) casts shadow
        // downward; iOS uses y: -4 for an UPWARD shadow onto the map.
        // Soft gradient strip drawn just above the sheet's top edge.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .align(Alignment.TopCenter)
                .offset(y = (-8).dp)
                .background(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.10f),
                        ),
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(sheetShape)
                .background(pilgrimColors.parchment)
                // Stage 9.5-A trap: PilgrimNavHost's Scaffold already passes
                // navigation-bar inset through `Modifier.padding(innerPadding)`.
                // Adding `navigationBarsPadding()` here would double-count
                // and push the action buttons ~34dp above the visible sheet
                // bottom on gesture-nav devices.
                .padding(bottom = PilgrimSpacing.normal),
        ) {
            DragHandle(canDrag = canDrag)
            // Always-mount both content variants so a state flip doesn't
            // tear down the active mic recording's LaunchedEffects + audio
            // observers. Switch via alpha rather than AnimatedContent.
            SheetContentSwitcher(
                state = state,
                minimizedContent = {
                    if (honor != null) {
                        HonorMinimizedContent(
                            honor = honor,
                            totalElapsedMillis = totalElapsedMillis,
                            distanceMeters = distanceMeters,
                            units = units,
                            intention = intention,
                            onPauseResume = onHonorPauseResume,
                            onSkip = onHonorSkip,
                            onTap = { onStateChange(SheetState.Expanded) },
                        )
                    } else {
                        MinimizedContent(
                            totalElapsedMillis = totalElapsedMillis,
                            distanceMeters = distanceMeters,
                            units = units,
                            steps = steps,
                            onTap = { onStateChange(SheetState.Expanded) },
                        )
                    }
                },
                expandedContent = {
                    ExpandedContent(
                        walkState = walkState,
                        totalElapsedMillis = totalElapsedMillis,
                        distanceMeters = distanceMeters,
                        walkMillis = walkMillis,
                        talkMillis = talkMillis,
                        meditateMillis = meditateMillis,
                        recorderState = recorderState,
                        audioLevelFlow = audioLevelFlow,
                        recordingsCount = recordingsCount,
                        units = units,
                        steps = steps,
                        ascendMeters = ascendMeters,
                        intention = intention,
                        onStartWalk = onStartWalk,
                        onStartMeditation = onStartMeditation,
                        onEndMeditation = onEndMeditation,
                        onToggleRecording = onToggleRecording,
                        onPermissionDenied = onPermissionDenied,
                        onDismissError = onDismissError,
                        onFinish = onFinish,
                    )
                },
            )
        }
    }
}

@Composable
private fun SheetContentSwitcher(
    state: SheetState,
    minimizedContent: @Composable () -> Unit,
    expandedContent: @Composable () -> Unit,
) {
    // Conditional composition so the sheet's measured height matches the
    // visible variant's natural height. The earlier always-mount + alpha
    // design measured to MAX(minimized, expanded) ≈ 340dp regardless of
    // state, leaving a large blank parchment block under the minimized
    // row. Device QA rejected that trade-off.
    //
    // Tearing down ExpandedContent on collapse means the mic button's
    // LaunchedEffect(err) timer and permission launcher are re-created
    // when the sheet next expands. The actual recording state lives in
    // VoiceRecorder + WalkViewModel and survives composition swaps —
    // only ephemeral UI side-effects re-init, which is harmless.
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(if (state == SheetState.Expanded) EXPANDED_LAYER_TAG else MINIMIZED_LAYER_TAG),
    ) {
        if (state == SheetState.Expanded) {
            expandedContent()
        } else {
            minimizedContent()
        }
    }
}

@Composable
private fun DragHandle(canDrag: Boolean) {
    val opacity = if (canDrag) 0.35f else 0.12f
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(width = 40.dp, height = 5.dp)
                .background(
                    color = pilgrimColors.fog.copy(alpha = opacity),
                    shape = RoundedCornerShape(percent = 50),
                ),
        )
    }
}

@Composable
private fun MinimizedContent(
    totalElapsedMillis: Long,
    distanceMeters: Double,
    units: UnitSystem,
    steps: Int?,
    onTap: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onTap,
            )
            .padding(horizontal = PilgrimSpacing.big, vertical = PilgrimSpacing.small),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatColumn(
            value = WalkFormat.duration(totalElapsedMillis),
            label = stringResource(R.string.walk_stat_time),
        )
        StatColumn(
            value = WalkFormat.distance(distanceMeters, units),
            label = stringResource(R.string.walk_stat_distance),
        )
        StatColumn(
            value = WalkFormat.steps(steps),
            label = stringResource(R.string.walk_stat_steps),
        )
    }
}

/** The caption line's words, written when drawn, in the walker's unit and clock at that moment (Annex A.11 item 3). */
internal object HonorCaptionCopy {

    /**
     * "off the way · 250 m", and "water in 280 m" / "water in 0.2 mi", as iOS's `WayDistance` writes it; "temple
     * 10 stamps until 5 · 3.2 km" with the hour on the walker's [twelveHour]
     * clock. A non-finite or negative distance reads 0.
     */
    fun text(
        resources: Resources,
        caption: HonorCaption,
        units: UnitSystem,
        twelveHour: Boolean,
    ): String = when (caption) {
        is HonorCaption.OffWay -> resources.getString(
            R.string.honor_soft_tap_caption,
            WayRelation.distance(caption.meters, units),
        )
        is HonorCaption.Water -> resources.getString(
            R.string.honor_water_caption,
            WayRelation.distance(if (caption.meters.isFinite()) caption.meters else 0.0, units),
        )
        is HonorCaption.Stamp -> WayStampNotice.caption(
            resources,
            templeNumber = caption.templeNumber,
            closesMinutes = caption.closesMinutes,
            meters = caption.meters,
            units = units,
            twelveHour = twelveHour,
        )
    }
}

/**
 * iOS's minimized bar on an honor walk (`WalkStatsSheet.swift:328-449@7c200bf`):
 * the listening chip above the stats while a Way voice is held, else the
 * walker's intention on one line, then time, distance, and "Remaining" (or
 * the soft-tap caption in its place). The intention and the stats are one
 * TalkBack element, "Walk stats", whose value names the intention and all
 * three; the chip's controls stay reachable apart from it. A tap anywhere
 * but a chip control expands.
 */
@Composable
private fun HonorMinimizedContent(
    honor: HonorSheetStats,
    totalElapsedMillis: Long,
    distanceMeters: Double,
    units: UnitSystem,
    intention: String?,
    onPauseResume: () -> Unit,
    onSkip: () -> Unit,
    onTap: () -> Unit,
) {
    val duration = WalkFormat.duration(totalElapsedMillis)
    val distance = WalkFormat.distance(distanceMeters, units)
    val remaining = honor.remainingMeters?.let { WalkFormat.distance(it, units) }
        ?: stringResource(R.string.honor_stat_remaining_unknown)
    val resources = LocalResources.current
    val twelveHour = WayStampNotice.isTwelveHourClock(LocalContext.current)
    val caption = honor.caption?.let { HonorCaptionCopy.text(resources, it, units, twelveHour) }
    val third = caption ?: stringResource(R.string.honor_stats_a11y_remaining, remaining)
    val stats = stringResource(R.string.honor_stats_a11y_value, duration, distance, third)
    val value = intention?.takeIf { it.isNotEmpty() }
        ?.let { stringResource(R.string.honor_stats_a11y_with_intention, it, stats) } ?: stats
    val label = stringResource(R.string.honor_stats_a11y_label)
    val expand = stringResource(R.string.honor_stats_a11y_expand)
    val currentOnTap by rememberUpdatedState(onTap)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(Unit) { detectTapGestures { currentOnTap() } }
            .padding(horizontal = PilgrimSpacing.big, vertical = PilgrimSpacing.small),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        honor.listening?.let { ListeningChip(listening = it, onPauseResume = onPauseResume, onSkip = onSkip) }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clearAndSetSemantics {
                    contentDescription = label
                    stateDescription = value
                    role = Role.Button
                    onClick(label = expand) { currentOnTap(); true }
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val shownIntention = intention?.takeIf { honor.listening == null && it.isNotEmpty() }
            if (shownIntention != null) {
                Text(
                    text = shownIntention,
                    style = pilgrimType.caption,
                    color = pilgrimColors.fog.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatColumn(value = duration, label = stringResource(R.string.walk_stat_time))
                StatColumn(value = distance, label = stringResource(R.string.walk_stat_distance))
                if (caption != null) {
                    Text(
                        text = caption,
                        style = pilgrimType.caption,
                        color = pilgrimColors.fog,
                        maxLines = 2,
                        textAlign = TextAlign.Center,
                    )
                } else {
                    StatColumn(value = remaining, label = stringResource(R.string.honor_stat_remaining))
                }
            }
        }
    }
}

@Composable
private fun StatColumn(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = value,
            style = pilgrimType.statValue,
            color = pilgrimColors.ink,
        )
        Text(
            text = label,
            style = pilgrimType.statLabel,
            color = pilgrimColors.fog,
        )
    }
}

@Composable
private fun ExpandedContent(
    walkState: WalkState,
    totalElapsedMillis: Long,
    distanceMeters: Double,
    walkMillis: Long,
    talkMillis: Long,
    meditateMillis: Long,
    recorderState: VoiceRecorderUiState,
    audioLevelFlow: StateFlow<Float>,
    recordingsCount: Int,
    units: UnitSystem,
    steps: Int?,
    ascendMeters: Double?,
    intention: String?,
    onStartWalk: () -> Unit,
    onStartMeditation: () -> Unit,
    onEndMeditation: () -> Unit,
    onToggleRecording: () -> Unit,
    onPermissionDenied: () -> Unit,
    onDismissError: () -> Unit,
    onFinish: () -> Unit,
) {
    Column(
        modifier = Modifier.padding(horizontal = PilgrimSpacing.big),
        verticalArrangement = Arrangement.spacedBy(PilgrimSpacing.normal),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = WalkFormat.duration(totalElapsedMillis),
                style = pilgrimType.timer,
                color = pilgrimColors.ink,
            )
            Spacer(Modifier.height(PilgrimSpacing.xs))
            Crossfade(
                targetState = intention?.trim()?.takeIf { it.isNotEmpty() },
                animationSpec = tween(durationMillis = 600, easing = EaseInOut),
                label = "intention-caption",
            ) { resolved ->
                // iOS WalkStatsSheet.swift:410-415 reference: caption is
                // centered, max 2 lines, scales down to 70% to fit. Compose
                // has no direct minimumScaleFactor analog; the closest
                // faithful port is maxLines=2 + ellipsis + center align +
                // fillMaxWidth so longer intention text wraps within the
                // sheet's content width and overflow ellipsises gracefully
                // (vs the previous unbounded wrap that pushed stats off
                // the visible region for long intentions).
                Text(
                    text = resolved ?: stringResource(R.string.walk_caption_every_step),
                    style = pilgrimType.caption,
                    color = pilgrimColors.fog.copy(alpha = 0.6f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            StatColumn(
                value = WalkFormat.distance(distanceMeters, units),
                label = stringResource(R.string.walk_stat_distance),
                modifier = Modifier.weight(1f),
            )
            StatColumn(
                value = WalkFormat.steps(steps),
                label = stringResource(R.string.walk_stat_steps),
                modifier = Modifier.weight(1f),
            )
            StatColumn(
                value = ascendMeters?.let { WalkFormat.altitude(it, units) } ?: "—",
                label = stringResource(R.string.walk_stat_ascent),
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PilgrimSpacing.small),
        ) {
            TimeChip(
                label = stringResource(R.string.walk_chip_walk),
                icon = Icons.AutoMirrored.Filled.DirectionsWalk,
                value = WalkFormat.shortDuration(walkMillis),
                active = walkState is WalkState.Active,
                modifier = Modifier.weight(1f),
            )
            TimeChip(
                label = stringResource(R.string.walk_chip_talk),
                icon = Icons.Filled.Mic,
                value = WalkFormat.shortDuration(talkMillis),
                active = recorderState is VoiceRecorderUiState.Recording,
                modifier = Modifier.weight(1f),
            )
            TimeChip(
                label = stringResource(R.string.walk_chip_meditate),
                icon = Icons.Outlined.SelfImprovement,
                value = WalkFormat.shortDuration(meditateMillis),
                active = walkState is WalkState.Meditating,
                modifier = Modifier.weight(1f),
            )
        }
        ActionButtonRow(
            walkState = walkState,
            recorderState = recorderState,
            audioLevelFlow = audioLevelFlow,
            recordingsCount = recordingsCount,
            onStartWalk = onStartWalk,
            onStartMeditation = onStartMeditation,
            onEndMeditation = onEndMeditation,
            onToggleRecording = onToggleRecording,
            onPermissionDenied = onPermissionDenied,
            onDismissError = onDismissError,
            onFinish = onFinish,
        )
    }
}

@Composable
private fun TimeChip(
    label: String,
    icon: ImageVector,
    value: String,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    // Direct port of iOS TimeMetricItem (ActiveWalkSubviews.swift:3-27):
    // VStack with icon on top, value middle, label bottom. NO background,
    // NO border. Icon color flips rust/stone for active/inactive.
    // iOS TimeMetricItem uses the same .rust as the Talk control; keep
    // them identical (the fixed talk color, constant across appearance)
    // so the timer icon doesn't read as a different red than the
    // talk/meditate action icons.
    val iconTint = if (active) RouteSegmentColors.Fixed.talking else pilgrimColors.stone
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = value,
            style = pilgrimType.statValue,
            color = pilgrimColors.ink,
            maxLines = 1,
        )
        Text(
            text = label,
            style = pilgrimType.statLabel,
            color = pilgrimColors.fog,
            maxLines = 1,
        )
    }
}

@Composable
private fun ActionButtonRow(
    walkState: WalkState,
    recorderState: VoiceRecorderUiState,
    audioLevelFlow: StateFlow<Float>,
    recordingsCount: Int,
    onStartWalk: () -> Unit,
    onStartMeditation: () -> Unit,
    onEndMeditation: () -> Unit,
    onToggleRecording: () -> Unit,
    onPermissionDenied: () -> Unit,
    onDismissError: () -> Unit,
    onFinish: () -> Unit,
) {
    // Two-mode action surface matching iOS reference:
    //
    // - Idle (walk hasn't started yet): single Start button. The user
    //   navigated to ActiveWalk from the Path tab but hasn't tapped
    //   Start to begin recording. iOS's `.ready` state. Pre-walk intention
    //   is set via the ellipsis menu's Set Intention row, NOT here.
    // - Active/Paused/Meditating: 3-button row Meditate / Mic / End.
    //   Manual Pause is intentionally absent — user feedback (2026-05-14)
    //   removed it after the brief iOS-parity port; motion-based auto-pause
    //   is the long-term plan.
    // Treat `Finished` the same as `Idle` for the pre-walk surface.
    // The @Singleton WalkController stays in `Finished` after the
    // user's previous walk wraps up (it transitions to Active again
    // only on the next `startWalk()` call), so a "wander again" entry
    // into ACTIVE_WALK observes `Finished` until the user taps Start
    // here. Showing the Start button — not a row of disabled
    // controls — matches the ready-to-record intent.
    if (walkState == WalkState.Idle || walkState is WalkState.Finished) {
        val context = LocalContext.current
        // iOS parity: CMPedometer step counting needs the Motion &
        // Fitness grant, requested at walk start. Android's equivalent
        // is ACTIVITY_RECOGNITION (runtime permission since API 29 / Q),
        // and `Sensor.TYPE_STEP_COUNTER` silently delivers ZERO events
        // without it. The grant is intentionally NOT in the minimum
        // walk-start permission set (PermissionChecks.isMinimumGranted)
        // — steps are a soft-optional stat, so denial must NOT block the
        // walk. We request it just-in-time on the first Start tap and
        // start the walk regardless of the outcome; a denied user simply
        // sees the "—" dash, matching the graceful no-sensor fallback.
        //
        // remember the contract + rememberUpdatedState the callback for
        // the same reasons MicActionButton documents (Stage 7-A
        // DisposableEffect-keys-on-identity / Stage 4-B stale-closure).
        val activityRecognitionContract =
            remember { ActivityResultContracts.RequestPermission() }
        val currentOnStartWalk by rememberUpdatedState(onStartWalk)
        val activityRecognitionLauncher = rememberLauncherForActivityResult(
            contract = activityRecognitionContract,
        ) { currentOnStartWalk() }
        val startWithStepPermission = {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q &&
                !PermissionChecks.isActivityRecognitionGranted(context)
            ) {
                activityRecognitionLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
            } else {
                onStartWalk()
            }
        }
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            CircularActionButton(
                label = stringResource(R.string.walk_action_start),
                icon = Icons.Filled.PlayArrow,
                // iOS parity: walk/talk/meditate control colors are
                // fixed assets, constant across appearance modes.
                color = RouteSegmentColors.Fixed.walking,
                onClick = startWithStepPermission,
            )
        }
        return
    }
    // SpaceEvenly + no weight modifiers keeps each button at its
    // intrinsic 80dp × 80dp circular footprint. Earlier `weight(1f)`
    // distribution stretched each button to ~120dp wide × 80dp tall
    // (oval) after the pause button was removed and only 3 buttons
    // remained in the row.
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        when (walkState) {
            is WalkState.Active -> CircularActionButton(
                label = stringResource(R.string.walk_action_meditate_short),
                icon = Icons.Outlined.SelfImprovement,
                color = RouteSegmentColors.Fixed.meditating,
                onClick = onStartMeditation,
            )
            is WalkState.Meditating -> CircularActionButton(
                label = stringResource(R.string.walk_action_end_meditation_short),
                icon = Icons.Filled.Stop,
                color = RouteSegmentColors.Fixed.meditating,
                onClick = onEndMeditation,
            )
            else -> CircularActionButton(
                label = stringResource(R.string.walk_action_meditate_short),
                icon = Icons.Outlined.SelfImprovement,
                color = pilgrimColors.fog,
                enabled = false,
                onClick = {},
            )
        }
        MicActionButton(
            recorderState = recorderState,
            audioLevelFlow = audioLevelFlow,
            walkState = walkState,
            onToggle = onToggleRecording,
            onPermissionDenied = onPermissionDenied,
            onDismissError = onDismissError,
        )
        CircularActionButton(
            label = stringResource(R.string.walk_action_finish_short),
            icon = Icons.Filled.Stop,
            color = pilgrimColors.fog,
            onClick = onFinish,
        )
    }
}

@Composable
private fun CircularActionButton(
    label: String,
    icon: ImageVector,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val effectiveColor = if (enabled) color else pilgrimColors.fog.copy(alpha = 0.4f)
    val interactionSource = remember { MutableInteractionSource() }
    // iOS structure (WalkStatsSheet.swift:518-541): icon + label live
    // INSIDE the circle as a centered VStack. Background fill + stroke,
    // both circular.
    Box(
        modifier = modifier
            .size(80.dp)
            .clip(CircleShape)
            .background(
                color = effectiveColor.copy(alpha = 0.06f),
                shape = CircleShape,
            )
            .border(1.5.dp, effectiveColor, CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = effectiveColor,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = label,
                style = pilgrimType.caption,
                color = effectiveColor,
                maxLines = 1,
            )
        }
    }
}

/**
 * Circular mic-toggle button used inside the bottom sheet's action row.
 * Owns the same permission launcher + Idle/Recording/Error protocol the
 * standalone control used pre-9.5-B; visually framed as a circular pill
 * matching the other action buttons in the row.
 */
@Composable
private fun MicActionButton(
    recorderState: VoiceRecorderUiState,
    audioLevelFlow: StateFlow<Float>,
    walkState: WalkState,
    onToggle: () -> Unit,
    onPermissionDenied: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val enabled = walkState.isInProgress
    val isRecording = recorderState is VoiceRecorderUiState.Recording

    // rememberLauncherForActivityResult's DisposableEffect keys on contract
    // reference identity — inline `ActivityResultContracts.RequestPermission()`
    // produces a new instance per recompose, causing unregister/re-register
    // races that drop in-flight permission results (Stage 7-A precedent).
    val permissionContract = remember { ActivityResultContracts.RequestPermission() }
    val permLauncher = rememberLauncherForActivityResult(
        contract = permissionContract,
    ) { granted ->
        if (granted) onToggle() else onPermissionDenied()
    }

    // rememberUpdatedState mandatory for LaunchedEffect-scoped delayed callbacks
    // (Stage 4-B precedent) — without it, the captured lambda goes stale on
    // fresh-lambda recompose and the dismiss fires against an obsolete reference.
    val currentOnDismissError by rememberUpdatedState(onDismissError)
    val err = recorderState as? VoiceRecorderUiState.Error
    LaunchedEffect(err) {
        if (err != null && err.kind != VoiceRecorderUiState.Kind.Cancelled) {
            delay(MIC_ERROR_BANNER_MS)
            currentOnDismissError()
        }
    }

    // iOS parity `WalkStatsSheet.swift micButton` — the mic/Talk button
    // is .rust ALWAYS (recording or not; only the background-circle
    // opacity changes). Android previously used stone when idle, which
    // read like the Meditate (.dawn) button — looked swapped. Fixed
    // talk color, constant across appearance.
    val baseColor = RouteSegmentColors.Fixed.talking
    val effectiveColor = if (enabled) baseColor else pilgrimColors.fog.copy(alpha = 0.4f)
    // The label sitting under the mic intentionally MIRRORS the chip's
    // "Talk" label so the spatial association is obvious to the user.
    val label = if (isRecording) "REC" else stringResource(R.string.walk_chip_talk)

    val interactionSource = remember { MutableInteractionSource() }
    // iOS structure (WalkStatsSheet.swift:518-541): icon + label INSIDE
    // the circle as a centered VStack.
    Box(
        modifier = modifier
            .size(80.dp)
            .clip(CircleShape)
            .background(
                color = effectiveColor.copy(
                    alpha = if (isRecording) 0.18f else 0.06f,
                ),
                shape = CircleShape,
            )
            .border(1.5.dp, effectiveColor, CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
            ) {
                if (isRecording || PermissionChecks.isMicrophoneGranted(context)) {
                    onToggle()
                } else {
                    permLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Box(
                modifier = Modifier.height(22.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (isRecording) {
                    LiveAudioWaveform(levelFlow = audioLevelFlow)
                } else {
                    Icon(
                        imageVector = Icons.Filled.Mic,
                        contentDescription = null,
                        tint = effectiveColor,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Text(
                text = label,
                style = pilgrimType.caption,
                color = effectiveColor,
                maxLines = 1,
            )
        }
    }
}

private const val MIC_ERROR_BANNER_MS = 4_000L

private val DRAG_THRESHOLD_DP = 40.dp
// Density-relative flick threshold. Compose's VelocityTracker reports
// velocity in px/s, so we convert dp via density.toPx() at use time —
// a "300dp/s" flick scales naturally across screen densities.
private val DRAG_FLICK_VELOCITY_DP = 300.dp
private val DRAG_CLAMP_DP = 100.dp

// Spring-back animation when the user releases below the commit
// threshold. Default damping ratio + slightly lower stiffness reads as
// a gentle rubber-band rather than a stiff snap.
private val SNAP_BACK_SPEC = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = Spring.StiffnessMediumLow,
)

internal const val MINIMIZED_LAYER_TAG = "walk-sheet-minimized-layer"
internal const val EXPANDED_LAYER_TAG = "walk-sheet-expanded-layer"
