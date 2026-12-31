// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.walktalkmeditate.pilgrim.core.celestial.MoonCalc
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPoint
import org.walktalkmeditate.pilgrim.core.emaki.clamp
import org.walktalkmeditate.pilgrim.core.emaki.writeWhole

// Path on the home screen. The app paints the land without the moon and the walker, and the widget puts both on it by the hour, so
// that it is right for weeks without the app. Nothing in here knows the brush, or who shows the picture.
// Ported from `Pilgrim/Models/Ink/InkHome.swift`.

/**
 * Every measure is on a picture 1000 wide, downward from its top.
 *
 * @property pixels the width of the picture that is kept. Android refuses a widget with much larger ones.
 * @property hills how high the hills are, where 1 is as high as on Path.
 * @property figure how large the walker is when they are close.
 * @property trailWidth half as wide as the trail is where it leaves the picture.
 */
internal enum class InkHomeSize(
    val tall: Double, val pixels: Int, val horizon: Double, val hills: Double, val figure: Double, val moon: Moon, val lake: Lake,
    val trailWidth: Double, private val trailFrom: EmakiPoint, private val trailTo: EmakiPoint, private val bend: Double,
) {
    SMALL(
        tall = 1000.0, pixels = 560, horizon = 500.0, hills = 0.9, figure = 330.0, moon = Moon(742.0, 224.0, 74.0),
        lake = Lake(690.0, 700.0, 440.0, 0.26), trailWidth = 26.0, trailFrom = EmakiPoint(430.0, 585.0), trailTo = EmakiPoint(330.0, 1060.0), bend = 70.0,
    ),
    MEDIUM(
        tall = 467.0, pixels = 1000, horizon = 215.0, hills = 0.44, figure = 165.0, moon = Moon(742.0, 99.0, 74.0),
        lake = Lake(700.0, 318.0, 380.0, 0.17), trailWidth = 15.0, trailFrom = EmakiPoint(380.0, 262.0), trailTo = EmakiPoint(170.0, 508.0), bend = 70.0,
    ),
    LARGE(
        tall = 1047.0, pixels = 820, horizon = 480.0, hills = 0.85, figure = 235.0, moon = Moon(742.0, 204.0, 74.0),
        lake = Lake(710.0, 700.0, 400.0, 0.3), trailWidth = 20.0, trailFrom = EmakiPoint(470.0, 575.0), trailTo = EmakiPoint(420.0, 1130.0), bend = 90.0,
    );

    @Serializable
    data class Moon(val x: Double, val y: Double, val radius: Double)
    class Lake(val x: Double, val y: Double, val width: Double, val tilt: Double)
    class Place(val x: Double, val y: Double, val height: Double)

    /** In the names of files. */
    val key: String get() = name.lowercase(Locale.ROOT)

    /** The trail from where it comes into sight, at 0, to the lower edge, at 1. */
    fun trail(part: Double) = EmakiPoint(
        trailFrom.x + (trailTo.x - trailFrom.x) * part + sin(part.pow(0.6) * 5.6) * bend * part, trailFrom.y + (trailTo.y - trailFrom.y) * part,
    )

    /** How far along the trail it is down to [y]. */
    fun part(y: Double): Double = (y - trailFrom.y) / (trailTo.y - trailFrom.y)

    /** Where the walker's feet are on the trail, and how large they are there. */
    fun walker(part: Double): Place = trail(part).let { Place(it.x, it.y, figure * (0.22 + 0.78 * part.pow(0.8))) }

    /** Where they sit after dark. */
    val seat: Place get() = Place(lake.x - lake.width * 0.62, lake.y + lake.width * lake.tilt * 0.55, figure * 0.72)

    /** Where the lantern for another year floats: its waterline. */
    val lantern: EmakiPoint get() = EmakiPoint(lake.x - lake.width * 0.06, lake.y + lake.width * lake.tilt * 0.06)

    companion object {
        /** iPhone widgets have three shapes, and here a widget has any. In dp. */
        fun of(wide: Float, high: Float): InkHomeSize = if (high < wide * 0.7f) MEDIUM else if (wide < 250) SMALL else LARGE
    }
}

