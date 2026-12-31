// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.widget

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DeepLinkTargetTest {

    @Test
    fun `parse returns null for null intent`() {
        assertNull(DeepLinkTarget.parse(null))
    }

    @Test
    fun `parse returns null for empty intent`() {
        assertNull(DeepLinkTarget.parse(Intent()))
    }

    @Test
    fun `parse returns null for unknown deep-link string`() {
        val intent = Intent().putExtra(DeepLinkTarget.EXTRA_DEEP_LINK, "unknown")
        assertNull(DeepLinkTarget.parse(intent))
    }

    @Test
    fun `parse returns WalkSummary for valid walk_summary intent`() {
        val intent = Intent()
            .putExtra(DeepLinkTarget.EXTRA_DEEP_LINK, DeepLinkTarget.DEEP_LINK_WALK_SUMMARY)
            .putExtra(DeepLinkTarget.EXTRA_WALK_ID, 42L)
        assertEquals(DeepLinkTarget.WalkSummary(42L), DeepLinkTarget.parse(intent))
    }

    @Test
    fun `parse returns null for walk_summary with missing walk id`() {
        val intent = Intent()
            .putExtra(DeepLinkTarget.EXTRA_DEEP_LINK, DeepLinkTarget.DEEP_LINK_WALK_SUMMARY)
        assertNull(DeepLinkTarget.parse(intent))
    }

    @Test
    fun `parse returns null for walk_summary with non-positive walk id`() {
        val intent = Intent()
            .putExtra(DeepLinkTarget.EXTRA_DEEP_LINK, DeepLinkTarget.DEEP_LINK_WALK_SUMMARY)
            .putExtra(DeepLinkTarget.EXTRA_WALK_ID, 0L)
        assertNull(DeepLinkTarget.parse(intent))
    }

    @Test
    fun `parse returns Home for home deep link`() {
        val intent = Intent().putExtra(DeepLinkTarget.EXTRA_DEEP_LINK, DeepLinkTarget.DEEP_LINK_HOME)
        assertEquals(DeepLinkTarget.Home, DeepLinkTarget.parse(intent))
    }

    @Test
    fun `parse returns ActiveWalk for active_walk deep link`() {
        val intent = Intent().putExtra(DeepLinkTarget.EXTRA_DEEP_LINK, DeepLinkTarget.DEEP_LINK_ACTIVE_WALK)
        assertEquals(DeepLinkTarget.ActiveWalk, DeepLinkTarget.parse(intent))
    }

    // Phase 21 U27: MainActivity is exported, so a link can carry any extras.
    @Test
    fun `parse ignores widget extras on an intent that carries link data`() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://honor.pilgrimapp.org/Qoi4YmPHLN"))
            .putExtra(DeepLinkTarget.EXTRA_DEEP_LINK, DeepLinkTarget.DEEP_LINK_WALK_SUMMARY)
            .putExtra(DeepLinkTarget.EXTRA_WALK_ID, 42L)
        assertNull(DeepLinkTarget.parse(intent))
    }

    // Glance gives every click its own data, with no action: a widget tap is never a link.
    @Test
    fun `parse reads a Last Walk widget tap through the data Glance gives it`() {
        val tap = lastWalkTap(42L)

        assertEquals("glance-action", tap.data?.scheme)
        assertEquals(DeepLinkTarget.WalkSummary(42L), DeepLinkTarget.parse(tap))
    }

    @Test
    fun `parse reads an Empty widget tap through the data Glance gives it`() {
        val tap = emptyTap()

        assertEquals(DeepLinkTarget.Home, DeepLinkTarget.parse(tap))
    }

    @Test
    fun `a painted widget leads to Path and its lantern to the walk`() {
        assertEquals(DeepLinkTarget.Path, DeepLinkTarget.parse(inkHomeIntent(context, walk = null).asGlanceClick()))
        assertEquals(DeepLinkTarget.Remembered("a-walk"), DeepLinkTarget.parse(inkHomeIntent(context, walk = "a-walk").asGlanceClick()))
    }

    @Test
    fun `a lantern without its walk leads to Path`() {
        val intent = Intent().putExtra(DeepLinkTarget.EXTRA_DEEP_LINK, DeepLinkTarget.DEEP_LINK_REMEMBERED)
        assertEquals(DeepLinkTarget.Path, DeepLinkTarget.parse(intent))
    }

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    /** A tap on the widget of a version before 2.3, which stays in place until it is drawn again. */
    private fun lastWalkTap(walkId: Long) = Intent().putExtra(DeepLinkTarget.EXTRA_DEEP_LINK, DeepLinkTarget.DEEP_LINK_WALK_SUMMARY)
        .putExtra(DeepLinkTarget.EXTRA_WALK_ID, walkId).asGlanceClick()

    private fun emptyTap() = Intent().putExtra(DeepLinkTarget.EXTRA_DEEP_LINK, DeepLinkTarget.DEEP_LINK_HOME).asGlanceClick()
}
