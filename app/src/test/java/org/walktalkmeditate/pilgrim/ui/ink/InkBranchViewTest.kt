// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.app.Application
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.walktalkmeditate.pilgrim.ui.design.seals.SealSpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkBranchViewTest {
    @get:Rule val compose = createComposeRule()

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `the seal is printed in the middle of its wood`() {
        val seal = SealSpec(
            uuid = "a", startMillis = 0, distanceMeters = 4000.0, durationSeconds = 3600.0, displayDistance = "4.0", unitLabel = "KM", ink = Color.Transparent,
        )
        compose.setContent {
            InkBranchView(InkHanging(isStill = true), picture = null, seal = seal, hasAir = { false }, onOpenSeals = {}, modifier = Modifier.size(400.dp, 800.dp))
        }
        compose.waitUntilExactlyOneExists(hasTestTag("ink_seal_print"), timeoutMillis = 10_000)
        val wood = compose.onNodeWithTag("ink_seal").getUnclippedBoundsInRoot()
        val print = compose.onNodeWithTag("ink_seal_print").getUnclippedBoundsInRoot()
        assertEquals((wood.left + wood.right).value / 2, (print.left + print.right).value / 2, 0.6f)
        assertEquals((wood.top + wood.bottom).value / 2, (print.top + print.bottom).value / 2, 0.6f)
    }
}
