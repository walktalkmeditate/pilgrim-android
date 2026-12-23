// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.emaki

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.min
import kotlin.math.roundToInt
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPainting
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPrint

internal val EmakiPaper = Color(EmakiPrint.PAPER)
internal val EmakiPageShape = RoundedCornerShape(3.dp)

/**
 * One painting on its paper, whole or with a single walk lit.
 *
 * Ported from `Pilgrim/Scenes/Emaki/EmakiPageView.swift:4-51@6b112a5`. The
 * numbers are read while drawing, so an animation redraws and does nothing else.
 *
 * @param part see `EmakiPart`. The rest of the page stands back.
 * @param rest how much of everything but the part shows.
 * @param bloom from 0, not yet painted, to 1: how far the ink of the part has
 * run, or how much of the whole page shows when it has no part.
 * @param isStill the ink fades in where it is instead of running.
 */
@Composable
internal fun EmakiPage(
    painting: EmakiPainting?,
    modifier: Modifier = Modifier,
    part: Bitmap? = null,
    rest: () -> Float = { 0.3f },
    bloom: () -> Float = { 1f },
    isStill: Boolean = false,
) {
    val image = remember(painting) { painting?.image?.asImageBitmap() }
    val mask = remember(part) { part?.asImageBitmap() }
    Canvas(modifier.aspectRatio((EmakiCanvas.W / EmakiCanvas.H).toFloat()).clip(EmakiPageShape)) {
        drawRect(EmakiPaper)
        if (image == null) return@Canvas
        fill(image, alpha = if (mask == null) bloom() else rest())
        if (mask != null && bloom() > 0f) drawPart(image, mask, bloom(), isStill)
    }
}

private fun DrawScope.fill(image: ImageBitmap, alpha: Float = 1f, blendMode: BlendMode = BlendMode.SrcOver) = drawImage(
    image, dstOffset = IntOffset.Zero, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
    alpha = alpha, blendMode = blendMode, filterQuality = FilterQuality.High,
)

private fun DrawScope.drawPart(image: ImageBitmap, mask: ImageBitmap, bloom: Float, isStill: Boolean) = drawIntoCanvas { canvas ->
    canvas.saveLayer(Rect(Offset.Zero, size), Paint().apply { alpha = if (isStill) bloom else 1f })
    fill(image)
    fill(mask, blendMode = BlendMode.DstIn)
    if (!isStill) {
        val ink = Brush.radialGradient(
            0f to Color.White, 0.5f to Color.White, 1f to Color.Transparent,
            center = Offset(size.width / 2, size.height * 0.75f), radius = size.height * 1.3f * bloom,
        )
        drawRect(ink, blendMode = BlendMode.DstIn)
    }
    canvas.restore()
}

/** Words that are large to begin with. Any larger and nothing is left of the painting on a small phone. */
@Composable
internal fun EmakiCappedText(largest: Float = 1.5f, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, min(density.fontScale, largest)), content = content)
}