/** In the note, and in the names of files. */
internal val InkPaper.key: String get() = name.lowercase(Locale.ROOT)

/** The land is painted in these lights. From one to the next the widget goes over by itself. [sun] is how high the sun stands in it. */
internal enum class InkHomeLight(val sun: Double) {
    NIGHT(-22.0), LATE(-9.0), DUSK(-3.0), LOW(5.0), DAY(14.0), NOON(40.0);

    val key: String get() = name.lowercase(Locale.ROOT)

    companion object {
        /** The closest of those that are painted already. */
        fun closest(sun: Double, painted: Set<InkHomeLight> = entries.toSet()): InkHomeLight? {
            val at = clamp(sun, NIGHT.sun, NOON.sun)
            return entries.filter { it in painted }.minByOrNull { abs(it.sun - at) }
        }
    }
}

/**
 * What the app leaves for the widget besides pictures. All of it stays on the phone.
 *
 * @property paper by day, and [darkPaper] with the phone in the dark. The same twice when a theme is chosen.
 * @property latitude rounded to a degree, as [longitude]: enough for sunrise, and no more.
 * @property land which pictures belong together. Another land has another.
 * @property walkingSince when the walk began that is on now, in milliseconds.
 * @property isAsked somebody has looked at how to add the widget, so every size is painted before it is there.
 * @property lanterns walks of other years by the day they were on, such as "12-27".
 * @property reflections where the moon lies on the lake on the nights when it is full, by [InkHomeSize.key]. Only a round walk has room for it.
 */
@Serializable
internal data class InkHomeNote(
    val isOn: Boolean = false,
    val paper: String = "light",
    val darkPaper: String = "dark",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val isSouthern: Boolean = false,
    val land: String = "",
    val walkingSince: Long? = null,
    val isAsked: Boolean = false,
    val lanterns: Map<String, String> = emptyMap(),
    val reflections: Map<String, InkHomeSize.Moon> = emptyMap(),
) {
    /** Where the last walk was. */
    val place: InkHomeKeeper.Place? get() = if (latitude != null && longitude != null) InkHomeKeeper.Place(latitude, longitude) else null
}

/**
 * The picture for one hour.
 *
 * @property lit how much of the moon is lit, and [isRightSide] on which side.
 * @property lantern the walk of another year that it floats for.
 */
internal data class InkHomeMoment(val sun: Double, val lit: Double, val isRightSide: Boolean, val walker: Walker, val lantern: String?) {
    sealed interface Walker {
        /** Down the trail, from 0 to 1. */
        data class Walking(val part: Double) : Walker
        data object Sitting : Walker
        data object Away : Walker
    }

    /** After this the walker is by moonlight, and so is the lantern. */
    val isNight: Boolean get() = sun < -6

    /** A few nights of each month the moon is on the water, too. */
    val isMoonOnWater: Boolean get() = isNight && lit > 0.9

    companion object {
        /** Where the day begins and ends on the trail. */
        const val FIRST = 0.1
        const val LAST = 0.8

        /** They come down the trail as the day passes, and after dark they sit by the water. During a walk they are with their person. */
        fun of(now: Instant, note: InkHomeNote, zone: ZoneId = ZoneId.systemDefault()): InkHomeMoment {
            val time = now.atZone(zone)
            val hour = time.hour + time.minute / 60.0
            val phase = MoonCalc.moonPhase(now)
            val sun = InkToday.sun(now, note.latitude, note.longitude, zone)
            val gone = note.walkingSince?.let { Duration.between(Instant.ofEpochMilli(it), now).seconds }
            return InkHomeMoment(
                sun = sun, lit = phase.illumination, isRightSide = (phase.ageInDays < MoonCalc.SYNODIC_DAYS / 2) != note.isSouthern,
                walker = when {
                    gone != null && gone in -60 until 86_400 -> Walker.Away
                    sun < -4 -> Walker.Sitting
                    else -> Walker.Walking(FIRST + (LAST - FIRST) * clamp((hour - 6) / 14))
                },
                lantern = note.lanterns[day(time.monthValue, time.dayOfMonth)],
            )
        }

        fun day(month: Int, day: Int): String = "%02d-%02d".format(Locale.ROOT, month, day)
    }
}

