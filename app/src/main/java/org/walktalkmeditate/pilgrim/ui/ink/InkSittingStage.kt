// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.graphics.Bitmap
import android.graphics.Rect
import android.text.format.DateFormat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.emaki.clamp
import org.walktalkmeditate.pilgrim.core.ink.InkBreath
import org.walktalkmeditate.pilgrim.core.ink.InkFall
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.core.ink.InkReflection
import org.walktalkmeditate.pilgrim.core.ink.InkSettling
import org.walktalkmeditate.pilgrim.core.ink.InkSitting
import org.walktalkmeditate.pilgrim.core.ink.InkWalker
import org.walktalkmeditate.pilgrim.data.sounds.BreathRhythm
import org.walktalkmeditate.pilgrim.ui.design.LocalReduceMotion
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimType

// The place to sit, behind the time and the rest of the meditation screen.
// Ported from `Pilgrim/Scenes/Ink/InkSittingView.swift`.

/** Seconds on the one clock that both the breath and the drawing go by. It stands still for nobody who changes the time. */
internal fun inkClock(): Double = System.nanoTime() / 1e9

/**
 * Goes through [rhythm] for as long as somebody sits, and says where each part
 * of a breath begins. [slowness] is asked at every turn, so a breath that has
 * begun ends as it began.
 */
internal suspend fun breathe(
    rhythm: BreathRhythm, now: () -> Double = ::inkClock, slowness: () -> Double, onTurn: (InkBreath) -> Unit, onBreath: () -> Unit,
) {
    val phases = rhythm.phases
    if (phases.isEmpty()) return onTurn(InkBreath.STILL)
    while (true) {
        for ((phase, seconds) in phases) {
            val lasts = seconds * slowness()
            onTurn(InkBreath(phase, now(), lasts))
            delay((lasts * 1000).toLong())
        }
        onBreath()
    }
}

/** How the page lies on a screen of this many pixels. */
internal data class InkSittingPage(val wide: Int, val high: Int) {
    val tall: Double = InkSitting.pageHeight(wide, high)
    val unit: Float = wide / EmakiCanvas.WIDTH.toFloat()
    val height: Int = if (tall > InkSitting.SHORTEST) high else (tall * unit).roundToInt()

    /** Above the screen where the page is taller. */
    val top: Int = high - height

    /** Where the words begin, in pixels from the top of the screen. */
    val words: Float get() = top + (InkSitting.words(tall) * unit).toFloat()
}

/**
 * What moves on the water: the moon in strips, one ring, and what comes down
 * every five minutes. A few numbers for a sitting of any length, and at most
 * two paintings.
 */
@Stable
internal class InkSittingMotion(sheet: Sheet?, private var fallen: Int, isClosing: Boolean) {
    data class Sheet(val land: Bitmap, val walker: Bitmap?)
    class Drop(val began: Double, val number: Int)

    /** Whatever reads this in a drawing is drawn again with every beat. */
    var time by mutableDoubleStateOf(0.0)
        private set
    var shown by mutableStateOf(sheet)
        private set

    /** The painting before, until the one that is shown has covered it. */
    var before by mutableStateOf<Sheet?>(null)
        private set

    /** How far the one that is shown has come, from 0 to 1. */
    var come by mutableDoubleStateOf(1.0)
        private set

    /** 1 while the guide speaks. */
    var voice = 0.0
        private set

    /** 1 when the moon has sunk into the water. */
    var gone = if (isClosing) 1.0 else 0.0
        private set
    var drop: Drop? = null
        private set
    private var closed = if (isClosing) Double.NEGATIVE_INFINITY else null
    private var changed = 0.0
    private var lasts = 0.0

    /** The first one comes out of the paper, and with the evening one goes over into the next so slowly that nobody sees it. */
    fun show(sheet: Sheet?, at: Double) {
        if (sheet == shown) return
        before = shown
        shown = sheet
        changed = at
        lasts = if (before == null || sheet == null) FIRST else RELIGHT
        come = 0.0
    }

