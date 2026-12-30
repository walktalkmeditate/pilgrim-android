// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.walktalkmeditate.pilgrim.core.ink.InkEcho
import org.walktalkmeditate.pilgrim.core.ink.InkGreeting
import org.walktalkmeditate.pilgrim.core.ink.InkLand
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.core.ink.InkPassing
import org.walktalkmeditate.pilgrim.core.ink.InkStroll
import org.walktalkmeditate.pilgrim.core.ink.InkWay
import org.walktalkmeditate.pilgrim.core.ink.next
import org.walktalkmeditate.pilgrim.core.ink.others
import org.walktalkmeditate.pilgrim.core.ink.water

/** What the walker walks on, as it is now. */
internal class InkGround(val land: InkLand, val way: InkWay, val ride: InkRide, val unit: Float) {
    private val top get() = way.room.foot + way.room.clock + land.height
    val isInJournal: Boolean get() = ride.position >= way.journal * 0.9

    /** From the top of Path, and how high on the land that is. */
    fun down(up: Double): Double = top - up
    fun up(down: Double): Double = top - down

    /** How high on the land the walker stands. */
    val walker: Double get() = up(way.walker(ride.position))
}

/** Something that is written on the land for a while. [x] is null for the middle of the page. */
internal class InkNote(val text: String, val foot: Double, val x: Double? = null)

/**
 * Holding the walker and holding a lake, and where the land goes then. Nothing
 * runs while nothing happens.
 *
 * Ported from `Pilgrim/Scenes/Ink/InkStroller.swift`.
 *
 * @param isSeen whether somebody looks at the land, and nothing lies over it.
 */
