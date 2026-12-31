// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import java.text.Normalizer
import kotlin.math.max

/**
 * Looks for a word in everything that was written or said on the walks. All of
 * it stays in memory, and only for as long as it is dusk.
 *
 * Ported from `Pilgrim/Models/Ink/InkAsking.swift`.
 *
 * @param said what was written down of each walk's recordings, in the order they were made.
 */
internal class InkAsking(land: InkLand, said: Map<String, List<String>>) {
    /** @property sentence the one with the word in it, and [word] where it is. */
    data class Light(val place: InkLand.Place, val sentence: String, val word: IntRange)

    private class Leaf(val place: InkLand.Place, val texts: List<Plain>)

    private val leaves = land.places.filter { !it.walk.isReleased }.mapNotNull { place ->
        val texts = (listOfNotNull(place.walk.intention) + said[place.walk.id].orEmpty()).filter { it.isNotEmpty() }
        if (texts.isEmpty()) null else Leaf(place, texts.map(::Plain))
    }

    /** Oldest first, as the walks are. */
    fun lights(word: String): List<Light> {
        val wanted = word.trim()
        if (!isEnough(wanted)) return emptyList()
        val plain = Plain(wanted).plain
        if (plain.isEmpty()) return emptyList()
        return leaves.mapNotNull { leaf ->
            leaf.texts.firstNotNullOfOrNull { text ->
                text.find(plain)?.let { range ->
                    val (sentence, place) = sentence(range, text.text)
                    Light(leaf.place, sentence, place)
                }
            }
        }
    }

    /** Words that come back, of which the land knows at least two walks. The most frequent first. */
    fun suggestions(words: List<String>, most: Int = 3): List<String> =
        words.distinctBy { Plain(it).plain }.map { it to lights(it).size }.filter { it.second > 1 }.sortedByDescending { it.second }.take(most).map { it.first }

    /** Without capitals and accents, and from which letter of the [text] each of its own came. */
    private class Plain(val text: String) {
        val plain: String
        private val from: IntArray

        init {
            val letters = StringBuilder(text.length)
            val places = ArrayList<Int>(text.length)
            text.forEachIndexed { index, letter ->
                val folded = if (letter.code < 128) letter.lowercaseChar().toString() else Normalizer.normalize(letter.toString(), Normalizer.Form.NFKD).lowercase()
                for (part in folded) {
                    if (Character.getType(part) == Character.NON_SPACING_MARK.toInt()) continue
                    letters.append(part)
                    places += index
                }
            }
            plain = letters.toString()
            from = places.toIntArray()
        }

        fun find(word: String): IntRange? {
            val at = plain.indexOf(word)
            if (at < 0) return null
            var last = from[at + word.length - 1]
            // An accent that was written as a letter of its own stays with its letter.
            while (last + 1 < text.length && Character.getType(text[last + 1]) == Character.NON_SPACING_MARK.toInt()) last++
            return from[at]..last
        }
    }

    companion object {
        private const val ENDS = ".!?…\n。！？"

        /** One letter is a word only where words are written with one. */
        fun isEnough(word: String): Boolean = word.trim().let { trimmed -> trimmed.length > 1 || trimmed.any { it.code > 0x2E7F } }

        /** Enough around the [word] to remember it by, and never half a word. */
        fun sentence(word: IntRange, text: String, most: Int = 110): Pair<String, IntRange> {
            val first = (word.first - 1 downTo 0).firstOrNull { text[it] in ENDS }?.plus(1) ?: 0
            val last = (word.last + 1 until text.length).firstOrNull { text[it] in ENDS }?.let { if (text[it] == '\n') it else it + 1 } ?: text.length
            val room = max(12, (most - (word.last - word.first + 1)) / 2)
            var from = first
            var to = last
            var before = ""
            var after = ""
            if (word.first - from > room) {
                val near = word.first - room
                from = (near until word.first).firstOrNull { text[it].isWhitespace() } ?: near
                before = "…"
            }
            if (to - word.last - 1 > room) {
                val near = word.last + 1 + room
                to = (near - 1 downTo word.last + 1).firstOrNull { text[it].isWhitespace() } ?: near
                after = "…"
            }
            while (from < word.first && text[from].isWhitespace()) from++
            while (to > word.last + 1 && text[to - 1].isWhitespace()) to--
            val start = before.length + word.first - from
            return before + text.substring(from, to) + after to (start..start + word.last - word.first)
        }
    }
}