/**
 * Where the app leaves the pictures and the widget finds them. They hold the
 * shapes of routes, so they are removed with a walk: ask
 * [org.walktalkmeditate.pilgrim.core.emaki.EmakiShelf.atHome] before keeping one.
 */
internal class InkHomeShelf(private val folder: File, private val assets: AssetManager? = null) {
    enum class Figure { STANDING, SITTING, LANTERN }

    private val lock = Any()

    // Pictures

    private val lands = File(folder, "Land")
    private val figures = File(folder, "Figures")

    fun picture(size: InkHomeSize, paper: String, light: InkHomeLight, land: String) = File(lands, "${land}_${size.key}_${paper}_${light.key}.jpg")

    fun figure(figure: Figure, paper: String, isNight: Boolean) =
        File(figures, "${figure.name.lowercase(Locale.ROOT)}_${paper}_${if (isNight) "night" else "day"}.png")

    val moon = File(figures, "moon.png")

    /** The moon as it lies on water. */
    val reflection = File(figures, "reflection.png")

    fun lights(size: InkHomeSize, paper: String, land: String): Set<InkHomeLight> =
        if (land.isEmpty()) emptySet() else InkHomeLight.entries.filterTo(HashSet()) { has(picture(size, paper, it, land)) }

    private fun open(file: File): InputStream = assets?.open(file.path) ?: file.inputStream()

    private fun has(file: File): Boolean = if (assets == null) file.exists() else try {
        open(file).close()
        true
    } catch (_: IOException) {
        false
    }

    /** Null when there is none. */
    fun bitmap(file: File): Bitmap? = if (has(file)) open(file).use(BitmapFactory::decodeStream) else null

    fun keep(bytes: ByteArray, file: File) = file.writeWhole(bytes)

    /** The steps of the walker side by side, for the wallpaper. */
    fun steps(paper: String, isNight: Boolean) = File(figures, "steps_${paper}_${if (isNight) "night" else "day"}.png")

    // The wallpaper

    private val walls = File(folder, "Wall")

    /** One file for the picture and what it shows, so that neither is ever there without the other. */
    fun wall(tall: Int) = File(walls, "$tall")

    /** A phone that folds or is turned has two screens. What was painted for any other is no longer looked at. */
    fun keepWall(bytes: ByteArray, tall: Int) {
        wall(tall).writeWhole(bytes)
        walls.listFiles().orEmpty().sortedByDescending { it.lastModified() }.filter { it.name != "$tall" }.drop(1).forEach(::remove)
    }

    /** Pictures of a land that is no longer this one. */
    fun tidy(land: String) = names.filter { !it.startsWith("${land}_") }.forEach { remove(File(lands, it)) }

    /** Whatever shows a route. */
    fun forget() {
        remove(lands)
        remove(walls)
        change { it.copy(land = "", lanterns = emptyMap(), reflections = emptyMap(), latitude = null, longitude = null) }
    }

    val names: List<String> get() = lands.list().orEmpty().sorted()

    private fun remove(file: File) {
        if (!file.deleteRecursively()) Log.w(TAG, "Could not remove ${file.name}")
    }

    // The note

    private val noteFile = File(folder, "note.json")

    val note: InkHomeNote
        get() = try {
            json.decodeFromString(InkHomeNote.serializer(), open(noteFile).use { it.readBytes().decodeToString() })
        } catch (_: IOException) {
            InkHomeNote()
        } catch (_: IllegalArgumentException) {
            InkHomeNote()
        }

