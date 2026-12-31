// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.wallpaper

import android.app.WallpaperColors
import android.graphics.Canvas
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.walktalkmeditate.pilgrim.core.ink.InkHomeMoment
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.core.ink.InkWallFigures
import org.walktalkmeditate.pilgrim.core.ink.InkWallKeeper
import org.walktalkmeditate.pilgrim.core.ink.InkWallMoment
import org.walktalkmeditate.pilgrim.core.ink.InkWallMotion
import org.walktalkmeditate.pilgrim.core.ink.InkWallPage
import org.walktalkmeditate.pilgrim.core.ink.InkWallPainting
import org.walktalkmeditate.pilgrim.core.ink.InkWallPicture

/**
 * One surface of the wallpaper, without anything of Android's service: hears
 * what happens, decides what is painted and when a frame is drawn. Call it
 * from the main thread.
 *
 * Nothing goes on while it is hidden. Seen, it draws until all has come to
 * rest, and then waits for a touch or for the next light.
 *
 * @param clock in seconds.
 * @param rest waits that many milliseconds, once everything is as the hour wants it.
 */
internal class InkWallScreen(
    private val keeper: InkWallKeeper,
    private val sources: Sources,
    private val scope: CoroutineScope,
    private val glass: Glass,
    private val clock: () -> Double,
    private val now: () -> Instant = Instant::now,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val rest: suspend (Long) -> Unit = { delay(it) },
) {
    /**
     * @property papers the theme's, by day or with the phone in the dark.
     * @property walking when the walk began that is on now.
     * @property walks another value after each change to them.
     */
    class Sources(val papers: Flow<InkPaper>, val walking: Flow<Instant?>, val walks: Flow<Any?>)

    /** What is drawn on. */
    interface Glass {
        /** Draws at once. Does nothing without a surface. */
        fun draw(picture: (Canvas) -> Unit)

        /** Has [frame] called once, on a frame that begins no sooner than after [millis]. */
        fun ask(millis: Long)

        /** Whatever was asked for is no longer wanted. */
        fun rest()
        fun colorsChanged()
    }

    private val motion = InkWallMotion()
    private val pages = MutableStateFlow<InkWallPage?>(null)
    private var paper = InkPaper.LIGHT
    private var shown: InkWallPicture? = null
    private var before: InkWallPicture? = null

    /** What moves over each of the two. */
    private var air: InkWallAir? = null
    private var airBefore: InkWallAir? = null
    private var figures: InkWallFigures? = null
    private var figuresFor: Pair<InkPaper, Boolean>? = null
    private var day: InkHomeMoment? = null

    /** The moon lay on the lake of the painting [before]. */
    private var wasMoonOnWater = false
    private var walkingSince: Instant? = null

    /** Where the walker comes from, and where the hour puts them. */
    private var from = 0.0
    private var feet = 0.0

    /** Which page of the home screen is in front. */
    private var valley = 0.5
    private var isPlugged = false
    private var isPreview = false
    private var isAsked = false
    private var work: Job? = null
    var isVisible = false
        private set

    /** The phone is locked, as far as anybody has heard. */
    val isWaiting: Boolean get() = isVisible && motion.isWaiting
    var colors: WallpaperColors? = null
        private set

    init {
        // Hidden or not. The route of a walk that is gone must not stay in memory until somebody looks again.
        scope.launch {
            keeper.forgotten.collect {
                if (shown?.let { keeper.isForgotten(it.painting) } != true) return@collect
                drop()
                redraw()
            }
        }
    }

    // What happens

    fun resize(wide: Int, high: Int) {
        if (wide <= 0 || high <= 0) return
        val page = InkWallPage(wide, high)
        val old = pages.value
        if (page == old) return
        // On another page the painting is another. On the same it only lies elsewhere on the screen.
        val painting = shown?.painting?.takeIf { old?.room == page.room }
        passBefore()
        take(page, painting)
        pages.value = page
        redraw()
    }

    fun show(isLocked: Boolean, hasSlept: Boolean, behind: InkWallMotion.Behind, isStill: Boolean, isPlugged: Boolean, isPreview: Boolean = false) {
        if (isVisible) return
        isVisible = true
        // A walk may be gone by now, and the first frame must not show it.
        shown?.let { if (keeper.isForgotten(it.painting)) drop() }
        motion.isStill = isStill
        motion.show(clock(), isLocked, hasSlept, behind, isPreview)
        this.isPlugged = isPlugged
        this.isPreview = isPreview
        look(isFirst = true)
        frame()
        work = scope.launch { follow() }
    }

    /** Behind an app, or the screen is off. */
    fun hide() {
        if (!isVisible) return
        isVisible = false
        work?.cancel()
        work = null
        isAsked = false
        glass.rest()
        motion.hide()
        passBefore()
    }

    fun unlock() = act { motion.unlock(it) }
    fun lock() = act { motion.lock() }
    fun move(behind: InkWallMotion.Behind) = act { motion.move(behind) }
    fun still(isStill: Boolean) = act { motion.isStill = isStill }

    fun plug(isPlugged: Boolean) = act {
        this.isPlugged = isPlugged
        light(it)
    }

    /** The home screen is on its way from one page to the next. */
    fun offset(at: Float) {
        val next = if (at.isFinite()) at.toDouble().coerceIn(0.0, 1.0) else 0.5
        if (next == valley) return
        valley = next
        if (!motion.isStill) redraw()
    }

    fun touch(x: Float, y: Float) = act { time ->
        val page = pages.value ?: return@act
        val picture = shown ?: return@act
        val place = page.at(x.toDouble(), y.toDouble(), page.top(motion.down(time)), valley(), picture.painting.today.horizon)
        picture.water?.touched(place.x, place.y)?.let { motion.touch(it, time) }
    }

    /** Nothing is left of it. */
    fun close() {
        hide()
        drop()
        figures = null
    }

    private fun act(change: (Double) -> Unit) {
        change(clock())
        redraw()
    }

    // Frames

    /** The surface asks for it, or the frame that was asked for has come. */
    fun frame() {
        isAsked = false
        if (!isVisible) return
        val time = clock()
        val page = pages.value ?: return
        if (motion.shown(time) >= 1) passBefore()
        val picture = shown
        glass.draw { canvas ->
            canvas.drawColor(InkWallPicture.paper(paper))
            if (picture != null) {
                val moment = moment(page, time)
                before?.drawLand(canvas, moment, 1.0, figures?.reflection?.takeIf { wasMoonOnWater })
                picture.drawLand(canvas, moment, moment.shown, figures?.reflection?.takeIf { day?.isMoonOnWater == true })
                picture.drawLife(canvas, moment, figures)
                if (moment.air > 0) drawAir(canvas, page, moment)
            }
        }
        if (motion.isMoving(time)) ask(if (motion.isRiding(time)) 0 else SLOW)
    }

    /** Above everything else. By another light another air comes with the painting it belongs to. */
    private fun drawAir(canvas: Canvas, page: InkWallPage, moment: InkWallMoment) {
        val isSame = air === airBefore
        if (!isSame) airBefore?.draw(canvas, page, moment, moment.air * (1 - moment.shown))
        air?.draw(canvas, page, moment, moment.air * (if (isSame) 1.0 else moment.shown))
    }

    private fun moment(page: InkWallPage, time: Double): InkWallMoment {
        val day = day
        return InkWallMoment(
            top = page.top(motion.down(time)), page = valley(), shown = motion.shown(time), walker = day?.walker ?: InkHomeMoment.Walker.Away, hasLantern = day?.lantern != null,
            feet = from + (feet - from) * motion.steps(time), picture = motion.picture(time), lit = motion.lit(time), ring = motion.ring(time), unrest = motion.unrest(time), time = time,
            air = motion.air(time),
        )
    }

    private fun valley() = if (motion.isStill) 0.5 else valley

    private fun redraw() = ask(0)

    private fun ask(millis: Long) {
        if (!isVisible || isAsked) return
        isAsked = true
        glass.ask(millis)
    }

    // The hour

    /** Where the walker is by now, and whether anything floats or is lit. With [isFirst] nobody has seen them yet. */
    private fun look(isFirst: Boolean = false) {
        val picture = shown ?: return
        val time = clock()
        val before = day
        val day = picture.painting.land.moment(now(), walkingSince, zone())
        this.day = day
        val part = (day.walker as? InkHomeMoment.Walker.Walking)?.part
        motion.isLively = part != null || day.lantern != null
        light(time)
        val next = part?.let(picture.places::feet) ?: return
        val hasMoved = next != feet
        if (isFirst || motion.isWaiting || before?.walker !is InkHomeMoment.Walker.Walking) {
            from = next - picture.places.steps(next)
        } else if (hasMoved && !motion.isBusy(time)) {
            // The hour has changed before somebody's eyes.
            from = feet
            motion.step(time)
        }
        feet = next
    }

    private fun light(time: Double) = motion.light(isPlugged && day?.walker == InkHomeMoment.Walker.Sitting, time)

    /** For as long as it can be seen. */
    private suspend fun follow(): Unit = coroutineScope {
        launch {
            sources.walking.distinctUntilChanged().collect {
                if (it == walkingSince) return@collect
                walkingSince = it
                look()
                redraw()
            }
        }
        pages.collectLatest { page ->
            if (page == null) return@collectLatest
            if (shown == null) keeper.kept(page)?.let { show(page, it) }
            combine(sources.papers.distinctUntilChanged(), sources.walks.distinctUntilChanged(), keeper.forgotten, ::Triple).collectLatest { (paper, walks) ->
                paint(page, paper, walks)
            }
        }
    }

    private suspend fun paint(page: InkWallPage, paper: InkPaper, walks: Any?): Unit = coroutineScope {
        if (shown?.let { keeper.isForgotten(it.painting) } == true) drop()
        if (shown == null) {
            this@InkWallScreen.paper = paper
            redraw()
        }
        while (true) {
            // A walk may be on, and then the walker's pictures can be there long before another painting.
            val going = launch { shown?.let { takeFigures(it) } }
            keeper.painting(page, paper, walks, shown?.painting)?.let { show(page, it) }
            going.join()
            shown?.let { takeFigures(it) }
            look()
            redraw()
            val land = shown?.painting?.land
            val at = now()
            rest(if (land == null) HOUR else Duration.between(at, land.next(at, zone())).toMillis().coerceAtLeast(1000))
        }
    }

    private suspend fun takeFigures(picture: InkWallPicture) {
        val today = picture.painting.today
        val wanted = today.paper to (today.night > 0.5)
        if (wanted == figuresFor && figures != null) return
        val taken = keeper.figures(wanted.first, wanted.second) ?: return
        // On its way another painting may have come.
        if (shown !== picture) return
        figures = taken
        figuresFor = wanted
        redraw()
    }

    private suspend fun show(page: InkWallPage, painting: InkWallPainting) {
        val last = shown
        val isSame = last?.painting?.image === painting.image
        val colors = if (isSame) colors else withContext(Dispatchers.Default) { WallpaperColors.fromBitmap(InkWallPicture.small(page, painting.image)) }
        if (pages.value != page) return
        if (!isSame) {
            if (!motion.isStill) {
                before = last
                wasMoonOnWater = day?.isMoonOnWater == true
                airBefore = air
            }
            motion.come(clock(), isFirst = last == null)
        }
        take(page, painting)
        paper = painting.today.paper
        // Whoever is choosing it has looked at bare paper until now.
        if (last == null && isPreview) motion.show(clock(), isLocked = false, hasSlept = true, InkWallMotion.Behind.BOTH, isPreview = true)
        look(isFirst = last == null)
        redraw()
        if (!isSame) {
            this.colors = colors
            glass.colorsChanged()
        }
    }

    private fun take(page: InkWallPage, painting: InkWallPainting?) {
        shown = painting?.let { InkWallPicture(page, it) }
        air = painting?.let { InkWallAir.of(it.today, page.unit, air) }
        motion.hasAir = air != null
    }

    private fun passBefore() {
        before = null
        airBefore = null
    }

    private fun drop() {
        shown = null
        air = null
        motion.hasAir = false
        passBefore()
        colors = null
        day = null
    }

    private companion object {
        /** Thirty frames a second for everything but the way down, on a screen that begins one every 8 or 16 milliseconds. */
        const val SLOW = 28L
        const val HOUR = 3_600_000L
    }
}
