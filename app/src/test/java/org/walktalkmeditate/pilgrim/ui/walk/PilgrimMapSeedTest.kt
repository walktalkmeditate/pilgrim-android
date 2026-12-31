// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.walk

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.domain.LocationPoint

/** When the walk's map is told where the walker is, and when it is shown. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PilgrimMapSeedTest {
    private val lastWalk = MapCameraSeed(LocationPoint(timestamp = 0, latitude = 1.0, longitude = 2.0), MapCameraSeed.LAST_WALK_END_ZOOM)
    private fun point(latitude: Double) = LocationPoint(timestamp = 0, latitude = latitude, longitude = 0.0)

    private fun seed(points: List<LocationPoint> = emptyList(), initial: MapCameraSeed? = lastWalk, followLatest: Boolean = true, didSeed: Boolean = false, isLed: Boolean = false) =
        cameraSeed(followLatest, didSeed, isLed, points, initial)

    @Test
    fun `a place that is known goes into the map as it is made, before any style`() {
        assertEquals(lastWalk, seed())
        val options = pilgrimMapInitOptions(ApplicationProvider.getApplicationContext(), textureView = false, seed = lastWalk)
        assertEquals(2.0, options.cameraOptions?.center?.longitude())
        assertEquals(MapCameraSeed.LAST_WALK_END_ZOOM, options.cameraOptions?.zoom)
        assertNull(pilgrimMapInitOptions(ApplicationProvider.getApplicationContext(), textureView = false).cameraOptions)
    }

    @Test
    fun `the walk's own last place comes before any other`() {
        assertEquals(MapCameraSeed(point(9.0), MapCameraSeed.CURRENT_LOCATION_ZOOM), seed(points = listOf(point(8.0), point(9.0))))
    }

    @Test
    fun `one that comes later is taken once`() {
        assertNull(seed(initial = null))
        assertEquals(lastWalk, seed())
        assertNull(seed(didSeed = true))
        assertNull(seed(points = listOf(point(9.0)), didSeed = true))
    }

    @Test
    fun `it does not take the camera from a map that is with the walker already`() {
        assertNull(seed(isLed = true))
        assertNull(seed(points = listOf(point(8.0), point(9.0)), isLed = true))
    }

    @Test
    fun `maps that do not follow are left alone`() {
        assertNull(seed(followLatest = false))
        assertNull(seed(points = listOf(point(9.0)), followLatest = false))
        assertTrue("and are shown with their style", isMapShown(followLatest = false, styleLoaded = true, hasPlace = false, hasWaited = false))
    }

    @Test
    fun `the walk's map is shown once it has a place, and otherwise after a while`() {
        assertFalse(isMapShown(followLatest = true, styleLoaded = false, hasPlace = true, hasWaited = false))
        assertFalse("not an empty world", isMapShown(followLatest = true, styleLoaded = true, hasPlace = false, hasWaited = false))
        assertTrue(isMapShown(followLatest = true, styleLoaded = true, hasPlace = true, hasWaited = false))
        assertTrue(isMapShown(followLatest = true, styleLoaded = true, hasPlace = false, hasWaited = true))
    }
}
