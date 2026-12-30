// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.times
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.ink.InkBranch
import org.walktalkmeditate.pilgrim.core.ink.InkHangingLantern
import org.walktalkmeditate.pilgrim.core.ink.InkSway
import org.walktalkmeditate.pilgrim.ui.design.LocalReduceMotion
import org.walktalkmeditate.pilgrim.ui.design.seals.SealSpec
import org.walktalkmeditate.pilgrim.ui.etegami.EtegamiSealBitmapRenderer

/** What moves the branch. It asks for frames only until everything hangs still again. */
@Stable
internal class InkHanging(private val isStill: Boolean) {
    private val sway = InkSway()
    private val awake = Channel<Unit>(Channel.CONFLATED)
    private var wantedLift = 0.0
    var bend by mutableDoubleStateOf(0.0)
        private set
    var swing by mutableDoubleStateOf(0.0)
        private set

    /** How much higher than usual the branch is, in thousandths of the page's width. */
    var lift by mutableDoubleStateOf(0.0)
        private set

    val hangsStill: Boolean get() = sway.isStill

    /** False where the branch must lie over words, which are then read through it. */
    var isClear by mutableStateOf(true)
        private set

    /** In thousandths of the page's width, positive when the land moves up. */
    fun push(distance: Double) {
        if (isStill) return
        sway.push(distance)
        awake.trySend(Unit)
    }

    /** The land has come to rest with these words on it. */
    fun settle(words: List<ClosedFloatingPointRange<Double>>) {
        val free = InkBranch.lift(words)
        isClear = free != null
        wantedLift = free ?: 0.0
        if (isStill) lift = wantedLift else awake.trySend(Unit)
    }

    suspend fun run() {
        for (call in awake) {
            var last = withFrameNanos { it }
            do {
                withFrameNanos { now ->
                    val seconds = (now - last) / 1e9
                    last = now
                    sway.step(seconds)
                    lift += (wantedLift - lift) * (1 - exp(-min(seconds, 0.1) * 3.5))
                    if (abs(wantedLift - lift) < 0.3) lift = wantedLift
                    bend = sway.bend
                    swing = sway.swing
                }
            } while (!sway.isStill || lift != wantedLift)
        }
    }

    /** While [hasAir], like everything else that moves by itself. */
    suspend fun breezes(hasAir: () -> Boolean) {
        while (!isStill) {
            delay(14_000)
            if (!hasAir()) continue
            if (sway.isStill) sway.breeze()
            awake.trySend(Unit)
        }
    }
}

/** The painted parts, made once for each season and light. */
internal class InkBranchPicture(val leaves: ImageBitmap, val wood: ImageBitmap, val lantern: Pair<ImageBitmap, ImageBitmap>? = null)

/**
 * The branch with the latest seal on its thread, in the corner of the painted
 * Journal. Only the seal can be touched. Its lower edge is where the bar
 * begins.
 *
 * Ported from `Pilgrim/Scenes/Ink/InkBranchView.swift`.
 */