    fun pass(at: Double, fallen: Int, isListening: Boolean, isClosing: Boolean, isStill: Boolean) {
        val passed = if (time == 0.0) 0.0 else (at - time).coerceIn(0.0, 0.2)
        time = at
        voice = clamp(voice + (if (isListening) passed else -passed) / 2)
        if (isClosing && closed == null) closed = at
        gone = closed?.let { clamp((at - it) / 2) } ?: 0.0
        if (come < 1) come = clamp((at - changed) / lasts)
        if (come == 1.0) before = null
        if (fallen > this.fallen && !isStill && closed == null) drop = Drop(at, fallen)
        this.fallen = fallen
        if (drop?.let { at - it.began > InkFall.LASTS } == true) drop = null
    }

    companion object {
        const val FIRST = 1.2
        const val RELIGHT = 60.0
    }
}

/**
 * The painting and what moves on it.
 *
 * @param elapsedSeconds how long they have been sitting. The water calms with it.
 * @param isListening the moon grows a little darker while the guide speaks.
 */
@Composable
internal fun InkSittingStage(
    state: InkSittingPlace.State,
    page: InkSittingPage,
    breath: InkBreath,
    elapsedSeconds: Int,
    isListening: Boolean,
    isClosing: Boolean,
    now: () -> Double = ::inkClock,
) {
    val isStill = LocalReduceMotion.current
    val sheet = state.image?.let { InkSittingMotion.Sheet(it, state.walker) }
    val fallen = elapsedSeconds / InkFall.EVERY
    // Whoever comes back finds it as they left it.
    val motion = remember { InkSittingMotion(sheet, fallen, isClosing) }
    LaunchedEffect(sheet) { motion.show(sheet, now()) }
    val beat by rememberUpdatedState { motion.pass(now(), fallen, isListening, isClosing, isStill) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(motion, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                beat()
                delay(BEAT_MILLIS)
            }
        }
    }
    val size = IntSize(page.wide, page.height)
    val shown = motion.shown
    val before = motion.before
    val land = remember(shown) { shown?.land?.asImageBitmap() }
    val landBefore = remember(before) { before?.land?.asImageBitmap() }
    Canvas(Modifier.fillMaxSize()) {
        val come = motion.come.toFloat()
        val top = IntOffset(0, page.top)
        // The old one stays below until the new one covers it, or the paper would shine through both.
        landBefore?.let { drawImage(it, dstOffset = top, dstSize = size, alpha = if (land == null) 1 - come else 1f, filterQuality = FilterQuality.Medium) }
        land?.let { drawImage(it, dstOffset = top, dstSize = size, alpha = come, filterQuality = FilterQuality.Medium) }
    }
    val sitting = state.sitting ?: return
    val walker = remember(shown) { shown?.walker?.asImageBitmap() }
    val walkerBefore = remember(before) { before?.walker?.asImageBitmap() }
    val moon = state.moon
    Spacer(
        Modifier.fillMaxSize().testTag("ink_sitting").drawWithCache {
            val unit = page.unit
            val water = Path().apply {
                sitting.shore.forEachIndexed { index, point ->
                    if (index == 0) moveTo((point.x * unit).toFloat(), (point.y * unit).toFloat()) else lineTo((point.x * unit).toFloat(), (point.y * unit).toFloat())
                }
                close()
            }
            val strips = moon?.let { InkMoonStrips(it) }
            val line = Stroke(1.3.dp.toPx())
            onDrawBehind {
                val time = motion.time
                translate(top = page.top.toFloat()) {
                    clipPath(water) {
                        val ring = if (isStill || isClosing) null else breath.ring(time)
                        ring?.let { spread(it, sitting.moon.x, sitting.moon.y + sitting.moon.radius * 0.2, 560.0, unit, line) }
                        motion.drop?.let { drop ->
                            val landed = InkBreath.Ring.at((time - drop.began - InkFall.FALLS) / 3.2) ?: return@let
                            spread(landed, sitting.landing.x, sitting.landing.y, 150.0, unit, line)
                        }
                        strips?.draw(this, sitting.moon, unit, breath.open(time), motion, unrest = if (isStill) 0.0 else InkSettling.unrest(elapsedSeconds.toDouble()), isStill)
                    }
                    val come = motion.come.toFloat()
                    val isSame = shown?.walker === before?.walker
                    if (!isSame) walkerBefore?.let { drawSitting(it, sitting, unit, 1 - come) }
                    walker?.let { drawSitting(it, sitting, unit, if (isSame) 1f else come) }
                    motion.drop?.let { drop ->
                        val fall = InkFall.at(time - drop.began, drop.number)
                        drawMote(
                            InkFall.kind(sitting.dayOfYear), Offset(((sitting.landing.x + fall.aside) * unit).toFloat(), ((sitting.landing.y + fall.up) * unit).toFloat()),
                            size = 1.7f * 2.4f * unit, fall.turn, isDark = sitting.land.isDarkBelow, alpha = (fall.alpha * (1 - motion.gone)).toFloat(),
                        )
                    }
                }
            }
        },
    )
}

