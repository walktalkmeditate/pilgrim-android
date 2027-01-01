// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.emaki.smoothstep
import org.walktalkmeditate.pilgrim.core.ink.InkLand
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.core.ink.InkRest
import org.walktalkmeditate.pilgrim.core.ink.InkToday
import org.walktalkmeditate.pilgrim.core.ink.InkWalker
import org.walktalkmeditate.pilgrim.core.ink.InkWay
import org.walktalkmeditate.pilgrim.data.sounds.LocalSoundsEnabled
import org.walktalkmeditate.pilgrim.domain.WalkMode
import org.walktalkmeditate.pilgrim.ui.design.LocalReduceMotion
import org.walktalkmeditate.pilgrim.ui.path.PathStartButton
import org.walktalkmeditate.pilgrim.ui.path.pathModeCopy
import org.walktalkmeditate.pilgrim.ui.theme.PilgrimSpacing
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimType

// Path with Ink on: the top of the land, with tonight's sky over it.
// Ported from `Pilgrim/Scenes/Ink/{InkPathView,InkPathStage}.swift`.

/** How they walk: which picture shows, and which way they look. */
@Stable
internal class InkSteps(private val isStill: Boolean) {
    var picture by mutableIntStateOf(0)
        private set
    var isTurned by mutableStateOf(false)
        private set
    private var pace = 0.0
    private var before: Double? = null
    private val resting = InkRest()

    /** Their feet are at [feet] now. */
    fun stand(feet: Double, way: InkWay, trail: (Double) -> Double) {
        val gone = feet - (before ?: feet)
        before = feet
        // A place far away is not walked to.
        if (isStill || abs(gone) < 0.3 || abs(gone) >= way.journal) return
        isTurned = (trail(feet + 8) - trail(feet - 8)) * (if (gone < 0) -1 else 1) < 0
        // However fast the land goes by, nobody takes more than a step at a time.
        pace += min(abs(gone) / 15, 1.0)
        picture = 1 + pace.toInt() % InkWalker.STEPS
    }

    /** They look along the way they came from Path. */
    fun rest() {
        picture = 0
        isTurned = false
    }

    /** [seconds] went by. */
    fun pass(seconds: Double, isMoving: Boolean, isOnPath: Boolean) {
        resting.pass(seconds, isMoving, isOnPath)
        if (isMoving || isHeld) return
        picture = resting.picture.let { if (it == 0) 0 else InkWalker.STEPS + it }
        if (resting.isLookingBack != isLookingBack) {
            isLookingBack = !isLookingBack
            isTurned = isLookingBack
            if (isLookingBack) onLookBack()
        }
    }

    private var isLookingBack = false

    /** Once in each visit, before they sit down. */
    var onLookBack: () -> Unit = {}

    fun visit() = resting.visit()

    /** A finger has them, and nothing else moves them. */
    var isHeld = false

    /** Gets them up from the ground. True once they stand. */
    fun rise(seconds: Double): Boolean {
        resting.pass(seconds, isMoving = true, isOnPath = false)
        picture = if (resting.picture == 0) 0 else InkWalker.STEPS + resting.picture
        return resting.picture == 0
    }

    /** The pictures of the greeting come after all others, and only for the Journal. */
    fun greet(number: Int) {
        if (number > 0) isTurned = false
        picture = if (number == 0) 0 else InkWalker.STEPS + InkWalker.SEATS + number
    }
}

/** Path's painting on top of the land. Another choice or another hour comes up through the one before. */
@Composable
internal fun InkPathPainting(state: InkPath.State, position: () -> Double, unit: Float) {
    val windows = state.images[state.mode]
    var before by remember { mutableStateOf<List<ImageBitmap>>(emptyList()) }
    // Whoever comes back finds it as they left it.
    var shown by remember { mutableStateOf(windows.orEmpty().map { it.asImageBitmap() }) }
    var drawn by remember { mutableStateOf(windows) }
    val come = remember { Animatable(1f) }
    val isStill = LocalReduceMotion.current
    LaunchedEffect(windows, state.images.isEmpty()) {
        if (windows == null) {
            // Another hour is on its way, and the old one stays until it is there. A walk that is gone takes its painting along.
            if (state.images.isEmpty()) shown = emptyList()
            come.snapTo(1f)
            before = emptyList()
            drawn = null
            return@LaunchedEffect
        }
        if (windows === drawn) return@LaunchedEffect
        drawn = windows
        before = shown
        come.snapTo(if (state.isRecalled) 1f else 0f)
        shown = windows.map { it.asImageBitmap() }
        if (!state.isRecalled) come.animateTo(1f, tween(if (isStill) 200 else 600))
        before = emptyList()
    }
    Canvas(Modifier.fillMaxSize()) {
        val top = -(position() * unit).roundToInt()
        fun draw(sheets: List<ImageBitmap>, alpha: Float) = sheets.forEachIndexed { number, sheet ->
            // On whole pixels, or a hair of the land would show between two sheets.
            fun y(number: Int) = (number * EmakiCanvas.H * unit).roundToInt()
            val y = top + y(number)
            val height = y(number + 1) - y(number)
            if (y < size.height && y + height > 0) {
                drawImage(sheet, dstOffset = IntOffset(0, y), dstSize = IntSize(size.width.roundToInt(), height), alpha = alpha, filterQuality = FilterQuality.Medium)
            }
        }
        // The old one stays below until the new one covers it, or the land would shine through both.
        draw(before, 1f)
        draw(shown, come.value)
    }
}

