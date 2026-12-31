// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPoint
import org.walktalkmeditate.pilgrim.core.ink.InkAir
import org.walktalkmeditate.pilgrim.core.ink.InkFilm
import org.walktalkmeditate.pilgrim.core.ink.InkGlint
import org.walktalkmeditate.pilgrim.core.ink.InkLand
import org.walktalkmeditate.pilgrim.core.ink.InkPage
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.core.ink.InkToday
import org.walktalkmeditate.pilgrim.core.ink.InkTrace

// Everything that moves on the land by itself: the air, light on the water, lanterns and footprints.
// Ported from `Pilgrim/Scenes/Ink/InkLifeView.swift` and the controller's `live()`.

/** Whether the phone is saving its battery. */
@Composable
internal fun isSavingPower(): State<Boolean> {
    val context = LocalContext.current
    return produceState(false, context) {
        val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        value = power?.isPowerSaveMode == true
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                value = power?.isPowerSaveMode == true
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        awaitDispose { context.unregisterReceiver(receiver) }
    }
}

/**
 * The clock of everything that moves by itself, about 20 times a second and
 * only while somebody looks. The painting is complete without it.
 */
@Stable
internal class InkBeat(private val now: () -> Long = System::nanoTime) {
    /** In seconds. Whatever reads this in a drawing is drawn again with every beat. */
    var time by mutableDoubleStateOf(0.0)
        private set

    /** Goes to nothing before the clock stops, so that nobody sees the air stand still. */
    var strength by mutableDoubleStateOf(0.0)
        private set
    private var lastTouch by mutableLongStateOf(now())

    fun touch() {
        lastTouch = now()
    }

    /** Beats until the phone was put down, and again after a touch. [onBeat] gets the seconds since the last. */
    suspend fun run(isWanted: () -> Boolean, onBeat: (Double) -> Unit) {
        while (true) {
            snapshotFlow { lastTouch }.first { isWanted() && isFresh() }
            beat(isWanted, onBeat)
        }
    }

    private fun isFresh() = (now() - lastTouch) / 1e9 < PATIENCE

    private suspend fun beat(isWanted: () -> Boolean, onBeat: (Double) -> Unit) {
        var last = now()
        while (true) {
            val at = now()
            val seconds = ((at - last) / 1e9).coerceIn(0.0, 0.2)
            last = at
            val isAwake = isWanted() && isFresh()
            strength = (strength + seconds * (if (isAwake) 1.0 else -1.2)).coerceIn(0.0, 1.0)
            if (!isAwake && strength == 0.0) return
            time = at / 1e9
            onBeat(seconds)
            delay(50)
        }
    }

    companion object {
        /** Somebody may have put the phone down with the land on it. */
        const val PATIENCE = 60.0
    }
}

/** What on the land can shine, worked out once for a land. Heights count from the top of Path, on a page 1000 wide. */
internal class InkShining(val waters: List<Water>, val lanterns: List<Lantern>) {
    class Water(val spots: List<EmakiPoint>, val y: Double, val width: Double, val seed: Int)
    class Lantern(val x: Double, val y: Double, val radius: Double)

    companion object {
        val NONE = InkShining(emptyList(), emptyList())

        fun of(land: InkLand?, landTop: Double): InkShining {
            if (land == null) return NONE
            fun down(up: Double) = landTop + land.height - up
            return InkShining(
                land.waters().map { water ->
                    val y = down(water.up)
                    Water(InkGlint.spots(water.walk, water.x, y, water.width, water.tilt), y, water.width, water.up.toInt())
                },
                land.lanterns().map { Lantern(it.x, down(it.up), it.radius) } +
                    // At the turn of the year somebody has lit the window. Behind the door are the years, and their films.
                    listOfNotNull(land.door?.takeIf { InkFilm.isSeason(LocalDate.now()) }?.let { Lantern(it.x + 47, down(it.up + 39), 30.0) }),
            )
        }

        fun of(today: InkToday?): InkShining {
            if (today == null) return NONE
            val water = today.water?.let {
                Water(InkGlint.spots(it, InkToday.WATER_X, today.waterY, InkToday.WATER_WIDTH, today.waterTilt), today.waterY, InkToday.WATER_WIDTH, 1)
            }
            val lanterns = today.marks.zip(InkToday.SPOTS).filter { (mark, _) -> mark.trace.kind == InkTrace.Kind.LANTERN }.map { (mark, spot) ->
                val light = InkPage.Mark(spot.x, 0.0, spot.height, mark.trace, 0.0, 0).light
                Lantern(light.x, today.room.stand + spot.down - light.up, light.radius)
            }
            return InkShining(listOfNotNull(water), lanterns)
        }
    }
}

