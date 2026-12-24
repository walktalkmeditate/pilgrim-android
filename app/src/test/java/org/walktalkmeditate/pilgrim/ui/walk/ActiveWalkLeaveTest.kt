// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.walk

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The Leave-confirm action ([performLeaveWalk]), before a walk and during one.
 */
class ActiveWalkLeaveTest {

    private val calls = mutableListOf<String>()

    private fun leave(walkInProgress: Boolean) = performLeaveWalk(
        walkInProgress = walkInProgress,
        discardWalk = { calls += "discard" },
        leaveScreen = { calls += "leave" },
    )

    // A discard sent with no walk to discard stayed queued for redelivery, and deleted the next walk after a kill.
    @Test
    fun `leaving before a walk starts goes back without discarding anything`() {
        leave(walkInProgress = false)
        assertEquals(listOf("leave"), calls)
    }

    // Going back while the walk was still live made the Path screen send the walker into a new pre-walk screen.
    @Test
    fun `leaving a walk discards it and waits for it to end before going back`() {
        leave(walkInProgress = true)
        assertEquals(listOf("discard"), calls)
    }
}
