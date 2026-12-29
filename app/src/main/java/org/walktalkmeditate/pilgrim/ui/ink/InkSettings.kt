// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.graphics.Bitmap
import android.util.Log
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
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
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudio
import org.walktalkmeditate.pilgrim.core.ink.InkLand
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.core.ink.InkToday
import org.walktalkmeditate.pilgrim.data.appearance.AppearanceMode
import org.walktalkmeditate.pilgrim.domain.WalkMode
import org.walktalkmeditate.pilgrim.ui.theme.LocalIsConstellation
import org.walktalkmeditate.pilgrim.ui.theme.LocalPilgrimColors
import org.walktalkmeditate.pilgrim.ui.theme.LocalPilgrimDarkTheme
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimColors
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimType

// Settings as an ink page.
// Ported from `Pilgrim/Scenes/Ink/{InkSettings,InkPaperHere}.swift`.

/** The paper of the theme that is on. */
@Composable
internal fun inkPaper(): InkPaper = when {
    LocalIsConstellation.current -> InkPaper.CONSTELLATION
    LocalPilgrimDarkTheme.current -> InkPaper.DARK
    else -> InkPaper.LIGHT
}

/** Whether Ink is on, for pages that are not told. */
internal val LocalIsInk = compositionLocalOf { false }

/** Lays ink paper under everything inside while Ink is on. */
@Composable
internal fun InkPaperHere(isOn: Boolean, content: @Composable () -> Unit) {
    val colors = LocalPilgrimColors.current
    val paper = inkPaper()
    // Always the same branch, or the page would be built anew when the switch on it is turned.
    CompositionLocalProvider(
        LocalPilgrimColors provides if (isOn) colors.copy(parchment = InkColors.paper(paper), parchmentSecondary = InkColors.card(paper)) else colors,
        content = content,
    )
}

/** Small views of Path: today's mountains for the top of the page, and one on each paper to choose a theme by. */
internal class InkViews(private val studio: EmakiStudio) {
    data class State(val images: Map<InkPaper, Bitmap> = emptyMap(), val today: InkToday? = null)

    private val mutable = MutableStateFlow(State())
    val state: StateFlow<State> = mutable.asStateFlow()
    private var painted: Pair<Int, Instant>? = null

    /** The one that fills the page first. */
    suspend fun paint(paper: InkPaper, now: Instant = Instant.now()) {
        try {
            val roll = studio.open(now)
            // Coming back from a page behind Settings is no reason to paint it all again.
            painted?.let { (edition, at) ->
                val isFresh = Duration.between(at, now).abs() < FRESH
                if (edition == roll.edition && isFresh && mutable.value.images.size == InkPaper.entries.size) return
            }
            val today = withContext(Dispatchers.Default) {
                val land = InkLand.of(roll.book, 1.0, roll.shared, roll.colors)
                InkToday.of(roll, land.takeIf { it.places.isNotEmpty() }, paper, WalkMode.Wander, ROOM, now)
            }
            mutable.update { it.copy(today = today) }
            for (each in listOf(paper) + (InkPaper.entries - paper)) {
                val image = studio.image(today.copy(paper = each), window = 0) ?: return
                mutable.update { it.copy(images = it.images + (each to image)) }
            }
            painted = roll.edition to now
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Ink", "Could not paint the top of Settings", e)
        }
    }

    /** They are large, and nobody sees them for as long as a walk takes. */
    fun forget() {
        painted = null
        mutable.value = State()
    }

    companion object {
        private val FRESH: Duration = Duration.ofMinutes(10)

        /** The land lies high here, because words come soon after it. */
        val ROOM = InkToday.Room(stand = 1000.0, foot = 1500.0, clock = 90.0)
    }
}

@HiltViewModel
internal class InkViewsViewModel @Inject constructor(studio: EmakiStudio) : ViewModel() {
    val views = InkViews(studio)
    private var going: Job? = null

    fun keep() {
        going?.cancel()
    }

    /** Settings is gone from the screen, and may be back in a moment. */
    fun letGo() {
        going?.cancel()
        going = viewModelScope.launch {
            delay(60_000)
            views.forget()
        }
    }
}