@Stable
internal class InkStroller(
    private val scope: CoroutineScope,
    private val steps: InkSteps,
    val answers: InkAnswers,
    private val voice: InkQuietVoice,
    private val isStill: Boolean,
    private val isSeen: () -> Boolean,
    private val alone: String,
    private val silence: InkSilence? = null,
    private val onTap: () -> Unit,
) {
    var ground: InkGround? = null

    /** Nobody is held and nobody sets off in the dark. */
    var isDusk: () -> Boolean = { false }

    /** What was said on a walk, and what of it may be heard now. */
    var passing: suspend (uuid: String) -> InkPassing? = { null }
    var file: (path: String) -> java.io.File = { java.io.File(it) }
    var onStrolled: () -> Unit = {}
    var onDrop: (number: Int) -> Unit = {}

    /** Somebody is being heard. */
    val isSpeaking: Boolean get() = voice.isPlaying

    var isStrolling by mutableStateOf(false)
        private set
    var said by mutableStateOf<InkNote?>(null)
        private set
    var hint by mutableStateOf<InkNote?>(null)

    /** The touch that stopped them is not meant for a walk. */
    var isSwallowing = false
    private var holding: Job? = null
    private var going: Job? = null
    private var greeting = InkGreeting()

    /** What a finger at [at] would hold, null for nothing. */
    fun target(at: Offset, finger: Float): Held? {
        val ground = ground ?: return null
        if (isStrolling || isDusk() || !ground.isInJournal) return null
        if (walkerBox(ground)?.contains(at) == true) return Held.Walker
        val unit = ground.unit
        return ground.land.water((at.x / unit).toDouble(), ground.up(ground.ride.position + at.y / unit), (finger / unit).toDouble())?.let(Held::Water)
    }

    /** In pixels on the screen, from the staff to the hat. */
    fun walkerBox(ground: InkGround? = this.ground): androidx.compose.ui.geometry.Rect? {
        val here = ground ?: return null
        val position = here.ride.position
        val feet = here.way.walker(position)
        val high = (here.way.walkerHeight(position) * here.unit).toFloat()
        val middle = (here.land.trail(here.up(feet)) * here.unit).toFloat()
        val foot = ((feet - position) * here.unit).toFloat()
        return androidx.compose.ui.geometry.Rect(middle - high * 0.6f, foot - high * 1.25f, middle + high * 0.6f, foot + high * 0.1f)
    }

    sealed interface Held {
        data object Walker : Held
        data class Water(val place: InkLand.Place) : Held

        val patience: Long get() = if (this is Walker) InkGreeting.PATIENCE else InkEcho.PATIENCE
    }

    // Holding

    fun hold(what: Held) {
        hint = null
        holding?.cancel()
        steps.isHeld = what is Held.Walker
        holding = scope.launch {
            when (what) {
                Held.Walker -> greet()
                is Held.Water -> listen(what.place)
            }
        }
    }

    /** [isMeant] is false when something else took the finger away. */
    fun letGo(what: Held, isMeant: Boolean) {
        holding?.cancel()
        hint = null
        when {
            what is Held.Water -> if (isMeant) ground?.land?.next(what.place)?.let(::goTo)
            isMeant && greeting.isUnderstood -> begin()
            else -> holding = scope.launch { hatBack() }
        }
    }

    private suspend fun frames(step: (seconds: Double) -> Boolean) {
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val seconds = ((now - last) / 1e9).coerceIn(0.0, 0.1)
            last = now
            if (!step(seconds)) return
        }
    }

    // Whoever sits gets up first.
    private suspend fun greet() = frames { seconds ->
        if (greeting.amount == 0.0 && !steps.rise(seconds)) return@frames true
        if (greeting.pass(if (isStill) 1.0 else seconds, isHeld = true)) onTap()
        steps.greet(greeting.picture)
        true
    }

    private suspend fun hatBack() {
        frames { seconds ->
            greeting.pass(seconds, isHeld = false)
            steps.greet(greeting.picture)
            greeting.amount > 0
        }
        steps.isHeld = false
    }

    // The same water

    private suspend fun listen(place: InkLand.Place) {
        val ground = ground ?: return
        val others = ground.land.others(place)
        val echo = InkEcho(others.size)
        onTap()
        answers.dot(1 - place.up / max(1.0, ground.land.height), isFirst = true)
        onDrop(0)
        if (others.isEmpty()) hint = InkNote(alone, ground.down(place.up + place.half + 16), place.x)
        frames { seconds ->
            val (hasRing, answering) = echo.pass(seconds)
            if (hasRing) ring(place)
            for (index in answering) {
                ring(others[index])
                answers.dot(1 - others[index].up / max(1.0, ground.land.height), isFirst = false)
            }
            if (!answering.isEmpty()) onDrop(answering.last + 1)
            isSeen()
        }
    }

    private fun ring(place: InkLand.Place) {
        val ground = ground ?: return
        answers.ring(place.x, ground.down(place.up), place.width, max(place.half, place.width * 0.18) * 1.7)
    }

    /** Near water is glided to, and far away the land changes behind mist. */
    fun goTo(place: InkLand.Place, then: () -> Unit = {}) {
        val ground = ground ?: return
        stop()
        going = scope.launch {
            ground.ride.goTo(ground.way.position(ground.down(place.up)))
            ring(place)
            onDrop(3)
            then()
        }
    }

    /** The land goes to a walk, and nothing else happens there. */
    fun glide(place: InkLand.Place) {
        val ground = ground ?: return
        stop()
        going = scope.launch { go(ground, place) }
    }

    private suspend fun go(ground: InkGround, place: InkLand.Place) {
        ground.ride.goTo(ground.way.position(ground.down(place.up)))
        gone = place to ground.ride.position
    }

    // Walking

    /** The one held last, and where the land lay for it. Near the house the walker is already further on than the land. */
    private var gone: Pair<InkLand.Place, Double>? = null

    /** How high somebody is on the land. It is the place they went to for as long as the land still lies there. */
    fun looking(ground: InkGround): Double =
        gone?.takeIf { (_, position) -> abs(position - ground.ride.position) < 30 }?.first?.up ?: ground.up(ground.way.looked(ground.ride.position))

    fun begin() {
        val ground = ground ?: return
        if (isStrolling || isDusk() || !ground.isInJournal) return
        stop()
        onStrolled()
        greeting = InkGreeting()
        steps.greet(0)
        isStrolling = true
        going = scope.launch {
            try {
                if (isStill) hop() else ground.ride.stroll { seconds -> step(seconds) }
            } finally {
                withContext(NonCancellable) { end() }
            }
        }
    }

    fun stop() {
        holding?.cancel()
        going?.cancel()
        steps.isHeld = false
        hint = null
        if (greeting.amount > 0) {
            greeting = InkGreeting()
            steps.greet(0)
        }
        end()
    }

    private fun end() {
        if (!isStrolling) return
        isStrolling = false
        hearing = null
        asking?.cancel()
        hush()
        said = null
    }

    private fun hush() {
        voice.stop()
        silence?.back(this)
    }

    private var stroll = InkStroll()
    private var passed: String? = null
    private var hearing: InkPassing? = null
    private var heard = 0.0
    private var asking: Job? = null
    private var looked = 0.0

    /** How far the land goes on, or null at the end. */
    private fun step(seconds: Double): Double? {
        val ground = ground ?: return null
        if (seconds == 0.0) {
            stroll = InkStroll()
            passed = null
            looked = 0.0
            return 0.0
        }
        if (stroll.isOver || !isSeen()) return null
        // The phone is asked now and then, and not with every picture.
        looked += seconds
        if (looked > 0.4) {
            looked = 0.0
            if (silence?.isOnCall == true) return null
            if (voice.isPlaying && silence?.isAllowed == false) hush()
        }
        if (voice.isPlaying && silence?.isTaken == true) hush()
        listen(ground, if (isStill) looking(ground) else ground.walker, seconds)
        return stroll.step(seconds, isListening = hearing != null)
    }

    private fun listen(ground: InkGround, up: Double, seconds: Double) {
        hearing?.let { now ->
            heard += seconds
            voice.loudness(min(heard / 0.6, (now.seconds - heard) / InkPassing.FADE).toFloat())
            if (heard > now.seconds - InkPassing.FADE) said = null
            if (heard >= now.seconds) {
                hush()
                hearing = null
            }
            return
        }
        val place = InkStroll.said(up, ground.land)?.takeIf { it.walk.id != passed } ?: return
        passed = place.walk.id
        asking?.cancel()
        asking = scope.launch {
            val what = passing(place.walk.id) ?: return@launch
            if (!isStrolling) return@launch
            heard = 0.0
            hearing = what
            what.path?.let { if (silence?.take(this@InkStroller) != false) voice.say(file(it)) }
            what.words?.let { said = InkNote(it, ground.down(place.up + max(place.half, 60.0) + 46)) }
        }
    }

    /** Where nothing may glide, the land goes from walk to walk behind a little mist. */
    private suspend fun hop() {
        step(0.0)
        var since = 0.0
        while (true) {
            var isDone = false
            frames { seconds ->
                since += seconds
                isDone = step(max(seconds, 1e-6)) == null
                !isDone && (hearing != null || since < InkStroll.STAY)
            }
            val ground = ground
            if (isDone || ground == null) return
            go(ground, InkStroll.older(looking(ground), ground.land) ?: return)
            since = 0.0
        }
    }
}