/** Steps in the snow. More snow falls into them. */
@Stable
internal class InkPrints {
    class Print(val x: Double, val y: Double, val turn: Double, val since: Double)

    private val kept = arrayOfNulls<Print>(18)
    private var next = 0
    private var isLeft = false
    private var last = 0.0
    val all: List<Print> get() = kept.filterNotNull()

    /** The walker came by here at [time]. */
    fun pass(feet: Double, time: Double, trail: (Double) -> Double) {
        if (abs(feet - last) < 24) return
        if (abs(feet - last) < 200) {
            isLeft = !isLeft
            val slope = trail(feet + 8) - trail(feet - 8)
            kept[next] = Print(trail(feet) + (if (isLeft) -6 else 6), feet, -atan2(slope, 16.0) + (if (feet > last) PI else 0.0), time)
            next = (next + 1) % kept.size
        }
        last = feet
    }

    companion object { const val SECONDS = 5.0 }
}

@Composable
internal fun InkLife(
    beat: InkBeat,
    prints: InkPrints,
    land: InkLand?,
    today: InkToday?,
    paper: InkPaper,
    landTop: Double,
    position: () -> Double,
    unit: Float,
) {
    val below by produceState(InkShining.NONE, land, landTop) { value = withContext(Dispatchers.Default) { InkShining.of(land, landTop) } }
    val above = remember(today) { InkShining.of(today) }
    val strengths = remember { DoubleArray(InkAir.entries.size) }
    val last = remember { doubleArrayOf(0.0) }
    Canvas(Modifier.fillMaxSize()) {
        val time = beat.time
        val strength = beat.strength.toFloat()
        if (strength == 0f) return@Canvas
        val top = position()
        val height = size.height / unit.toDouble()
        val middle = top + height / 2
        val here = today?.takeIf { middle < it.end }
        val isDark = here?.isDarkInAir ?: (paper != InkPaper.LIGHT)
        val air = if (here != null) here.air else today?.let { land?.day(it.up(middle)) }?.let { InkAir.of(it, isDark) }
        val seconds = (time - last[0]).coerceIn(0.0, 0.2)
        last[0] = time
        fun x(x: Double) = (x * unit).toFloat()
        fun y(y: Double) = ((y - top) * unit).toFloat()

        for (print in prints.all) {
            val age = (time - print.since) / InkPrints.SECONDS
            if (age in 0.0..1.0) drawPrint(Offset(x(print.x), y(print.y)), print.turn, unit, (if (isDark) 0.5f else 0.75f) * (1 - (age * age).toFloat()))
        }
        for (shining in listOf(above, below)) {
            for (water in shining.waters) {
                if (water.y < top - 200 || water.y > top + height + 200) continue
                for (number in 0 until InkGlint.COUNT) {
                    val glint = InkGlint.at(time, number, water.spots, water.width, water.seed)
                    val half = (glint.length * unit / 2).toFloat()
                    drawLine(
                        Color.White, Offset(x(glint.x) - half, y(glint.y)), Offset(x(glint.x) + half, y(glint.y)), 1.6.dp.toPx(), StrokeCap.Round,
                        alpha = (glint.alpha * (if (isDark) 0.4 else 0.85)).toFloat() * strength,
                    )
                }
            }
            shining.lanterns.forEachIndexed { number, lantern ->
                if (lantern.y < top - 200 || lantern.y > top + height + 200) return@forEachIndexed
                val turn = time + number * 1.7
                val flicker = 0.5 + 0.22 * sin(turn * 2.1) + 0.14 * sin(turn * 3.7 + 1) + 0.08 * sin(turn * 6.1)
                drawLight(Color(1f, 0.8f, 0.45f), Offset(x(lantern.x), y(lantern.y)), (lantern.radius * 2.5 * unit).toFloat(), flicker.toFloat() * 0.6f * strength)
            }
        }
        for (kind in InkAir.entries) {
            val now = (strengths[kind.ordinal] + seconds * (if (kind == air) 1.2 else -1.2)).coerceIn(0.0, 1.0)
            strengths[kind.ordinal] = now
            if (now == 0.0) continue
            for (index in 0 until kind.count) {
                val mote = kind.mote(index, time, top, height)
                val alpha = (mote.alpha * now).toFloat() * strength
                if (alpha > 0.01f) drawMote(kind, Offset(x(mote.x), y(mote.y)), (mote.size * unit * MOTE_POINT).toFloat(), mote.turn, isDark, alpha)
            }
        }
    }
}

