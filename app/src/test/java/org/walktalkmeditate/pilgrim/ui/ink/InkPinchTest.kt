// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class InkPinchTest {
    @get:Rule val compose = createComposeRule()

    private fun pinches(touch: TouchInjectionScope.() -> Unit): Int {
        var pinches = 0
        compose.setContent {
            Box(Modifier.size(300.dp).pinched { pinches += 1 }.testTag("land").verticalScroll(rememberScrollState())) { Box(Modifier.height(3000.dp)) }
        }
        compose.onNodeWithTag("land").performTouchInput(touch)
        compose.waitForIdle()
        return pinches
    }

    private fun TouchInjectionScope.fingers(from: Float, to: Float) =
        pinch(center - Offset(0f, from), center - Offset(0f, to), center + Offset(0f, from), center + Offset(0f, to))

    @Test
    fun `two fingers that come together are felt once although the land scrolls`() = assertEquals(1, pinches { fingers(from = 130.dp.toPx(), to = 30.dp.toPx()) })

    /** Neither the years nor a walk below a finger may open by the way. */
    @Test
    fun `a pinch does not touch what is below it`() {
        var touches = 0
        compose.setContent { Box(Modifier.size(300.dp).pinched {}.testTag("land")) { Box(Modifier.size(300.dp).clickable { touches += 1 }) } }
        compose.onNodeWithTag("land").performTouchInput { fingers(from = 130.dp.toPx(), to = 30.dp.toPx()) }
        compose.waitForIdle()
        assertEquals(0, touches)
        compose.onNodeWithTag("land").performTouchInput { click() }
        compose.waitForIdle()
        assertEquals(1, touches)
    }

    @Test
    fun `two fingers that part mean nothing`() = assertEquals(0, pinches { fingers(from = 30.dp.toPx(), to = 130.dp.toPx()) })

    @Test
    fun `one finger only moves the land`() = assertEquals(0, pinches { swipeUp() })
}
