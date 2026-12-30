// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudio
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.ui.design.LocalReduceMotion
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimColors
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimType

@HiltViewModel
internal class InkInvitationViewModel @Inject constructor(private val studio: EmakiStudio, private val preferences: InkPreferences) : ViewModel() {
    var stamp by mutableStateOf<Bitmap?>(null)
        private set

    /** Whether to invite now. One of the walker's own walks is painted by then, if it could be. */
    suspend fun isDue(walks: Int, paper: InkPaper): Boolean {
        if (!isDue(walks, preferences.isOn.first(), preferences.isInvited())) return false
        try {
            val roll = studio.open()
            roll.book.walks.lastOrNull { !it.isReleased && it.line != null }?.let { stamp = inkStamp(it.id, roll, studio, paper) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return false
        }
        return isDue(walks, preferences.isOn.first(), preferences.isInvited())
    }

    fun seen() {
        viewModelScope.launch { preferences.invited() }
    }

    fun turnOn() {
        viewModelScope.launch { preferences.set(true) }
    }

    companion object {
        fun isDue(walks: Int, isOn: Boolean, wasInvited: Boolean): Boolean = walks >= 3 && !isOn && !wasInvited
    }
}

/** Long enough to have been seen. */
private const val GLANCE = 2_000L

/**
 * One quiet invitation in the Journal with Ink off, with one of the walker's
 * own walks as it would be painted. It is there for one visit and never comes
 * again, whatever the walker does with it.
 *
 * Ported from `Pilgrim/Scenes/Ink/InkInvitation.swift`.
 */
@Composable
internal fun InkInvitation(walks: Int, isHidden: Boolean, modifier: Modifier = Modifier, viewModel: InkInvitationViewModel = hiltViewModel()) {
    val paper = inkPaper()
    val isStill = LocalReduceMotion.current
    val switch = LocalInkSwitch.current
    var isShown by remember { mutableStateOf(false) }
    var door by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(walks) {
        if (!isShown && !viewModel.isDue(walks, paper)) return@LaunchedEffect
        isShown = true
        // Whoever left before that has not seen it, and the glance begins anew.
        delay(GLANCE)
        viewModel.seen()
    }
    AnimatedVisibility(isShown && !isHidden, modifier, enter = fadeIn(tween(if (isStill) 0 else 800)), exit = fadeOut(tween(if (isStill) 0 else 300))) {
        val shape = RoundedCornerShape(16.dp)
        Row(
            Modifier.shadow(6.dp, shape).background(pilgrimColors.parchmentSecondary, shape).padding(start = 10.dp, top = 10.dp, bottom = 10.dp).testTag("ink_invitation"),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            viewModel.stamp?.let {
                Image(
                    remember(it) { it.asImageBitmap() }, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.size(62.dp, 88.dp).clip(RoundedCornerShape(8.dp)),
                )
            }
            Column(Modifier.weight(1f, fill = false)) {
                CappedText(1.6f) { Text(stringResource(R.string.ink_invitation), style = pilgrimType.body, color = pilgrimColors.ink) }
                Box(
                    Modifier.heightIn(min = 48.dp).onGloballyPositioned { door = it.boundsInWindow().center }
                        .clickable(role = Role.Button, onClickLabel = stringResource(R.string.ink_invitation_hint)) {
                            val change = {
                                isShown = false
                                viewModel.turnOn()
                            }
                            switch?.turn(true, door, isStill, change) ?: change()
                        }
                        .testTag("ink_invitation_show"),
                    contentAlignment = Alignment.CenterStart,
                ) { Text(stringResource(R.string.ink_invitation_show), style = pilgrimType.button, color = pilgrimColors.stone) }
            }
            IconButton(
                onClick = {
                    isShown = false
                    viewModel.seen()
                },
            ) { Icon(Icons.Filled.Close, stringResource(R.string.ink_close), Modifier.size(16.dp), tint = pilgrimColors.fog) }
        }
    }
}