private fun DrawScope.drawLight(color: Color, at: Offset, reach: Float, alpha: Float) = drawCircle(
    Brush.radialGradient(0f to color, 0.35f to color.copy(alpha = 0.4f), 1f to color.copy(alpha = 0f), center = at, radius = reach), reach, at, alpha.coerceIn(0f, 1f),
)

/** A foot and its heel. [unit] is one thousandth of the page's width. */
private fun DrawScope.drawPrint(at: Offset, turn: Double, unit: Float, alpha: Float) = withTransform({
    translate(at.x, at.y)
    rotate((turn * 180 / PI).toFloat(), Offset.Zero)
}) {
    val s = unit * 2.4f
    val color = Color(0.34f, 0.42f, 0.55f)
    drawOval(color, Offset(-1.8f * s, -4 * s), Size(3.6f * s, 5.2f * s), alpha)
    drawOval(color, Offset(-1.2f * s, 1.6f * s), Size(2.4f * s, 2.2f * s), alpha)
}

/** So many thousandths of the page's width are one of the iPhone's points. */
internal const val MOTE_POINT = 2.4

/** [size] is how many pixels stand for one of the iPhone's points. */
internal fun DrawScope.drawMote(kind: InkAir, at: Offset, size: Float, turn: Double, isDark: Boolean, alpha: Float) {
    when (kind) {
        InkAir.SNOW -> return drawLight(if (isDark) Color.White else Color(0.62f, 0.71f, 0.82f), at, 4.5f * size, alpha)
        InkAir.FIREFLIES -> return drawLight(Color(0.95f, 0.95f, 0.5f), at, 7f * size, alpha)
        else -> Unit
    }
    withTransform({
        translate(at.x, at.y)
        rotate((turn * 180 / PI).toFloat(), Offset.Zero)
        scale(size, size, Offset.Zero)
    }) {
        when (kind) {
            InkAir.PETALS -> drawOval(if (isDark) Color(0.62f, 0.4f, 0.5f) else Color(0.9f, 0.6f, 0.7f), Offset(-3f, -1.6f), Size(6f, 3.2f), alpha)
            InkAir.RAIN -> drawLine(
                if (isDark) Color(0.8f, 0.86f, 0.95f) else Color(0.3f, 0.4f, 0.48f), Offset(0f, -15f), Offset(0f, 15f), 0.7f, StrokeCap.Round, alpha = alpha,
            )
            InkAir.LEAVES -> drawPath(LEAF, if (isDark) Color(0.5f, 0.2f, 0.14f) else Color(0.77f, 0.28f, 0.16f), alpha)
            InkAir.DRAGONFLIES -> {
                drawLine(Color(0.72f, 0.27f, 0.18f), Offset(-6.5f, 0f), Offset(5.5f, 0f), 1.3f, StrokeCap.Round, alpha = alpha)
                for ((from, to) in WINGS) for (side in listOf(-1f, 1f)) {
                    drawLine(Color(0.4f, 0.47f, 0.58f), Offset(from, 0f), Offset(to, side * (if (from > 2) 5.2f else 4.4f)), 1.1f, StrokeCap.Round, alpha = alpha * 0.6f)
                }
            }
            else -> Unit
        }
    }
}

private val WINGS = listOf(2.5f to 0f, 1f to -3f)

private val LEAF = Path().apply {
    moveTo(-4.1f, 0f)
    quadraticTo(-0.5f, -3.8f, 4.1f, 0f)
    quadraticTo(-0.5f, 3.8f, -4.1f, 0f)
    close()
}

/** Runs [beat] whenever something should move. */
@Composable
internal fun InkBeating(beat: InkBeat, isWanted: Boolean, onBeat: (Double) -> Unit) {
    val wanted by rememberUpdatedState(isWanted)
    val beating by rememberUpdatedState(onBeat)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // One run for good: cut short, it would leave the air standing still on the screen.
    LaunchedEffect(beat) { beat.run({ wanted && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }) { beating(it) } }
    // Whoever comes back to the land is there, although nobody touched it yet.
    LaunchedEffect(beat, isWanted) { if (isWanted) beat.touch() }
    LifecycleResumeEffect(beat) {
        beat.touch()
        onPauseOrDispose { }
    }
}