/** About thirty a second. */
private const val BEAT_MILLIS = 33L

private val RING = Color(0.99f, 0.98f, 0.94f)

private fun DrawScope.spread(ring: InkBreath.Ring, x: Double, y: Double, reach: Double, unit: Float, line: Stroke) {
    val wide = ((16 + reach * ring.reach) * unit).toFloat()
    drawOval(
        RING, Offset((x * unit).toFloat() - wide, (y * unit).toFloat() - wide * 0.42f), Size(wide * 2, wide * 0.84f), alpha = (ring.alpha * 0.75).toFloat(),
        style = line,
    )
}

private fun DrawScope.drawSitting(figure: ImageBitmap, sitting: InkSitting, unit: Float, alpha: Float) {
    val scale = unit * 0.92f
    drawImage(
        figure,
        dstOffset = IntOffset(
            (sitting.seat.x * unit - InkWalker.FEET.x * scale).roundToInt(), (sitting.seat.y * unit - InkWalker.FEET.y * scale).roundToInt(),
        ),
        dstSize = IntSize((InkWalker.WIDE * scale).roundToInt(), (InkWalker.TALL * scale).roundToInt()), alpha = alpha.coerceIn(0f, 1f),
        filterQuality = FilterQuality.Medium,
    )
}

/** The moon on the water, cut into strips that a breeze moves apart. Nothing here is made anew for a frame. */
private class InkMoonStrips(private val picture: Bitmap) {
    private val sources = Array(InkSettling.STRIPS) { strip -> Rect(0, edge(strip), picture.width, edge(strip + 1)) }

    /** Without smooth edges, or a hair of water would show between two strips. */
    private val paint = android.graphics.Paint().apply {
        isAntiAlias = false
        isFilterBitmap = true
    }

    private fun edge(strip: Int) = picture.height * strip / InkSettling.STRIPS

    fun draw(scope: DrawScope, moon: InkSitting.Moon, unit: Float, open: Double, motion: InkSittingMotion, unrest: Double, isStill: Boolean) = with(scope) {
        val wide = if (isStill) 0.84 else (0.56 + 0.44 * open) * (1 - 0.6 * motion.gone)
        val high = if (isStill) wide else 0.62 * wide / 0.84 + 0.38 * wide * wide
        val light = (if (isStill) 0.3 + 0.65 * open else 0.62 + 0.34 * open) * (1 - 0.35 * motion.voice) * (1 - motion.gone)
        paint.alpha = (255 * light).roundToInt()
        val scale = moon.radius / InkReflection.RADIUS * unit
        withTransform({
            translate((moon.x * unit).toFloat(), (moon.y * unit).toFloat())
            scale((wide * scale).toFloat(), (high * scale).toFloat(), Offset.Zero)
            translate(-InkReflection.WIDTH / 2f, -InkReflection.MIDDLE.toFloat())
        }) {
            val canvas = drawContext.canvas.nativeCanvas
            sources.forEachIndexed { index, source ->
                val aside = (InkSettling.shift(index, motion.time, unrest) * 2 * InkReflection.RADIUS).toFloat()
                canvas.translate(aside, 0f)
                canvas.drawBitmap(picture, source, source, paint)
                canvas.translate(-aside, 0f)
            }
        }
    }
}

