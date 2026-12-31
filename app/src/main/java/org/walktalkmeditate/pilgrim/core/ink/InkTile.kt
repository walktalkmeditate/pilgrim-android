// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import kotlin.math.PI
import kotlin.math.sin
import kotlinx.serialization.Serializable
import org.walktalkmeditate.pilgrim.core.emaki.smoothstep

/**
 * The walk as a picture scroll outside the app: what one update shows. Whoever
 * draws it decides nothing.
 *
 * Every measure is on a picture 1000 wide and 431 high.
 *
 * Ported from `Pilgrim/Models/Ink/InkTile.swift`.
 *
 * @property count goes up with every update, and [turn] with every scene.
 * @property left the scene that leaves with this update, while another comes, and [coming] the one that lies ready beside it.
 * @property x where the walker's feet are, and [from] where they were an update ago.
 * @property isBack the scroll rolls the other way, to the house.
 */
@Serializable
internal data class InkTile(
    val count: Int = 0,
    val turn: Int = 0,
    val scene: Scene = Scene(),
    val left: Scene? = null,
    val coming: Scene = Scene(),
    val x: Int = 290,
    val from: Int = 290,
    val figure: Figure = Figure.STANDING,
    val light: InkHomeLight = InkHomeLight.DAY,
    val isBack: Boolean = false,
) {
    enum class Kind { HOME, WATER, TREE, PINES, LANTERN, GATE, CLEARING }
    enum class Figure { WALKING, STANDING, SITTING, GREETING }
    enum class Visitor { HARE, FOX, DEER, CRANE }

    /**
     * What there is in a scene besides the walker.
     *
     * @property lights where somebody spoke.
     * @property mist how much of the clearing is hidden, from 1 to 0.
     */
    @Serializable
    data class Scene(val kind: Kind = Kind.HOME, val lights: List<Int> = emptyList(), val visitor: Visitor? = null, val mist: Double = 0.0)

    val isRolling: Boolean get() = left != null

    companion object {
        /** Where the red gate stands, and whoever has arrived. */
        const val GATE = 760

        /** How far down the trail is: even, and in the first scene from the door down to it. */
        fun trail(x: Double, kind: Kind): Double {
            val even = 352 + sin(x * 0.0063) * 9 * sin(x * PI / 1000)
            return if (kind == Kind.HOME) 312 + (even - 312) * smoothstep(205.0, 420.0, x) else even
        }
    }
}
