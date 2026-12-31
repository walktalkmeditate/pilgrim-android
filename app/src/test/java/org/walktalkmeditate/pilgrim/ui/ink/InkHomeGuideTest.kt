// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudio
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudioFakes
import org.walktalkmeditate.pilgrim.core.ink.InkHomeKeeper
import org.walktalkmeditate.pilgrim.core.ink.InkLand
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.data.appearance.AppearanceMode
import org.walktalkmeditate.pilgrim.ui.design.LocalReduceMotion
import org.walktalkmeditate.pilgrim.ui.theme.PilgrimTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkHomeGuideTest {
    @get:Rule val folder = TemporaryFolder()
    @get:Rule val compose = createComposeRule()

    private lateinit var fakes: EmakiStudioFakes
    private lateinit var studio: EmakiStudio
    private lateinit var keeper: InkHomeKeeper

    @Before
    fun setUp() {
        fakes = EmakiStudioFakes(folder.root)
        studio = fakes.studio()
        keeper = InkHomeKeeper(fakes.shelf, studio, { emptySet() }, {})
    }

    private fun show(canAdd: Boolean, add: () -> Boolean = { true }, onAdded: () -> Unit = {}, canChoose: Boolean = false, choose: () -> Boolean = { true }) = compose.setContent {
        PilgrimTheme(appearanceMode = AppearanceMode.Light) {
            CompositionLocalProvider(LocalReduceMotion provides true) { InkHomeOffer(keeper, InkPaper.LIGHT, onAdded, { canAdd }, { add() }, { canChoose }, { choose() }) }
        }
    }

    @Test
    fun `a second button leads to the wallpaper`() {
        var isChoosing = false
        show(canAdd = true, canChoose = true, choose = { true.also { isChoosing = true } })
        compose.onNodeWithText("Path as your wallpaper").performClick()
        compose.runOnIdle { assertTrue(isChoosing) }
    }

    @Test
    fun `a phone without live wallpapers has no second button`() {
        show(canAdd = true)
        compose.onAllNodesWithTag("ink_wall_choose").assertCountEquals(0)
    }

    @Test
    fun `a button that leads nowhere goes away`() {
        show(canAdd = true, canChoose = true, choose = { false })
        compose.onNodeWithTag("ink_wall_choose").performClick()
        compose.onAllNodesWithTag("ink_wall_choose").assertCountEquals(0)
    }

    @Test
    fun `one touch asks the launcher, and all is painted for whoever looks at it`() {
        var isAdded = false
        show(canAdd = true, onAdded = { isAdded = true })
        compose.waitUntil(10_000) { keeper.home.note.isAsked }
        compose.onNodeWithTag("ink_home_add").performClick()
        compose.runOnIdle { assertTrue(isAdded) }
    }

    @Test
    fun `where the launcher cannot be asked it says how`() {
        show(canAdd = false)
        compose.onAllNodesWithTag("ink_home_add").assertCountEquals(0)
        compose.onNodeWithText("Hold an empty place on your home screen").assertExists()
    }

    @Test
    fun `where the launcher refuses it says how, too`() {
        show(canAdd = true, add = { false })
        compose.onNodeWithTag("ink_home_add").performClick()
        compose.onNodeWithText("Tap Widgets, then Pilgrim").assertExists()
    }

    @Test
    fun `the preview comes with the first painting`() {
        show(canAdd = true, canChoose = true)
        compose.onAllNodesWithContentDescription("Path. ", substring = true).assertCountEquals(0)
        runBlocking {
            val roll = studio.open()
            keeper.refresh(roll, InkLand.of(roll.book), InkPaper.LIGHT to InkPaper.LIGHT)
        }
        compose.waitUntil(20_000) { compose.onAllNodesWithContentDescription("Path. ", substring = true).fetchSemanticsNodes().isNotEmpty() }
        System.getenv("INK_PICTURES")?.let { folder ->
            val view = (compose.onRoot().fetchSemanticsNode().root as ViewRootForTest).view
            val image = compose.runOnUiThread { Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) } }
            File(folder, "home-guide.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }


    @Test
    fun `its day begins in the morning and ends after dark`() {
        val opened = Instant.parse("2026-12-28T13:20:00Z")
        assertEquals(Instant.parse("2026-12-28T06:00:00Z"), inkHomeHour(opened, 0, ZoneOffset.UTC))
        assertEquals(Instant.parse("2026-12-28T22:12:00Z"), inkHomeHour(opened, 9, ZoneOffset.UTC))
    }

    @Test
    fun `a theme that was chosen is the same by day and in the dark`() {
        assertEquals(InkPaper.LIGHT to InkPaper.DARK, papers(AppearanceMode.System))
        assertEquals(InkPaper.DARK to InkPaper.DARK, papers(AppearanceMode.Dark))
        assertEquals(InkPaper.CONSTELLATION to InkPaper.CONSTELLATION, papers(AppearanceMode.Constellation))
    }
}
