// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

/**
 * The moons as they were when a screen opened
 * (`Pilgrim/Models/Emaki/EmakiStudio.swift:5-21@6b112a5`).
 *
 * @property edition see [EmakiShelf.edition].
 * @property shared walks with a page that can still be opened.
 * @property colors two colors for each photo that was looked at before.
 */
internal class EmakiRoll(
    val book: EmakiBook,
    val edition: Int,
    val shared: Set<String> = emptySet(),
    val colors: Map<String, List<List<Double>>> = emptyMap(),
) {
    data class Place(val leaf: EmakiBook.Leaf, val owner: EmakiOwner)

    fun leaf(moon: Int): EmakiBook.Leaf? = book.leaves.firstOrNull { it.moon == moon }

    /** The moon a walk belongs to, and which part of its painting is that walk's. */
    fun place(walk: String): Place? {
        val index = book.walks.indexOfFirst { it.id == walk }
        val leaf = book.leaves.firstOrNull { index in it.range } ?: return null
        val people = book.people(leaf)
        val kept = people.kept.indexOfFirst { it.id == walk }
        if (kept >= 0) return Place(leaf, EmakiOwner.Walk(kept))
        val released = people.released.indexOfFirst { it.id == walk }
        return if (released >= 0) Place(leaf, EmakiOwner.Released(released)) else null
    }

    fun walk(leaf: EmakiBook.Leaf, owner: EmakiOwner): EmakiWalk? {
        val people = book.people(leaf)
        return when (owner) {
            is EmakiOwner.Walk -> people.kept.getOrNull(owner.index)
            is EmakiOwner.Released -> people.released.getOrNull(owner.index)
        }
    }
}
