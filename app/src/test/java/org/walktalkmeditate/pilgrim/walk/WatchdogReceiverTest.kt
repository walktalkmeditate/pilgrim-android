// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.walk

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.walktalkmeditate.pilgrim.walk.WatchdogReceiver.Companion.keepsWatching

class WatchdogReceiverTest {
    private val hour = 3_600_000L

    @Test
    fun `it watches a silent walk for hours, and one with a tracker always`() {
        assertTrue(keepsWatching(isFgsAlive = false, lastSign = 0, now = 5 * hour))
        assertFalse(keepsWatching(isFgsAlive = false, lastSign = 0, now = 7 * hour))
        assertTrue("somebody rests for a night", keepsWatching(isFgsAlive = true, lastSign = 0, now = 12 * hour))
    }

    @Test
    fun `after a night of rest it still watches for hours`() {
        val lastSign = WatchdogReceiver.lastSign(place = 2 * hour, start = 0, seenAlive = 10 * hour)
        assertTrue(keepsWatching(isFgsAlive = false, lastSign = lastSign, now = 11 * hour))
        assertFalse(keepsWatching(isFgsAlive = false, lastSign = lastSign, now = 17 * hour))
    }
}
