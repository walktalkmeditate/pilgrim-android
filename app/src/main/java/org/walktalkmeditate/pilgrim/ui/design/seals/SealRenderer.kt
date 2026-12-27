// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.design.seals

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext

/**
 * A goshuin seal on screen, in [SealSpec.ink], at whatever size
 * [modifier] gives it. [SealPainter] does the drawing, as it does for
 * every bitmap, so the seal on screen is the seal that is shared.
 */
@Composable
fun SealRenderer(
    spec: SealSpec,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val painter = remember(spec, context) { SealPainter(spec, context) }
    Canvas(modifier = modifier.aspectRatio(1f)) {
        drawIntoCanvas { painter.draw(it.nativeCanvas, spec.ink, size.minDimension) }
    }
}
