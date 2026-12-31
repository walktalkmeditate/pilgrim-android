// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import java.io.File
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.walktalkmeditate.pilgrim.core.ink.InkScrollShelf.Picture
import org.walktalkmeditate.pilgrim.core.ink.InkTile.Figure
import org.walktalkmeditate.pilgrim.core.ink.InkTile.Kind
import org.walktalkmeditate.pilgrim.core.ink.InkTile.Visitor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkScrollPictureTest {
    @get:Rule val folder = TemporaryFolder()

    private val shelf by lazy {
        InkScrollShelf(folder.root).also { shelf ->
            shelf.show(InkScrollShelf.Look(InkPaper.LIGHT, InkPaper.DARK))
            val brush = InkScrollBrush(
                shelf, CoroutineScope(SupervisorJob() + Dispatchers.Default), isSaving = { false }, isDark = { false }, isSouthern = { false }, now = { Instant.parse("2026-10-20T12:00:00Z") },
            )
            val pictures = Kind.entries.map { Picture(it) } + Picture(Kind.CLEARING, isMisty = true)
            runBlocking { brush.order(InkScrollOrder(WALK, InkHomeLight.DUSK, isSouthern = false, pictures)).join() }
        }
    }

    private fun picture(tile: InkTile, isDark: Boolean = false) = InkScrollPicture.of(tile, WALK, shelf, isDark)

    private fun paint(tile: InkTile, isDark: Boolean = false): Bitmap = checkNotNull(checkNotNull(picture(tile, isDark)).paint(shelf, 900))

    /** How many pixels differ inside a box on the page of 1000 by 431. */
    private fun difference(a: Bitmap, b: Bitmap, left: Int, top: Int, right: Int, bottom: Int): Int =
        (top * 9 / 10 until bottom * 9 / 10).sumOf { y -> (left * 9 / 10 until right * 9 / 10).count { x -> a.getPixel(x, y) != b.getPixel(x, y) } }

    @Test
    fun `the scene with all that is in it`() {
        val empty = InkTile(scene = InkTile.Scene(Kind.TREE), x = 300, figure = Figure.STANDING, light = InkHomeLight.DUSK)
        val bare = paint(empty)
        assertEquals(900 to 388, bare.width to bare.height)
        assertEquals("its corners are cut", 0, Color.alpha(bare.getPixel(0, 0)))
        assertEquals(255, Color.alpha(bare.getPixel(450, 200)))

        val walked = paint(empty.copy(x = 700))
        assertTrue("the walker is somewhere else", difference(bare, walked, 640, 220, 760, 360) > 500)
        val spoken = paint(empty.copy(scene = empty.scene.copy(lights = listOf(500))))
        val y = InkTile.trail(500.0, Kind.TREE).toInt()
        assertTrue("a light on the trail", difference(bare, spoken, 480, y - 20, 520, y + 20) > 300)
        assertEquals("and nowhere else", 0, difference(bare, spoken, 0, 0, 470, 431))
        val met = paint(empty.copy(scene = empty.scene.copy(visitor = Visitor.DEER)))
        assertTrue("somebody waits", difference(bare, met, 560, 180, 720, 330) > 1000)
        keep(paint(empty.copy(scene = InkTile.Scene(Kind.LANTERN, lights = listOf(200, 260, 420), visitor = Visitor.FOX), x = 480, figure = Figure.WALKING)), "lantern")
        keep(paint(empty.copy(scene = InkTile.Scene(Kind.WATER), x = 430, figure = Figure.SITTING), isDark = true), "water")
        keep(paint(empty.copy(scene = InkTile.Scene(Kind.WATER, visitor = Visitor.CRANE), x = 430, figure = Figure.SITTING)), "crane")
        keep(paint(empty.copy(scene = InkTile.Scene(), x = 345, figure = Figure.GREETING)), "home")
        keep(paint(empty.copy(scene = InkTile.Scene(Kind.TREE, visitor = Visitor.DEER), x = 480, figure = Figure.WALKING)), "deer")
        keep(paint(empty.copy(scene = InkTile.Scene(Kind.PINES, visitor = Visitor.HARE), x = 480, figure = Figure.WALKING)), "hare")
    }

    @Test
    fun `the clearing is hidden as far as it says`() {
        val tile = InkTile(scene = InkTile.Scene(Kind.CLEARING, mist = 1.0), x = 300, light = InkHomeLight.DUSK)
        val (hidden, half, clear) = listOf(1.0, 0.5, 0.0).map { mist -> paint(tile.copy(scene = tile.scene.copy(mist = mist))) }
        fun red(image: Bitmap) = (600 until 850 step 5).sumOf { x -> (200 until 300 step 5).sumOf { y -> image.getPixel(x * 9 / 10, y * 9 / 10).let { Color.red(it) - Color.green(it) } } }
        assertTrue("${red(hidden)} ${red(half)} ${red(clear)}", red(hidden) < red(half) && red(half) < red(clear))
        keep(half, "clearing")
    }

    @Test
    fun `it is the same picture until something in it is different`() {
        val tile = InkTile(count = 5, scene = InkTile.Scene(Kind.TREE), x = 300, from = 280, light = InkHomeLight.DUSK)
        assertEquals(picture(tile), picture(tile.copy(count = 9, from = 300, turn = 3)))
        assertEquals("the light that is painted", picture(tile), picture(tile.copy(light = InkHomeLight.NIGHT)))
        assertNotEquals(picture(tile), picture(tile.copy(x = 301)))
        assertNotEquals(picture(tile), picture(tile, isDark = true))
    }

    @Test
    fun `a scene that is painted on one paper only is shown on that`() {
        val tile = InkTile(scene = InkTile.Scene(Kind.TREE), x = 300, light = InkHomeLight.DUSK)
        shelf.scene(Picture(Kind.TREE), InkPaper.DARK, InkHomeLight.DUSK, WALK).delete()
        paint(tile, isDark = true)
        shelf.pose(InkScrollShelf.Pose.STANDING, InkPaper.DARK, isNight = false).delete()
        paint(tile.copy(scene = InkTile.Scene(Kind.WATER)), isDark = true)
    }

    @Test
    fun `without a picture there is none`() {
        assertNull(InkScrollPicture.of(InkTile(), WALK + 1, shelf, isDark = false))
        shelf.hide()
        assertNull(picture(InkTile()))
    }

    private fun keep(image: Bitmap, name: String) {
        if (System.getenv("EMAKI_KEEP") == null) return
        File("build/ink").apply { mkdirs() }.resolve("scroll-$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val WALK = 7_000L
    }
}
