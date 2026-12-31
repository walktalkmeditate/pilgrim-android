// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/**
 * Rings on water, and dots at the edge of the page for the water that is too
 * far away to be seen. Each goes by itself, and then nothing is drawn.
 *
 * Ported from `Pilgrim/Scenes/Ink/InkAnswers.swift`.
 */
@Stable
internal class InkAnswers(private val now: () -> Long = System::nanoTime) {
    /** [y] counts from the top of Path, on a page 1000 wide, and so do [width] and [height]. */
    class Ring(val x: Double, val y: Double, val width: Double, val height: Double, val since: Long)

    /** [part] of the way from the newest walk to the oldest. */
    class Dot(val part: Double, val isFirst: Boolean, val since: Long)

    val rings = mutableStateListOf<Ring>()
    val dots = mutableStateListOf<Dot>()
    var time by mutableLongStateOf(0L)
        private set

    fun ring(x: Double, y: Double, width: Double, height: Double) {
        rings += Ring(x, y, width, height, now())
    }

    fun dot(part: Double, isFirst: Boolean) {
        dots += Dot(part, isFirst, now())
    }

    /** Runs while there is one, and not a picture longer. */
    suspend fun run() = snapshotFlow { rings.isNotEmpty() || dots.isNotEmpty() }.collect { isNeeded ->
        while (isNeeded && (rings.isNotEmpty() || dots.isNotEmpty())) {
            withFrameNanos { }
            time = now()
            rings.removeAll { (time - it.since) / 1e9 > RING + SECOND }
            dots.removeAll { (time - it.since) / 1e9 > DOT }
        }
    }

    companion object {
        const val RING = 1.6
        const val SECOND = 0.42
        const val DOT = 6.0
    }
}

@Composable
internal fun InkAnswersView(answers: InkAnswers, paper: Color, isStill: Boolean, clock: Float, bar: Float, position: () -> Double, unit: Float) {
    LaunchedEffect(answers) { answers.run() }
    Canvas(Modifier.fillMaxSize()) {
        if (answers.rings.isEmpty() && answers.dots.isEmpty()) return@Canvas
        val time = answers.time
        val top = position()
        if (!isStill) for (ring in answers.rings) for (delay in listOf(0.0, InkAnswers.SECOND)) {
            val at = ((time - ring.since) / 1e9 - delay) / InkAnswers.RING
            if (at <= 0 || at >= 1) continue
            val far = (1 - (1 - at) * (1 - at)).toFloat()
            val size = Size((ring.width * 1.16 * unit).toFloat() * far, (ring.height * 1.24 * unit).toFloat() * far)
            val middle = Offset((ring.x * unit).toFloat(), ((ring.y - top) * unit).toFloat())
            drawRing(Color.White, middle, size, 0.85f * (1 - at).toFloat())
            drawRing(paper, middle + Offset(0f, 1.2.dp.toPx()), size, 0.6f * (1 - at).toFloat())
        }
        for (dot in answers.dots) {
            val at = (time - dot.since) / 1e9
            val middle = Offset(size.width - 11.dp.toPx(), clock + 24.dp.toPx() + (size.height - bar - clock - 48.dp.toPx()) * dot.part.toFloat())
            val alpha = (at / 0.24).coerceIn(0.0, 1.0) * ((InkAnswers.DOT - at) / 1.2).coerceIn(0.0, 1.0) * 0.85
            drawCircle(paper, (if (dot.isFirst) 4.2f else 3f).dp.toPx(), middle, alpha.toFloat())
            val spread = (at / 1.3).toFloat()
            if (!isStill && spread < 1) drawCircle(paper, (3 + 13 * spread).dp.toPx(), middle, 0.8f * (1 - spread), Stroke(1.2.dp.toPx()))
        }
    }
}

private fun DrawScope.drawRing(color: Color, middle: Offset, size: Size, alpha: Float) =
    drawOval(color, middle - Offset(size.width / 2, size.height / 2), size, alpha, Stroke(1.4.dp.toPx()))
