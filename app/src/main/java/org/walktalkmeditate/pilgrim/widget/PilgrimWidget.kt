// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Box
import androidx.glance.layout.fillMaxSize
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import org.walktalkmeditate.pilgrim.R

/** The home screen widget: Path by the hour, without words or numbers. See [InkHomeWidget]. */
class PilgrimWidget : GlanceAppWidget() {
    /** A painting covers the widget as it is. */
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val home = InkHomeWidget.of(context)
        val first = home.first(id)
        provideContent { home.shown(first)?.let { InkHomeContent(it) } ?: Paper() }
    }
}

/** For the moment in which there was no memory for the picture. */
@Composable
private fun Paper() {
    val context = LocalContext.current
    val name = context.getString(R.string.widget_display_name)
    Box(
        GlanceModifier.fillMaxSize().background(PARCHMENT).cornerRadius(12.dp).semantics { contentDescription = name }
            .clickable(actionStartActivity(inkHomeIntent(context, walk = null))),
    ) {}
}

/** As in the app's own colors, which Glance cannot read. */
private val PARCHMENT = ColorProvider(day = Color(0xFFF5F0E8), night = Color(0xFF1C1914))