/** The one who walks, from Path through the whole Journal. */
@Composable
internal fun InkWalkerView(state: InkPath.State, land: InkLand?, way: InkWay, steps: InkSteps, beat: InkBeat, position: () -> Double, unit: Float, dusk: () -> Float = { 0f }) {
    val today = state.shown ?: state.today ?: return
    if (state.here.isEmpty()) return
    val here = remember(state.here) { state.here.map { it.asImageBitmap() } }
    val below = remember(state.below) { state.below.map { it.asImageBitmap() } }
    Canvas(Modifier.fillMaxSize()) {
        val at = position()
        val feet = way.walker(at)
        val x = (inkTrail(feet, today, land) * unit).toFloat()
        val y = ((feet - at) * unit).toFloat()
        val height = (way.walkerHeight(at) * unit).toFloat()
        val lantern = max(dusk(), if (today.sunElevation < 0) (1 - at / way.journal * 1.4).coerceIn(0.0, 1.0).toFloat() else 0f)
        if (lantern > 0) drawLantern(Offset(x + height * 0.28f * (if (steps.isTurned) -1 else 1), y - height * 0.39f), height * 0.55f, lantern)
        // Beside a walk that followed somebody there are two of them. The other one turns off after it.
        val company = if (land == null) 0.0 else 1 - smoothstep(130.0, 260.0, land.honored.minOfOrNull { abs(it - today.up(feet)) } ?: 1000.0)
        if (company > 0) {
            val there = feet - 66
            val beside = (inkTrail(there, today, land) + 70 * (1 - company)) * unit
            val picture = if (steps.picture in 1..InkWalker.STEPS) 1 + (steps.picture + 2) % InkWalker.STEPS else steps.picture
            drawFigure(below.getOrElse(picture) { below[0] }, Offset(beside.toFloat(), ((there - at) * unit).toFloat()), 112 * unit, steps.isTurned, 1f, company.toFloat())
        }
        val isWalking = steps.picture in 1..InkWalker.STEPS
        val breath = if (isWalking || beat.strength == 0.0) 1f else 1 + 0.007f * sin(beat.time * 1.1).toFloat()
        val figures = if (at < way.journal / 2) here else below
        drawFigure(figures.getOrElse(steps.picture) { figures[0] }, Offset(x, y), height, steps.isTurned, breath, 1f)
    }
}

private fun DrawScope.drawFigure(figure: ImageBitmap, feet: Offset, height: Float, isTurned: Boolean, breath: Float, alpha: Float) {
    val scale = height / InkWalker.HEIGHT.toFloat()
    withTransform({
        translate(feet.x, feet.y)
        scale(if (isTurned) -1f else 1f, breath, Offset.Zero)
    }) {
        drawImage(
            figure, dstOffset = IntOffset((-InkWalker.FEET.x * scale).roundToInt(), (-InkWalker.FEET.y * scale).roundToInt()),
            dstSize = IntSize((InkWalker.WIDE * scale).roundToInt(), (InkWalker.TALL * scale).roundToInt()), alpha = alpha, filterQuality = FilterQuality.Medium,
        )
    }
}

/** How far across the page the trail is, [y] below the top of Path. */
internal fun inkTrail(y: Double, today: InkToday, land: InkLand?): Double =
    if (y < today.end || land == null) today.trail(y) else land.trail(today.up(y))

private fun DrawScope.drawLantern(middle: Offset, reach: Float, strength: Float) {
    val light = Color(1f, 0.8f, 0.45f)
    drawCircle(
        Brush.radialGradient(0f to light.copy(alpha = 0.95f), 0.35f to light.copy(alpha = 0.45f), 1f to light.copy(alpha = 0f), center = middle, radius = reach),
        radius = reach, center = middle, alpha = strength,
    )
}