@Composable
internal fun InkBranchView(
    hanging: InkHanging,
    picture: InkBranchPicture?,
    seal: SealSpec?,
    hasAir: () -> Boolean,
    onOpenSeals: () -> Unit,
    modifier: Modifier = Modifier,
    isLit: Boolean = false,
    onAsk: () -> Unit = {},
) {
    val dusk by animateFloatAsState(if (isLit) 1f else 0f, tween(if (LocalReduceMotion.current) 300 else 1500), label = "dusk")
    LaunchedEffect(hanging) { hanging.run() }
    LaunchedEffect(hanging) { hanging.breezes(hasAir) }
    val strength by animateFloatAsState(if (hanging.isClear) 1f else 0.3f, tween(400), label = "branch")
    BoxWithConstraints(modifier.fillMaxSize()) {
        val unit = maxWidth / EmakiCanvas.WIDTH
        val px = with(LocalDensity.current) { unit.toPx() }
        fun y(page: Double) = maxHeight - (EmakiCanvas.H - page).toFloat() * unit
        val radius = InkBranch.TAG_RADIUS.toFloat() * unit
        val length = (InkBranch.TAG.y - InkBranch.KNOT.y).toFloat() * unit
        Box(
            Modifier
                .offset(x = InkBranch.KNOT.x.toFloat() * unit - radius, y = y(InkBranch.KNOT.y))
                .requiredSize(radius * 2, length + radius)
                .graphicsLayer {
                    // The knot goes where the branch takes it.
                    val across = InkBranch.KNOT.x - InkBranch.ROOT.x
                    val down = InkBranch.KNOT.y - InkBranch.ROOT.y
                    translationX = ((across * cos(hanging.bend) - down * sin(hanging.bend) - across) * px).toFloat()
                    translationY = ((across * sin(hanging.bend) + down * cos(hanging.bend) - down - hanging.lift) * px).toFloat()
                    rotationZ = Math.toDegrees(hanging.swing).toFloat()
                    transformOrigin = TransformOrigin(0.5f, 0f)
                }
                .drawBehind {
                    // As much longer as the branch is higher, so the seal stays under the same thumb.
                    val end = size.height - radius.toPx() * 2 + (hanging.lift * px).toFloat() + 10 * px
                    drawLine(THREAD, Offset(size.width / 2, 0f), Offset(size.width / 2, end), strokeWidth = 4 * px)
                },
        ) {
            Box(
                Modifier.offset(y = length - radius).graphicsLayer {
                    translationY = (hanging.lift * px).toFloat()
                    alpha = 1 - 0.4f * dusk
                },
            ) {
                InkSealTag(picture?.wood, seal, Modifier.size(radius * 2), onOpenSeals)
            }
        }
        picture?.lantern?.let { InkLanternTag(it, hanging, unit, px, y(InkBranch.LANTERN_KNOT.y), isLit, dusk, onAsk) }
        if (picture != null) {
            val box = InkBranch.FRAME
            Image(
                picture.leaves, contentDescription = null, contentScale = ContentScale.FillBounds,
                // Dusk falls on it, too.
                colorFilter = if (dusk == 0f) null else ColorFilter.tint(DUSK.copy(alpha = 0.55f * dusk), BlendMode.SrcAtop),
                modifier = Modifier
                    .offset(x = box.x0.toFloat() * unit, y = y(box.y0))
                    .requiredSize((box.x1 - box.x0).toFloat() * unit, (box.y1 - box.y0).toFloat() * unit)
                    .graphicsLayer {
                        translationY = -(hanging.lift * px).toFloat()
                        rotationZ = Math.toDegrees(hanging.bend).toFloat()
                        transformOrigin = TransformOrigin(
                            ((InkBranch.ROOT.x - box.x0) / (box.x1 - box.x0)).toFloat(), ((InkBranch.ROOT.y - box.y0) / (box.y1 - box.y0)).toFloat(),
                        )
                        alpha = strength
                    },
            )
        }
    }
}

/** The paper lantern. Lit, it makes dusk on the land, and touched again it is day. */
@Composable
private fun InkLanternTag(pictures: Pair<ImageBitmap, ImageBitmap>, hanging: InkHanging, unit: Dp, px: Float, y: Dp, isLit: Boolean, dusk: Float, onAsk: () -> Unit) {
    val name = stringResource(if (isLit) R.string.ink_lantern_lit else R.string.ink_lantern)
    val action = stringResource(if (isLit) R.string.ink_lantern_day else R.string.ink_lantern_ask)
    val wide = unit * InkHangingLantern.WIDE
    val tall = unit * InkHangingLantern.TALL
    val thread = unit * InkBranch.LANTERN_THREAD.toFloat()
    // A finger needs more than a small lantern.
    val touch = DpSize(wide.coerceAtLeast(48.dp), tall.coerceAtLeast(48.dp))
    Box(
        Modifier.offset(x = InkBranch.LANTERN_KNOT.x.toFloat() * unit - touch.width / 2, y = y).requiredSize(touch.width, thread + touch.height).graphicsLayer {
            val across = InkBranch.LANTERN_KNOT.x - InkBranch.ROOT.x
            val down = InkBranch.LANTERN_KNOT.y - InkBranch.ROOT.y
            translationX = ((across * cos(hanging.bend) - down * sin(hanging.bend) - across) * px).toFloat()
            translationY = ((across * sin(hanging.bend) + down * cos(hanging.bend) - down - hanging.lift) * px).toFloat()
            rotationZ = Math.toDegrees(hanging.swing * 0.8).toFloat()
            transformOrigin = TransformOrigin(0.5f, 0f)
        }.drawBehind {
            // As much longer as the branch is higher.
            val end = (thread.toPx() + (hanging.lift * px).toFloat()).coerceAtLeast(0f) + 1.dp.toPx()
            drawLine(LANTERN_THREAD, Offset(size.width / 2, 0f), Offset(size.width / 2, end), strokeWidth = 2.4f * px)
        },
    ) {
        Box(
            Modifier.offset(y = thread).size(touch).graphicsLayer { translationY = (hanging.lift * px).toFloat().coerceAtLeast(-thread.toPx()) }
                .drawBehind {
                    if (dusk == 0f) return@drawBehind
                    val middle = Offset(size.width / 2, tall.toPx() * 0.55f)
                    val reach = 150 * px
                    drawCircle(
                        Brush.radialGradient(0f to LANTERN_LIGHT.copy(alpha = 0.7f), 0.4f to LANTERN_LIGHT.copy(alpha = 0.25f), 1f to LANTERN_LIGHT.copy(alpha = 0f), center = middle, radius = reach),
                        reach, middle, alpha = dusk,
                    )
                }
                .testTag("ink_lantern").clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClickLabel = action, onClick = onAsk)
                .semantics { contentDescription = name },
            contentAlignment = Alignment.TopCenter,
        ) {
            Image(pictures.first, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.requiredSize(wide, tall))
            if (dusk > 0) Image(pictures.second, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.requiredSize(wide, tall).graphicsLayer { alpha = dusk })
        }
    }
}

