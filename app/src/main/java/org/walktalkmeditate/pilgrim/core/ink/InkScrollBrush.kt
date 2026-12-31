// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.graphics.Bitmap
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.walktalkmeditate.pilgrim.core.emaki.EmakiAlmanac
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPigment
import org.walktalkmeditate.pilgrim.core.emaki.EmakiVisitor
import org.walktalkmeditate.pilgrim.core.emaki.animal
import org.walktalkmeditate.pilgrim.core.emaki.paintAnimal
import org.walktalkmeditate.pilgrim.core.ink.InkScrollShelf.Pose
import org.walktalkmeditate.pilgrim.core.threads.LunationCalendar

/**
 * Paints what [InkScrollKeeper] orders, in the app's own process. It paints by
 * itself and not in the studio, which rests during a walk.
 *
 * @param isSaving nobody looks at the app and the battery is low: then there is no painting, and the light stays as it is.
 * @param isDark whether the phone is in the dark now. What is seen now is painted first.
 */
internal class InkScrollBrush(
    private val shelf: InkScrollShelf, private val scope: CoroutineScope, private val isSaving: () -> Boolean, private val isDark: () -> Boolean,
    private val isSouthern: suspend () -> Boolean, private val now: () -> Instant = Instant::now,
    private val paint: (InkScrollScene, () -> Boolean) -> Bitmap? = { scene, isWanted -> InkPainter.paint(scene, isWanted) },
) {
    private var work: Job? = null

    /** What was ordered before and is not there yet has become less urgent and is let go, unless nothing may be painted in its place. */
    @Synchronized
    fun order(order: InkScrollOrder): Job {
        val before = work
        if (isSaving()) return before ?: Job().apply { complete() }
        before?.cancel()
        return scope.launch {
            before?.join()
            try {
                fill(order)
            } catch (e: OutOfMemoryError) {
                Log.w(TAG, "No memory for the scroll", e)
            } catch (e: IOException) {
                Log.w(TAG, "Could not keep the scroll", e)
            }
        }.also { work = it }
    }

    private suspend fun fill(order: InkScrollOrder) {
        val look = shelf.look ?: return
        shelf.tidy(order.walk)
        val papers = if (isDark()) look.papers.reversed() else look.papers
        val isSouthern = order.isSouthern ?: isSouthern()
        val day = EmakiAlmanac.dayOfYear(LunationCalendar.lunationContaining(now()), isSouthern)
        val moon = InkToday.moon(now(), isSouthern)
        val isNight = order.light.sun < NIGHT
        for (paper in papers) {
            walker(paper, isNight)
            for (picture in order.pictures) {
                val file = shelf.scene(picture, paper, order.light, order.walk)
                if (file.exists()) continue
                val scene = InkScrollScene(picture.kind, paper, order.light, day, moon, picture.isMisty)
                val context = currentCoroutineContext()
                keep(paint(scene) { context.isActive } ?: return, Bitmap.CompressFormat.JPEG, file)
            }
        }
        for (paper in papers) walker(paper, !isNight)
        for (visitor in InkTile.Visitor.entries) for (hour in listOf(isNight, !isNight)) {
            val file = shelf.visitor(visitor, hour)
            if (!file.exists()) keep(InkPainter.paint(visitor, hour), Bitmap.CompressFormat.PNG, file)
        }
    }

    /** The walker and the animals never change, so they are painted once. */
    private suspend fun walker(paper: InkPaper, isNight: Boolean) {
        if (Pose.entries.all { shelf.pose(it, paper, isNight).exists() }) return
        val walker = InkWalker.paint(paper, isNight)
        val greeting = InkWalker.paintGreeting(paper, isNight).last()
        for (pose in Pose.entries) {
            val image = when (pose) {
                Pose.STANDING -> walker.first()
                Pose.WALKING -> walker[STRIDE]
                Pose.SITTING -> walker.last()
                Pose.GREETING -> greeting
            }
            keep(image, Bitmap.CompressFormat.PNG, shelf.pose(pose, paper, isNight))
        }
    }

    private suspend fun keep(image: Bitmap, format: Bitmap.CompressFormat, file: File) {
        currentCoroutineContext().ensureActive()
        val out = ByteArrayOutputStream()
        // Ink may have been switched off while it was painted.
        if (image.compress(format, QUALITY, out) && shelf.isOn) shelf.keep(out.toByteArray(), file)
    }

    companion object {
        private const val TAG = "InkScrollBrush"
        private const val QUALITY = 88

        /** The picture of a step in which the feet are farthest apart. */
        private const val STRIDE = 7

        /** With the sun lower than this the walker is by moonlight. */
        const val NIGHT = -6.0
    }
}

/** 420 by 320, 200 high, with its feet at (210, 290). It looks toward whoever comes. */
internal fun InkPainter.paint(visitor: InkTile.Visitor, isNight: Boolean): Bitmap {
    val animal = when (visitor) {
        InkTile.Visitor.HARE -> EmakiVisitor.HARE
        InkTile.Visitor.FOX -> EmakiVisitor.FOX
        InkTile.Visitor.DEER -> EmakiVisitor.DEER
        InkTile.Visitor.CRANE -> EmakiVisitor.CRANE
    }.animal
    return InkCutOut.image(EmakiCanvas.Box(0.0, 0.0, 420.0, 320.0), light = if (isNight) EmakiPigment(0.86, 0.9, 0.96) else EmakiPigment(1.0, 1.0, 1.0)) { stage ->
        stage.paintAnimal(animal, x = 210.0, y = 290.0, height = 200.0, facing = -1.0)
    }
}
