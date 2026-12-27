// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.settings.data

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.data.pilgrim.builder.PilgrimPackageBuildResult
import org.walktalkmeditate.pilgrim.data.pilgrim.builder.PilgrimPackageError
import org.walktalkmeditate.pilgrim.data.pilgrim.builder.PilgrimPackageImporter
import org.walktalkmeditate.pilgrim.ui.theme.PilgrimTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class JourneyEditorScreenTest {

    @get:Rule val composeRule = createComposeRule()

    private class ScreenLifecycle : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
    }

    private class NoWalksGateway : PilgrimPackageGateway {
        val builds = AtomicInteger()

        override suspend fun build(includePhotos: Boolean): PilgrimPackageBuildResult {
            builds.incrementAndGet()
            throw PilgrimPackageError.NoWalksFound
        }

        override suspend fun import(uri: Uri): PilgrimPackageImporter.ImportSummary = error("not used")
    }

    private val owner = ScreenLifecycle()
    private val gateway = NoWalksGateway()

    private fun show() {
        val viewModel = JourneyEditorViewModel(gateway)
        composeRule.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        composeRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                PilgrimTheme { JourneyEditorScreen(onBack = {}, viewModel = viewModel) }
            }
        }
    }

    private fun waitForText(text: String) = composeRule.waitUntil(10_000) {
        composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun `with no walks it says to take one`() {
        show()
        waitForText("No walks yet. Take a walk first.")
    }

    // The save share sheet and the Home button both leave and resume the screen, and a rebuild reloads the web page.
    @Test
    fun `coming back to the editor keeps the edits in progress`() {
        show()
        composeRule.waitUntil(10_000) { gateway.builds.get() > 0 }
        composeRule.waitForIdle()
        val opened = gateway.builds.get()

        composeRule.runOnUiThread {
            owner.lifecycle.currentState = Lifecycle.State.CREATED
            owner.lifecycle.currentState = Lifecycle.State.RESUMED
        }
        composeRule.waitForIdle()
        Thread.sleep(300)

        assertEquals(opened, gateway.builds.get())
    }
}