/** How high the picture at the top is, and where the words may begin, in widths of the page. */
internal const val INK_TOP_HEIGHT = 0.84f
internal const val INK_TOP_WORDS = 0.66f

/** Today's mountains and sky, fading into the paper. */
@Composable
internal fun InkSettingsTop(state: InkViews.State, paper: InkPaper, modifier: Modifier = Modifier) {
    Crossfade(paper.takeIf { it in state.images }, modifier.fillMaxWidth().aspectRatio(1 / INK_TOP_HEIGHT), label = "today") { shown ->
        val picture = shown?.let(state.images::get)
        val image = remember(picture) { picture?.asImageBitmap() }
        Canvas(Modifier.fillMaxSize()) {
            if (image == null) return@Canvas
            drawIntoCanvas { it.saveLayer(Rect(Offset.Zero, size), Paint()) }
            drawImage(image, dstSize = IntSize(size.width.roundToInt(), (size.width * 1.5f).roundToInt()))
            drawRect(Brush.verticalGradient(0.5f to Color.Black, 0.94f to Color.Transparent), blendMode = BlendMode.DstIn)
            drawIntoCanvas { it.restore() }
        }
    }
}

/** The themes, chosen by how they look. */
@Composable
internal fun InkThemes(state: InkViews.State, mode: AppearanceMode, onChoose: (AppearanceMode) -> Unit) {
    val images = remember(state.images) { state.images.mapValues { it.value.asImageBitmap() } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.settings_appearance_label), style = pilgrimType.body, color = pilgrimColors.ink)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (each in AppearanceMode.entries) {
                val isChosen = each == mode
                Column(
                    Modifier.weight(1f).selectable(isChosen, remember { MutableInteractionSource() }, indication = null, role = Role.RadioButton) { onChoose(each) }
                        .testTag("ink_theme_${each.name.lowercase()}"),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val shape = RoundedCornerShape(10.dp)
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(0.66f).clip(shape).background(InkColors.paper(InkPaper.LIGHT))
                            .then(if (isChosen) Modifier.border(2.5.dp, pilgrimColors.stone, shape) else Modifier),
                    ) {
                        Canvas(Modifier.fillMaxSize()) {
                            when (each) {
                                AppearanceMode.Light -> drawView(images, InkPaper.LIGHT)
                                AppearanceMode.Dark -> drawView(images, InkPaper.DARK)
                                AppearanceMode.Constellation -> drawView(images, InkPaper.CONSTELLATION)
                                // Half of each, because the phone decides.
                                AppearanceMode.System -> {
                                    drawView(images, InkPaper.LIGHT)
                                    clipRect(left = size.width / 2) { drawView(images, InkPaper.DARK) }
                                }
                            }
                        }
                    }
                    Text(
                        stringResource(
                            when (each) {
                                AppearanceMode.System -> R.string.settings_appearance_auto
                                AppearanceMode.Light -> R.string.settings_appearance_light
                                AppearanceMode.Dark -> R.string.settings_appearance_dark
                                AppearanceMode.Constellation -> R.string.settings_appearance_constellation
                            },
                        ),
                        style = pilgrimType.caption, color = if (isChosen) pilgrimColors.ink else pilgrimColors.fog, maxLines = 1,
                        autoSize = TextAutoSize.StepBased(8.sp, pilgrimType.caption.fontSize, 0.5.sp),
                    )
                }
            }
        }
    }
}

/** Mountains, trail and moon, and not the empty land below. */
private fun DrawScope.drawView(images: Map<InkPaper, ImageBitmap>, paper: InkPaper) {
    drawRect(InkColors.paper(paper))
    val image = images[paper] ?: return
    val width = size.height / 1.05f
    drawImage(
        image, dstOffset = IntOffset(((size.width - width) * 0.62f).roundToInt(), (-width * 0.06f).roundToInt()),
        dstSize = IntSize(width.roundToInt(), (width * 1.5f).roundToInt()), filterQuality = FilterQuality.High,
    )
}