/** The round of wood with the seal of the latest walk. A new seal turns it over. */
@Composable
private fun InkSealTag(wood: ImageBitmap?, seal: SealSpec?, modifier: Modifier, onOpen: () -> Unit) {
    val context = LocalContext.current
    val isStill = LocalReduceMotion.current
    val turn = remember { Animatable(0f) }
    var print by remember { mutableStateOf<Pair<String, ImageBitmap>?>(null) }
    LaunchedEffect(seal) {
        if (seal == null) {
            print = null
            turn.snapTo(0f)
            return@LaunchedEffect
        }
        val next = seal.uuid to withContext(Dispatchers.Default) { sealPrint(seal, context) }
        val isNew = print != null && print?.first != next.first && !isStill
        if (isNew) turn.animateTo(90f, tween(450, easing = FastOutLinearInEasing))
        print = next
        if (isNew) {
            turn.snapTo(-90f)
        }
        // Also when an earlier turn was cut short by news of the same walk.
        turn.animateTo(0f, tween(450, easing = LinearOutSlowInEasing))
    }
    val label = stringResource(R.string.home_action_view_goshuin)
    Box(
        modifier
            .clip(CircleShape)
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onOpen)
            .semantics { contentDescription = label }
            .testTag("ink_seal"),
    )
    BoxWithConstraints(
        modifier.graphicsLayer {
            rotationY = turn.value
            cameraDistance = 12 * density
        },
        contentAlignment = Alignment.Center,
    ) {
        // The painting of the wood has room around it for its shadow.
        val reach = maxWidth * ((InkBranch.TAG_FRAME.x1 - InkBranch.TAG_FRAME.x0) / (InkBranch.TAG_RADIUS * 2)).toFloat()
        if (wood != null) Image(wood, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.requiredSize(reach))
        print?.let { (_, image) ->
            Image(image, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.requiredSize(maxWidth * 0.89f).testTag("ink_seal_print"))
        }
    }
}

/** A seal as it comes out on wood: in vermilion, with its fine lines thick enough to be read this small. */
internal fun sealPrint(seal: SealSpec, context: Context, onDark: Boolean = false): ImageBitmap {
    val size = 216
    val once = EtegamiSealBitmapRenderer.renderToBitmap(seal, if (onDark) PRINT_ON_DARK else PRINT, size, context)
    val print = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(print)
    for ((x, y) in listOf(0f to 0f, 1.2f to 0f, -1.2f to 0f, 0f to 1.2f, 0f to -1.2f)) canvas.drawBitmap(once, x, y, null)
    once.recycle()
    return print.asImageBitmap()
}

private val THREAD = Color(0.72f, 0.2f, 0.14f)
private val LANTERN_THREAD = Color(0.2f, 0.17f, 0.15f)
private val LANTERN_LIGHT = Color(1f, 0.8f, 0.42f)
private val DUSK = Color(0.13f, 0.18f, 0.33f)
private val PRINT = Color(0.62f, 0.16f, 0.1f)
private val PRINT_ON_DARK = Color(0.93f, 0.45f, 0.36f)
