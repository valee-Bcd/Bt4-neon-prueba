package com.bt3neon.app.engine

/**
 * The on-screen controller's way into the engine. The functions are in libmain.so (android/app/src/main/cpp/loader.c), which SDL
 * loads in the game's process; their names there are made from this class's name, so it must stay in this package.
 */
object TouchBridge {
    /** Player 1's buttons (PS2 bits, 1 = pressed) and sticks (0..255, 128 = centre). */
    @JvmStatic external fun nativeSetPad(buttons: Int, lx: Int, ly: Int, rx: Int, ry: Int)

    /** A tap between the controls, in window pixels. */
    @JvmStatic external fun nativeTap(x: Int, y: Int)

    /** The engine's own window (its settings) is open. */
    @JvmStatic external fun nativeMenuOpen(): Boolean

    fun setPad(buttons: Int, lx: Int, ly: Int, rx: Int, ry: Int) {
        try {
            nativeSetPad(buttons, lx, ly, rx, ry)
        } catch (e: UnsatisfiedLinkError) {
        }
    }

    fun tap(x: Int, y: Int) {
        try {
            nativeTap(x, y)
        } catch (e: UnsatisfiedLinkError) {
        }
    }

    fun menuOpen(): Boolean = try {
        nativeMenuOpen()
    } catch (e: UnsatisfiedLinkError) {
        false
    }
}

/** The PS2 pad's buttons as the engine's pad buffer has them. */
object Ps2 {
    const val SELECT = 0x0001
    const val START = 0x0008
    const val UP = 0x0010
    const val RIGHT = 0x0020
    const val DOWN = 0x0040
    const val LEFT = 0x0080
    const val L2 = 0x0100
    const val R2 = 0x0200
    const val L1 = 0x0400
    const val R1 = 0x0800
    const val TRIANGLE = 0x1000
    const val CIRCLE = 0x2000
    const val CROSS = 0x4000
    const val SQUARE = 0x8000
}