/** Holding something on the land, and stopping the walker with a touch. */
internal fun Modifier.held(stroller: InkStroller) = pointerInput(stroller) {
    val finger = 24.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (stroller.isStrolling) {
            stroller.stop()
            stroller.isSwallowing = true
            try {
                do { val event = awaitPointerEvent(PointerEventPass.Final) } while (event.changes.any { it.pressed })
            } finally {
                stroller.isSwallowing = false
            }
            return@awaitEachGesture
        }
        val target = stroller.target(down.position, finger) ?: return@awaitEachGesture
        val isGone = withTimeoutOrNull(target.patience) {
            var gone = Offset.Zero
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                gone += event.changes.firstOrNull { it.id == down.id }?.positionChange() ?: return@withTimeoutOrNull true
                if (event.changes.size > 1 || event.changes.none { it.pressed } || gone.getDistance() > viewConfiguration.touchSlop) return@withTimeoutOrNull true
            }
            @Suppress("UNREACHABLE_CODE") true
        }
        if (isGone != null) return@awaitEachGesture
        stroller.hold(target)
        var isMeant = false
        try {
            // From now on the finger means nothing else.
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                // Whoever slides away has thought better of it.
                if (event.changes.any { (it.position - down.position).getDistance() > 30.dp.toPx() }) {
                    do { val rest = awaitPointerEvent(PointerEventPass.Initial).also { all -> all.changes.forEach { it.consume() } } } while (rest.changes.any { it.pressed })
                    break
                }
                // A gesture of the system ends with a finger that somebody else has already used.
                val isTaken = event.changes.any { it.isConsumed }
                event.changes.forEach { it.consume() }
                if (event.changes.any { it.pressed }) continue
                isMeant = !isTaken
                break
            }
        } finally {
            stroller.letGo(target, isMeant)
        }
    }
}

