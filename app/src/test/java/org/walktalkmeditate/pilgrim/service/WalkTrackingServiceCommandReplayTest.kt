// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.service

import org.junit.Assert.assertEquals
import org.junit.Test
import org.walktalkmeditate.pilgrim.service.WalkTrackingService.WalkCommandAction

/**
 * After a kill the OS redelivers every start it ever delivered, the walk commands among them
 * (issue #256). Pins that a replayed command never touches the walk that is live now.
 */
class WalkTrackingServiceCommandReplayTest {

    @Test
    fun `a command from the walker acts on the walk being tracked`() {
        assertEquals(
            WalkCommandAction.Apply,
            WalkTrackingService.decideWalkCommandAction(redelivered = false, pipelineActive = true, walkInProgress = true),
        )
    }

    @Test
    fun `a command to a service the system stopped acts on the walk restored from Room`() {
        assertEquals(
            WalkCommandAction.Apply,
            WalkTrackingService.decideWalkCommandAction(redelivered = false, pipelineActive = false, walkInProgress = true),
        )
    }

    @Test
    fun `a command while a start is still landing is applied`() {
        assertEquals(
            WalkCommandAction.Apply,
            WalkTrackingService.decideWalkCommandAction(redelivered = false, pipelineActive = true, walkInProgress = false),
        )
    }

    @Test
    fun `a replayed command never touches the walk being tracked`() {
        assertEquals(
            WalkCommandAction.Ignore,
            WalkTrackingService.decideWalkCommandAction(redelivered = true, pipelineActive = true, walkInProgress = true),
        )
    }

    // The leak behind the deleted walk: the replay came before the start it was queued ahead of.
    @Test
    fun `a replayed command with no pipeline is dropped even with a walk in Room`() {
        assertEquals(
            WalkCommandAction.Stop,
            WalkTrackingService.decideWalkCommandAction(redelivered = true, pipelineActive = false, walkInProgress = true),
        )
    }

    @Test
    fun `a command with no walk stops the service`() {
        assertEquals(
            WalkCommandAction.Stop,
            WalkTrackingService.decideWalkCommandAction(redelivered = false, pipelineActive = false, walkInProgress = false),
        )
    }
}