    /** False when the note stays as it was. */
    fun change(edit: (InkHomeNote) -> InkHomeNote): Boolean = synchronized(lock) {
        val before = note
        val after = edit(before)
        if (after == before) return false
        try {
            noteFile.writeWhole(json.encodeToString(InkHomeNote.serializer(), after).toByteArray())
            true
        } catch (e: IOException) {
            Log.w(TAG, "Could not write the note", e)
            false
        }
    }

    companion object {
        const val FOLDER = "ink_home"

        /** The land that comes with the app. Its pictures are those of `PilgrimWidget/Plain` on iPhone. Nothing can be kept in it. */
        fun plain(assets: AssetManager) = InkHomeShelf(File("ink_plain"), assets)

        private const val TAG = "InkHomeShelf"
        private val json = Json { ignoreUnknownKeys = true }
    }
}

/**
 * The part of a picture that covers a place of another shape. iPhone cuts the
 * same from both sides, because its widgets are nearly the shape of the
 * picture. A launcher here may give a strip or a tower, and then the walker's
 * way and the moon come first.
 *
 * @param shape how high the place is for its width.
 */
internal class InkHomeWindow(val size: InkHomeSize, shape: Double, walker: InkHomeMoment.Walker) {
    val width: Double = min(1000.0, size.tall / shape)
    val height: Double = min(size.tall, 1000 * shape)
    val left: Double
    val top: Double

    /** The moon hangs a little lower, or is smaller, where its own place is cut away. */
    val moon: InkHomeSize.Moon

    /** How far the walker comes by evening. Where the lower edge is cut away they do not walk out of the picture. */
    private val last: Double

    init {
        val seat = size.seat
        // Below the moon and above the seat, and where both cannot be had, the feet win.
        top = max(min((size.tall - height) / 2, size.moon.y - size.moon.radius - 15), seat.y + FOOT - height).coerceIn(0.0, size.tall - height)
        last = clamp(size.part(top + height - FOOT), InkHomeMoment.FIRST, InkHomeMoment.LAST)

        // The land must not move from hour to hour, so the whole day's way is in sight, or else at least the walker as they are now.
        val day = (0..14).map { spread(walker(InkHomeMoment.FIRST + it * 0.05), isSitting = false) } + spread(seat, isSitting = true)
        val from = day.minOf { it.start }
        val to = day.maxOf { it.endInclusive }
        val span = if (to - from <= width) from..to else when (walker) {
            is InkHomeMoment.Walker.Walking -> spread(walker(walker.part), isSitting = false)
            InkHomeMoment.Walker.Sitting -> spread(seat, isSitting = true)
            InkHomeMoment.Walker.Away -> spread(walker(0.4), isSitting = false)
        }
        val wanted = max((1000 - width) / 2, size.moon.x + size.moon.radius + 20 - width)
        left = min(max(wanted, span.endInclusive - width), span.start).coerceIn(0.0, 1000 - width)

        val foot = size.moon.y + size.moon.radius
        val radius = minOf(size.moon.radius, (foot - top - 12) / 2, width * 0.3).coerceAtLeast(24.0)
        moon = InkHomeSize.Moon(clamp(size.moon.x, left + radius + 18, left + width - radius - 18), max(foot - radius, top + radius + 6), radius)
    }

    /** The same day on whatever is left of the trail. */
    fun part(part: Double): Double = InkHomeMoment.FIRST + (part - InkHomeMoment.FIRST) * (last - InkHomeMoment.FIRST) / (InkHomeMoment.LAST - InkHomeMoment.FIRST)

    fun walker(part: Double): InkHomeSize.Place = size.walker(part(part))

    val lantern: EmakiPoint get() = size.lantern.let { EmakiPoint(min(it.x, left + width - 45), it.y) }

    private fun spread(at: InkHomeSize.Place, isSitting: Boolean) = at.x - at.height * 0.38..at.x + at.height * (if (isSitting) 0.62 else 0.36)

    private companion object {
        /** Room below the walker's feet. */
        const val FOOT = 8.0
    }
}
