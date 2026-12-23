// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.walk.summary

import android.app.Application
import android.content.ComponentName
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A sheet is a window of its own, with a memory of its own that ends with it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SummarySheetMemoryTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private lateinit var scenario: ActivityScenario<PagesActivity>

    @Before
    fun open() {
        summaryShows = true
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, PagesActivity::class.java))
        scenario = ActivityScenario.launch(PagesActivity::class.java)
        composeRule.runOnIdle { place = SCROLLED }
        composeRule.waitForIdle()
    }

    @After
    fun close() = scenario.close()

    @Test
    fun `it keeps its place when another screen has come and gone`() {
        composeRule.runOnIdle { summaryShows = false }
        composeRule.waitForIdle()
        composeRule.runOnIdle { summaryShows = true }
        composeRule.waitForIdle()

        assertEquals(SCROLLED, shownPlace)
    }

    @Test
    fun `it keeps its place when the phone is turned or goes dark`() {
        scenario.recreate()
        composeRule.waitForIdle()

        assertEquals(SCROLLED, shownPlace)
    }

    @Test
    fun `it keeps its place when both happen`() {
        composeRule.runOnIdle { summaryShows = false }
        composeRule.waitForIdle()
        scenario.recreate()
        composeRule.runOnIdle { summaryShows = true }
        composeRule.waitForIdle()

        assertEquals(SCROLLED, shownPlace)
    }

    /** Two pages that take each other's place, as the navigation host's do. */
    class PagesActivity : ComponentActivity() {
        @OptIn(ExperimentalMaterial3Api::class)
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContent {
                val pages = rememberSaveableStateHolder()
                if (summaryShows) {
                    pages.SaveableStateProvider("summary") {
                        SummarySheet(onDismiss = {}, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
                            var saved by rememberSaveable { mutableStateOf(0) }
                            place?.let { saved = it; place = null }
                            shownPlace = saved
                        }
                    }
                } else {
                    pages.SaveableStateProvider("scroll") { Text("the scroll") }
                }
            }
        }
    }

    private companion object {
        const val SCROLLED = 1_234
        var summaryShows by mutableStateOf(true)
        var place by mutableStateOf<Int?>(null)
        var shownPlace = -1
    }
}
