// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.ink.InkFilm
import org.walktalkmeditate.pilgrim.core.ink.InkSounds
import org.walktalkmeditate.pilgrim.core.ink.InkWalker
import org.walktalkmeditate.pilgrim.ui.design.LocalReduceMotion

/**
 * The film of a year on the screen. A touch stops it and lets it go on, and at
 * the end it begins again. With reduced motion it waits until somebody wants
 * it.
 *
 * Ported from `Pilgrim/Scenes/Ink/InkFilmView.swift`.
 *
 * @param ambience the quiet sound of the land, that goes with it.
 */
@Composable
internal fun InkFilmStage(painter: InkFilmPainter, ambience: InkAmbience?, modifier: Modifier = Modifier) {
    val isStill = LocalReduceMotion.current
    // Another year begins at its beginning. Only other words change nothing.
    var time by remember(painter.film.year) { mutableDoubleStateOf(0.0) }
    var isPlaying by remember(painter.film.year) { mutableStateOf(!isStill) }
    val seconds = painter.film.seconds
    LifecycleResumeEffect(Unit) { onPauseOrDispose { isPlaying = false } }
    LaunchedEffect(isPlaying, painter.film.year) {
        if (!isPlaying) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (time < seconds) {
            val now = withFrameNanos { it }
            // As many pictures as the file has, and no more.
            if (now - last < 1_000_000_000L / InkFilm.RATE - 4_000_000) continue
            time = (time + ((now - last) / 1e9).coerceAtMost(0.1)).coerceAtMost(seconds)
            last = now
        }
        isPlaying = false
    }
    if (ambience != null) LaunchedEffect(ambience, painter.film.year) {
        val moves = { isPlaying && painter.film.at(time).figure in 1..InkWalker.STEPS }
        ambience.run(isMoving = moves, isSomeoneSpeaking = { false }) { InkFilm.sound(painter.film.at(time).day) as InkSounds? }
    }
    val view = LocalView.current
    DisposableEffect(isPlaying) {
        val isAwake = isPlaying
        if (isAwake) view.keepScreenOn = true
        onDispose { if (isAwake) view.keepScreenOn = false }
    }
    val name = stringResource(if (isPlaying) R.string.ink_film_pause else R.string.ink_film_play)
    Box(
        modifier.clipToBounds().testTag("ink_film")
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                if (!isPlaying && time >= seconds) time = 0.0
                isPlaying = !isPlaying
            }.semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) { with(painter) { paint(time) } }
        if (!isPlaying && (time == 0.0 || time >= seconds)) Icon(Icons.Filled.PlayArrow, contentDescription = null, Modifier.size(56.dp), tint = Color.White.copy(alpha = 0.9f))
    }
}