/** What is said on the way, what can be found out, and the walker for whoever cannot see them. */
@Composable
internal fun InkStrollerWords(stroller: InkStroller, paper: InkPaper, unit: Float, spoken: TextStyle, whispered: TextStyle, walkerWords: Pair<String, String>?) {
    val position = { stroller.ground?.ride?.position ?: 0.0 }
    Box(Modifier.fillMaxSize()) {
        Note(stroller.said, spoken, paper, unit, position)
        Note(stroller.hint, whispered, paper, unit, position)
        if (walkerWords != null) {
            val box = stroller.walkerBox()
            if (box != null) {
                val (name, action) = walkerWords
                Box(
                    Modifier.offset { stroller.walkerBox()?.let { IntOffset(it.left.roundToInt(), it.top.roundToInt()) } ?: IntOffset.Zero }
                        .size(48.dp, 60.dp).testTag("ink_walker").semantics {
                            contentDescription = name
                            role = Role.Button
                            onClick(action) {
                                if (stroller.isStrolling) stroller.stop() else stroller.begin()
                                true
                            }
                        },
                )
            }
        }
    }
}

@Composable
private fun Note(note: InkNote?, style: TextStyle, paper: InkPaper, unit: Float, position: () -> Double) {
    // It fades with its words still on it.
    var shown by remember { mutableStateOf(note) }
    if (note != null && note !== shown) shown = note
    val alpha by animateFloatAsState(if (note == null) 0f else 1f, tween(700), label = "note")
    val now = shown ?: return
    val at by rememberUpdatedState(position)
    val wide: Dp = with(androidx.compose.ui.platform.LocalDensity.current) { (1000 * unit * (if (now.x == null) 0.78f else 0.36f)).toDp() }
    Text(
        now.text,
        Modifier.graphicsLayer { this.alpha = alpha }.layout { measurable, constraints ->
            val placeable = measurable.measure(constraints.copy(minHeight = 0, minWidth = 0))
            layout(placeable.width, placeable.height) {
                val page = 1000 * unit
                val left = ((now.x ?: 500.0) * unit - placeable.width / 2).toFloat().coerceIn(8.dp.toPx(), max(8.dp.toPx(), page - placeable.width - 8.dp.toPx()))
                placeable.place(left.roundToInt(), ((now.foot - at()) * unit).roundToInt() - placeable.height)
            }
        }.width(wide),
        // On any part of the painting it can be read.
        style = style.copy(shadow = Shadow(InkColors.paper(paper), blurRadius = 14f)), color = InkColors.ink(paper), textAlign = TextAlign.Center,
    )
}
