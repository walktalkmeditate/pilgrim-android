// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.design

import android.app.Application
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.ui.theme.PilgrimTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PilgrimDetailScaffoldTest {

    @get:Rule val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun titleTop() = composeRule.onNodeWithText("Data").getUnclippedBoundsInRoot().top

    // The nav host's Scaffold already keeps every screen below the status bar.
    @Test
    fun `the title does not move down for a status bar the host already clears`() {
        composeRule.setContent { PilgrimTheme { PilgrimDetailScaffold(title = "Data", onBack = {}) {} } }
        val without = titleTop()

        composeRule.runOnUiThread {
            ViewCompat.dispatchApplyWindowInsets(
                composeRule.activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0),
                WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, 120, 0, 0))
                    .setVisible(WindowInsetsCompat.Type.statusBars(), true)
                    .build(),
            )
        }
        composeRule.waitForIdle()

        assertEquals(without, titleTop())
    }
}
