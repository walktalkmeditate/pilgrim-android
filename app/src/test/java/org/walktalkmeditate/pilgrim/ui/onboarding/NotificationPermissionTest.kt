// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.onboarding

import android.Manifest
import android.app.Application
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.audio.BellPlaying
import org.walktalkmeditate.pilgrim.data.FakePreferencesDataStore
import org.walktalkmeditate.pilgrim.data.sounds.FakeSoundsPreferencesRepository
import org.walktalkmeditate.pilgrim.permissions.PermissionsRepository
import org.walktalkmeditate.pilgrim.permissions.PermissionsViewModel
import org.walktalkmeditate.pilgrim.ui.theme.PilgrimTheme

/** Notifications are needed to go on, so a refusal Android no longer asks about needs another way. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w400dp-h2000dp")
class NotificationPermissionTest {

    @get:Rule val composeRule = createAndroidComposeRule<ComponentActivity>()

    private object NoBell : BellPlaying {
        override fun play() = Unit
    }

    /** Answers every permission request with a refusal, as Android does by itself after the second one. */
    private val refusing = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?,
            ) {
                @Suppress("UNCHECKED_CAST")
                dispatchResult(requestCode, false as O)
            }
        }
    }

    @Before
    fun setUp() {
        shadowOf(composeRule.activity.application).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val repository = PermissionsRepository(FakePreferencesDataStore())
        val viewModel = PermissionsViewModel(repository, repository, NoBell, FakeSoundsPreferencesRepository())
        composeRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides refusing) {
                PilgrimTheme { PermissionsScreen(onComplete = {}, viewModel = viewModel) }
            }
        }
    }

    private fun canAskAgain(yes: Boolean) =
        shadowOf(composeRule.activity.packageManager)
            .setShouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS, yes)

    /** With location granted, the notification card's is the first button on the screen. */
    private fun tapAllowNotifications() = composeRule.onAllNodesWithText("Allow")[0].performClick()

    @Test
    fun `a refusal Android can ask about again keeps the Allow button`() {
        canAskAgain(true)
        tapAllowNotifications()
        composeRule.onAllNodesWithText("Open settings").assertCountEquals(0)
    }

    @Test
    fun `a refusal Android no longer asks about leads to the app's settings`() {
        canAskAgain(false)
        tapAllowNotifications()

        composeRule.onNodeWithText("Open settings").assertIsDisplayed().performClick()

        assertEquals(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            shadowOf(composeRule.activity).nextStartedActivity.action,
        )
    }
}
