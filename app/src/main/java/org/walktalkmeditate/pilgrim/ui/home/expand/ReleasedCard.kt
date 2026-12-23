// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.home.expand

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.ui.settings.about.FootprintShape
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimColors
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimType

/** The pieces of [ExpandCardSheet] only an archived walk has (iOS `InkScrollView.swift` @ v1.6.0). */
@Composable
internal fun ReleasedFootprint() {
    val fog = pilgrimColors.fog
    Canvas(Modifier.size(width = 12.dp, height = 18.dp)) {
        drawPath(FootprintShape.path(size.width, size.height), fog, style = Stroke(1.dp.toPx()))
    }
}

@Composable
internal fun ReleasedTag() {
    val fog = pilgrimColors.fog
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(10.dp)) {
            val width = 1.5.dp.toPx()
            val radius = (size.minDimension - width) / 2
            val gap = (2 * PI * radius / DOTS).toFloat()
            val dots = PathEffect.dashPathEffect(floatArrayOf(0.01f, gap - 0.01f))
            drawCircle(fog, radius, style = Stroke(width, cap = StrokeCap.Round, pathEffect = dots))
        }
        Text(stringResource(R.string.journal_expand_released), style = pilgrimType.caption, color = fog)
    }
}

@Composable
internal fun ReleasedNote() {
    Text(
        text = stringResource(R.string.journal_expand_released_detail),
        style = pilgrimType.caption,
        color = pilgrimColors.fog,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
    )
}

/** Compose's own border cannot be dashed. */
internal fun Modifier.dashedBorder(color: Color): Modifier = drawWithContent {
    drawContent()
    val width = 1.dp.toPx()
    drawRoundRect(
        color = color,
        topLeft = Offset(width / 2, width / 2),
        size = Size(size.width - width, size.height - width),
        cornerRadius = CornerRadius(16.dp.toPx() - width / 2),
        style = Stroke(width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))),
    )
}

private const val DOTS = 10