/** "By the water of October 12", with the year when it is another one. Null at the pond. */
@Composable
internal fun inkWaterName(walkedAt: Instant?): String? {
    if (walkedAt == null) return null
    val locale = LocalConfiguration.current.locales[0]
    val day = remember(walkedAt, locale) {
        val zone = ZoneId.systemDefault()
        val walked = walkedAt.atZone(zone)
        val fields = if (walked.year == Instant.now().atZone(zone).year) "MMMMd" else "yMMMMd"
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, fields), locale).format(walked)
    }
    return stringResource(R.string.ink_by_the_water, day)
}

/** In the sky, where nothing else stands, for a few seconds after sitting down. The water itself is read out with the same words. */
@Composable
internal fun InkSittingName(name: String, color: Color, top: Dp) {
    var isTold by rememberSaveable { mutableStateOf(false) }
    var isShown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (isTold) return@LaunchedEffect
        delay(800)
        isShown = true
        delay(8_200)
        isShown = false
        isTold = true
    }
    val strength by animateFloatAsState(if (isShown) 1f else 0f, tween(if (isShown) 1500 else 2500), label = "name of the water")
    Text(
        name, style = pilgrimType.body.copy(fontSize = 21.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold), color = color, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = top).graphicsLayer { alpha = strength }.clearAndSetSemantics {},
    )
}

/** Light words on dark land, above in the sky and below at the time. */
internal class InkSittingInk(val above: InkPaper, val below: InkPaper)

/**
 * The words change color when the next light is halfway there. Before that
 * they would be light on land that is still light.
 */
@Composable
internal fun inkSittingInk(state: InkSittingPlace.State, paper: InkPaper): InkSittingInk {
    fun ink() = InkSittingInk(if (state.isDarkAbove(paper)) InkPaper.DARK else InkPaper.LIGHT, if (state.isDark(paper)) InkPaper.DARK else InkPaper.LIGHT)
    var ink by remember { mutableStateOf(ink()) }
    var hadImage by remember { mutableStateOf(false) }
    LaunchedEffect(state.image, paper) {
        if (hadImage && state.image != null) delay((InkSittingMotion.RELIGHT * 500).toLong())
        hadImage = state.image != null
        ink = ink()
    }
    return ink
}

/** Paper from edge to edge, the painting on it when it is there, and the name of the water for a while. */
@Composable
internal fun InkSittingBackground(
    place: InkSittingPlace,
    state: InkSittingPlace.State,
    here: Pair<Double, Double>?,
    breath: InkBreath,
    elapsedSeconds: Int,
    isListening: Boolean,
    isClosing: Boolean,
    ink: InkSittingInk,
    name: String?,
    clock: Dp,
    modifier: Modifier,
) {
    val paper = inkPaper()
    BoxWithConstraints(modifier.background(InkColors.paper(paper))) {
        val page = remember(constraints.maxWidth, constraints.maxHeight) { InkSittingPage(constraints.maxWidth, constraints.maxHeight) }
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val near by rememberUpdatedState(here)
        LaunchedEffect(place, paper, page.tall, lifecycle) {
            if (page.tall == 0.0) return@LaunchedEffect
            // In a pocket there is nothing to paint for. Whoever comes back sees the light of that hour.
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                place.open(paper, page.tall, near)
                while (true) {
                    place.look()
                    delay(60_000)
                }
            }
        }
        InkSittingStage(state, page, breath, elapsedSeconds, isListening, isClosing)
        if (name != null && state.image != null) InkSittingName(name, InkColors.ink(ink.above), top = maxOf(maxHeight * 0.1f, clock + 8.dp))
    }
    ClockColor(isDark = ink.above != InkPaper.LIGHT)
}
