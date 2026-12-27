// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.data.entity

/**
 * The four numbers a goshuin seal is drawn from, next to the route and the
 * start. The seal's hash reads them to the last decimal, so a walk that
 * moves between phones keeps its seal only if they move with it.
 */
data class SealNumbers(
    val distance: Double,
    val active: Double,
    val meditate: Double,
    val talk: Double,
)
