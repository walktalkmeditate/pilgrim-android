// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.audio

/**
 * One of the players in `:tracker` that hold audio focus side by side.
 * After a call Android gives the focus back only to its newest holder, so
 * whichever player hears of it passes it on to the other.
 */
interface SharedFocusPlayer {

    /** Called on the main thread when a call or another app is done and Android gives this player its focus back, not after a mere dip. */
    var onFocusBack: () -> Unit

    /** Android gave the focus back to the other player: whatever a call silenced here sounds again. */
    fun focusIsBack()
}
