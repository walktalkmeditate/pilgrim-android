// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import java.io.File
import kotlin.math.ceil
import org.walktalkmeditate.pilgrim.core.ink.InkScrollShelf.Picture
import org.walktalkmeditate.pilgrim.core.ink.InkScrollShelf.Pose
import org.walktalkmeditate.pilgrim.core.ink.InkTile.Figure
import org.walktalkmeditate.pilgrim.core.ink.InkTile.Kind
import org.walktalkmeditate.pilgrim.core.ink.InkTile.Visitor

/**
 * One update of the scroll in one bitmap: the scene, whatever is in it, and
 * the walker. iPhone puts them together in `Pilgrim/Scenes/Ink/InkTileView.swift`,
 * as a view that moves. A notification here is a still picture.
 *
 * Equal when it would look the same, so that nothing is drawn twice.
 */
internal data class InkScrollPicture(
    private val land: File, private val mist: File?, private val animal: File?, private val walker: File, private val tile: InkTile,
) {
    /** Reads files, so callers must stay off the main thread. Null when one of them is gone. */
    fun paint(shelf: InkScrollShelf, wide: Int): Bitmap? {
        val scale = wide / 1000f
        val out = Bitmap.createBitmap(wide, ceil(InkScrollScene.TALL * scale).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.scale(scale, scale)
        val page = RectF(0f, 0f, 1000 + 1 / scale, InkScrollScene.TALL + 1 / scale)
        shelf.used(land) { canvas.drawBitmap(it, null, page, FILTER) } ?: return null
        if (mist != null) shelf.used(mist) { canvas.drawBitmap(it, null, page, Paint(FILTER).apply { alpha = (255 * tile.scene.mist).toInt() }) }
        if (animal != null) shelf.used(animal) { canvas.drawVisitor(it, checkNotNull(tile.scene.visitor)) }
        for (x in tile.scene.lights) canvas.drawLight(x.toFloat(), InkTile.trail(x.toDouble(), tile.scene.kind).toFloat())
        if (tile.figure == Figure.SITTING) canvas.drawRing()
        shelf.used(walker) { canvas.drawInkFigure(it, InkHomeSize.Place(tile.x.toDouble(), InkTile.trail(tile.x.toDouble(), tile.scene.kind) + 4, WALKER)) } ?: return null
        canvas.cutCorners(page)
        return out
    }

    private inline fun InkScrollShelf.used(file: File, draw: (Bitmap) -> Unit): Unit? = bitmap(file)?.let {
        draw(it)
        it.recycle()
    }

    companion object {
        private const val WALKER = 122.0
        private const val CORNER = 44f
        private val FILTER = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

        /** Null while this scene is painted in no light at all. The paper for a phone in the dark comes after the other, and until then the other will do. */
        fun of(tile: InkTile, walk: Long, shelf: InkScrollShelf, isDark: Boolean): InkScrollPicture? {
            val look = shelf.look ?: return null
            return (listOf(look.paper(isDark)) + look.papers).distinct().firstNotNullOfOrNull { of(tile, walk, shelf, it) }
        }

        private fun of(tile: InkTile, walk: Long, shelf: InkScrollShelf, paper: InkPaper): InkScrollPicture? {
            val scene = tile.scene
            val light = shelf.painted(Picture(scene.kind), paper, tile.light, walk) ?: return null
            val isNight = light.sun < InkScrollBrush.NIGHT
            val pose = when (tile.figure) {
                Figure.WALKING -> Pose.WALKING
                Figure.STANDING -> Pose.STANDING
                Figure.SITTING -> Pose.SITTING
                Figure.GREETING -> Pose.GREETING
            }
            val misty = Picture(Kind.CLEARING, isMisty = true)
            return InkScrollPicture(
                land = shelf.scene(Picture(scene.kind), paper, light, walk),
                mist = if (scene.kind == Kind.CLEARING && scene.mist > 0) shelf.painted(misty, paper, light, walk)?.let { shelf.scene(misty, paper, it, walk) } else null,
                animal = scene.visitor?.let { shelf.visitor(it, isNight || paper != InkPaper.LIGHT) }?.takeIf { it.exists() },
                walker = shelf.pose(pose, paper, isNight).takeIf { it.exists() } ?: return null,
                tile = InkTile(scene = scene, x = tile.x, figure = tile.figure),
            )
        }

        /** The picture is 420 by 320, for an animal of 200 whose feet are at (210, 290). */
        private fun Canvas.drawVisitor(image: Bitmap, visitor: Visitor) {
            val tall = when (visitor) {
                Visitor.HARE -> 66
                Visitor.FOX -> 86
                Visitor.DEER -> 132
                Visitor.CRANE -> 120
            }
            val k = tall / 200f
            drawBitmap(image, null, RectF(640 - 210 * k, 322 - 290 * k, 640 + 210 * k, 322 + 30 * k), FILTER)
        }

        /** Where somebody spoke. */
        private fun Canvas.drawLight(x: Float, y: Float) = drawCircle(
            x, y, 17f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(x, y, 17f, intArrayOf(Color.rgb(214, 51, 31), Color.argb(89, 255, 59, 48), Color.argb(0, 255, 59, 48)), null, Shader.TileMode.CLAMP)
            },
        )

        private fun Canvas.drawRing() = drawOval(
            RectF(500f, 279f, 700f, 305f),
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2.5f
                color = Color.argb(115, 255, 255, 255)
            },
        )

        /** What the system puts around it has round corners, too. */
        private fun Canvas.cutCorners(page: RectF) = drawPath(
            Path().apply {
                fillType = Path.FillType.EVEN_ODD
                addRect(page, Path.Direction.CW)
                addRoundRect(RectF(0f, 0f, 1000f, InkScrollScene.TALL.toFloat()), CORNER, CORNER, Path.Direction.CW)
            },
            Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) },
        )
    }
}
