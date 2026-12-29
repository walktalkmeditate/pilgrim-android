// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalks
import org.walktalkmeditate.pilgrim.core.ink.InkLand
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.data.units.UnitSystem

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkWalkSignTest {
    @get:Rule val compose = createComposeRule()

    /** "km" once stood alone on a second line. */
    @Test
    fun `the longest date and distance stay on one line on a narrow phone`() {
        val start = ZonedDateTime.of(2026, 9, 28, 12, 0, 0, 0, ZoneId.systemDefault()).toInstant()
        val walk = EmakiWalks.moon(MOON, 1) { copy(line = null, start = start, km = 28.8) }.single()
        val place = InkLand.Place(walk, MOON, x = 218.0, up = 500.0, hasWater = false, width = 200.0, intention = null, trace = null, visits = 1)
        compose.setContent {
            Box(Modifier.size(360.dp, 800.dp)) {
                InkWalkSign(place, 218.0, 400.dp, 0.36.dp, InkPaper.LIGHT, UnitSystem.Metric, strength = { 1f }, onOpen = {})
            }
        }
        val words = compose.onNodeWithTag("ink_walk").getUnclippedBoundsInRoot()
        assertTrue("${words.bottom - words.top}", words.bottom - words.top < 22.dp)
    }

    private companion object { const val MOON = 330 }
}
