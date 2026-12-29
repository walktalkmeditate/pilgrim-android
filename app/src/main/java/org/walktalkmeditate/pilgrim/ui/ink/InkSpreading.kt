// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.app.Activity
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlin.coroutines.resume
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.walktalkmeditate.pilgrim.core.ink.InkSpread

// Something that ink uncovers, or takes away, with a wet rim running ahead.
// Ported from `Pilgrim/Scenes/Ink/InkSpreadView.swift`.

/** The two small pictures that a frame of spreading ink needs, kept from frame to frame. */
@Stable
internal class InkEdge(private val spread: InkSpread) {
    private val colors = IntArray(spread.width * spread.height)
    private val hole = Bitmap.createBitmap(spread.width, spread.height, Bitmap.Config.ARGB_8888)
    private val rim = Bitmap.createBitmap(spread.width, spread.height, Bitmap.Config.ARGB_8888)
    private val paint = Paint()

    /** [isInside] shows the content where the ink has been, and otherwise where it has not. */
    fun DrawScope.draw(time: Double, isInside: Boolean, content: DrawScope.() -> Unit) {
        spread.covered(time, colors, isInside)
        hole.setPixels(colors, 0, spread.width, 0, 0, spread.width, spread.height)
        spread.rim(time, colors)
        rim.setPixels(colors, 0, spread.width, 0, 0, spread.width, spread.height)
        val whole = IntSize(size.width.roundToInt(), size.height.roundToInt())
        drawIntoCanvas { it.saveLayer(Rect(Offset.Zero, size), paint) }
        content()
        drawImage(hole.asImageBitmap(), dstSize = whole, blendMode = BlendMode.DstIn)
        drawIntoCanvas { it.restore() }
        drawImage(rim.asImageBitmap(), dstSize = whole)
    }
}

/** A picture that ink uncovers, [delayMillis] after it is there. */
@Composable
internal fun InkUncovering(image: ImageBitmap, spread: () -> InkSpread, delayMillis: Long, millis: Int, modifier: Modifier = Modifier, then: () -> Unit = {}) {
    val edge by produceState<InkEdge?>(null) { value = withContext(Dispatchers.Default) { InkEdge(spread()) } }
    val time = remember { Animatable(0f) }
    val done by rememberUpdatedState(then)
    LaunchedEffect(Unit) {
        delay(delayMillis)
        time.animateTo(1f, tween(millis, easing = LinearEasing))
        done()
    }
    Canvas(modifier) {
        val now = InkSpread.eased(time.value.toDouble())
        if (now > 0) edge?.run { draw(now, isInside = true) { drawImage(image, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt())) } }
    }
}

/**
 * Ink on and off, in front of the walker. The page as it was stays on top as a
 * picture, and the ink takes it away.
 */
@Stable
internal class InkSwitch(private val scope: CoroutineScope, private val picture: suspend () -> Bitmap?) {
    internal class Cover(val image: ImageBitmap, val edge: InkEdge?, val isOn: Boolean) {
        val time = Animatable(0f)
    }

    var cover by mutableStateOf<Cover?>(null)
        private set
    private var running: Job? = null

    /** [at] is where the finger touched, in the window. [change] happens under the picture. */
    fun turn(isOn: Boolean, at: Offset, isStill: Boolean, change: () -> Unit) {
        val earlier = running
        // Undispatched, so that whoever cuts it short still finds the change made.
        running = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var isChanged = false
            var covering: Cover? = null
            try {
                // What was asked first is done first.
                earlier?.cancelAndJoin()
                val before = picture() ?: return@launch
                val edge = if (isStill) null else withContext(Dispatchers.Default) {
                    val scale = InkSpread.WIDTH.toDouble() / before.width
                    InkEdge(InkSpread.from(at.x * scale, at.y * scale, height = (before.height * scale).toInt()))
                }
                covering = Cover(before.asImageBitmap(), edge, isOn)
                cover = covering
                withFrameNanos { }
                isChanged = true
                change()
                // The new page needs a moment to be there.
                withFrameNanos { }
                covering.time.animateTo(1f, tween(if (isStill) 400 else if (isOn) 1500 else 1100, easing = LinearEasing))
            } finally {
                if (!isChanged) change()
                if (cover === covering) cover = null
            }
        }
    }

    /** Whoever leaves the app half way finds it done. */
    fun finish() {
        running?.cancel()
        cover = null
    }
}

internal val LocalInkSwitch = compositionLocalOf<InkSwitch?> { null }

@Composable
internal fun InkSwitchCover(switch: InkSwitch) {
    LifecycleStartEffect(switch) { onStopOrDispose { switch.finish() } }
    val cover = switch.cover ?: return
    Canvas(Modifier.fillMaxSize()) {
        val time = cover.time.value.toDouble()
        val whole = IntSize(size.width.roundToInt(), size.height.roundToInt())
        if (cover.edge == null) {
            drawImage(cover.image, dstSize = whole, alpha = 1 - time.toFloat())
        } else {
            // On, the new page comes out of the finger. Off, the ink page dries back into it.
            val now = if (cover.isOn) InkSpread.eased(time) else 1 - time.pow(1.3)
            cover.edge.run { draw(now, isInside = !cover.isOn) { drawImage(cover.image, dstSize = whole) } }
        }
    }
}

/** The window as it is seen now, null where that cannot be had. */
internal suspend fun pictureOf(activity: Activity?): Bitmap? {
    val window = activity?.window ?: return null
    val view = window.decorView
    if (view.width == 0 || view.height == 0) return null
    return try {
        val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        suspendCancellableCoroutine { waiting ->
            PixelCopy.request(window, image, { result -> waiting.resume(image.takeIf { result == PixelCopy.SUCCESS }) }, Handler(Looper.getMainLooper()))
        }
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }
}