/** What can be read and chosen on Path, over the painting. */
@Composable
internal fun InkPathChoices(
    state: InkPath.State,
    paper: InkPaper,
    top: Dp,
    bottom: Dp,
    onTop: (Float) -> Unit,
    onChoose: (WalkMode) -> Unit,
    onBegin: (WalkMode) -> Unit,
    onRemember: (String) -> Unit,
) {
    // Until there is a sky the words stand on paper.
    val isDarkBelow = state.shown?.isDarkBelow ?: (paper != InkPaper.LIGHT)
    val isDarkAbove = state.shown?.isDarkAbove ?: (paper != InkPaper.LIGHT)
    val change = tween<Color>(if (LocalReduceMotion.current) 0 else 400)
    val above by animateColorAsState(InkColors.ink(if (isDarkAbove) InkPaper.DARK else InkPaper.LIGHT), change, label = "quote")
    val ink by animateColorAsState(InkColors.ink(if (isDarkBelow) InkPaper.DARK else InkPaper.LIGHT), change, label = "choice")
    val quiet by animateColorAsState(InkColors.quiet(if (isDarkBelow) InkPaper.DARK else InkPaper.LIGHT), change, label = "choices")
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val screen = maxHeight
        Crossfade(state.quote, animationSpec = tween(if (LocalReduceMotion.current) 0 else 400), label = "quote") { quote ->
            CappedText(1.6f) {
                Text(
                    quote, style = pilgrimType.displayMedium.copy(fontSize = 27.sp, lineHeight = 31.sp, fontWeight = FontWeight.Normal), color = above,
                    maxLines = 6, autoSize = TextAutoSize.StepBased(16.sp, 27.sp, 1.sp),
                    modifier = Modifier.padding(start = 28.dp, top = top + (screen * 0.07f).coerceAtLeast(10.dp)).width(maxWidth * 0.52f).height(screen * 0.24f),
                )
            }
        }
        InkPathLightWords(state, maxWidth / EmakiCanvas.WIDTH, quiet, onRemember)
        Column(
            Modifier.align(Alignment.BottomCenter).padding(horizontal = PilgrimSpacing.big).padding(bottom = bottom + PilgrimSpacing.normal)
                .onPlaced { onTop(it.positionInParent().y) },
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CappedText(1.35f) {
                    Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                        for (mode in WalkMode.entries) Choice(mode, isChosen = mode == state.mode, ink, quiet) { onChoose(mode) }
                    }
                }
                Text(
                    stringResource(pathModeCopy(state.mode, honorEnabled = true).subtitle), style = pilgrimType.caption.copy(fontSize = 13.sp), color = quiet,
                    maxLines = 1, autoSize = TextAutoSize.StepBased(9.sp, 13.sp, 0.5.sp),
                )
            }
            PathStartButton(stringResource(R.string.ink_begin), enabled = true, onClick = { onBegin(state.mode) })
        }
    }
}

/** Words that would push everything else off the page grow only this far. */
@Composable
internal fun CappedText(most: Float, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(most)), content = content)
}

@Composable
private fun Choice(mode: WalkMode, isChosen: Boolean, ink: Color, quiet: Color, onChoose: () -> Unit) {
    val copy = pathModeCopy(mode, honorEnabled = true)
    val name = copy.talkBackLabel?.let { stringResource(it) } ?: stringResource(copy.button)
    val haptics = LocalHapticFeedback.current
    val isFelt = LocalSoundsEnabled.current && !LocalReduceMotion.current
    Box(
        Modifier.heightIn(min = 48.dp)
            .selectable(isChosen, remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                if (!isChosen && isFelt) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                onChoose()
            }
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(copy.button),
            style = pilgrimType.heading.copy(fontSize = 23.sp, fontWeight = if (isChosen) FontWeight.SemiBold else FontWeight.Normal),
            color = if (isChosen) ink else quiet, maxLines = 1,
            modifier = Modifier.drawBehind { if (isChosen) drawUnderline(ink) }.padding(bottom = 6.dp),
        )
    }
}

/** One stroke of a brush that was set down firmly and lifted slowly. */
private fun DrawScope.drawUnderline(color: Color) {
    val tall = 4.dp.toPx()
    val top = size.height - tall
    val stroke = Path().apply {
        moveTo(0f, top + tall * 0.55f)
        quadraticTo(size.width * 0.4f, top + tall * 0.1f, size.width, top + tall * 0.1f)
        quadraticTo(size.width * 0.35f, top + tall * 1.05f, 0f, top + tall * 0.55f)
        close()
    }
    drawPath(stroke, color, alpha = 0.85f)
}
