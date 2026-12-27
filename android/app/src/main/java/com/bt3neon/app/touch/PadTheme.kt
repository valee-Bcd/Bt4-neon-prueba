// Adapted from Dragon Rage (DFD / dfdx047), GNU AGPL-3.0, for BT3 Neon (32-bit): package renamed, the colours changed to violet.
// The original design and code are theirs; see NOTICE.md.
package com.bt3neon.app.touch

import android.graphics.Color
import com.bt3neon.app.data.Game

/**
 * Each game's look for the on-screen controller's Dragon style (1.1), with the launcher's colours: BT3 the gold of its
 * menus on dark violet buttons, a Dragon Ball for the stick; BT4 the cyan and violet of god ki on hexagons, a ki sphere
 * for the stick; BT2 a scouter's green on rings with its marks, the scouter's lens for the stick. Only the drawing
 * changes: the places, sizes and what a touch does are the same in the three games.
 */
class PadTheme(
    val icon: Int,          // the icons and arrows
    val iconHot: Int,       // the same, pressed
    val rim: Int,           // the buttons' edge
    val orbLight: Int,      // the button's light top left …
    val orbDark: Int,       // … and dark edge
    val orbLightOn: Int,    // the same, pressed
    val orbDarkOn: Int,
    val frame: Frame,
    val knob: Knob,
) {
    enum class Frame { ROUND, HEX, SCOUTER }
    enum class Knob { DRAGON_BALL, KI_SPHERE, SCOUTER_LENS }

    companion object {
        /** BT3 Neon's look: violet, whatever the game. */
        val VIOLET = PadTheme(
            icon = Color.rgb(214, 170, 255), iconHot = Color.rgb(244, 224, 255), rim = Color.rgb(176, 118, 255),
            orbLight = Color.rgb(92, 54, 150), orbDark = Color.rgb(20, 9, 42),
            orbLightOn = Color.rgb(156, 96, 236), orbDarkOn = Color.rgb(52, 22, 96),
            frame = Frame.HEX, knob = Knob.KI_SPHERE,
        )

        @Suppress("UNUSED_PARAMETER")
        fun of(game: Game): PadTheme = VIOLET
    }
}
