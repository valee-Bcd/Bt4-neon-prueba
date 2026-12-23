package com.bt3neon.app.engine

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.system.Os
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.bt3neon.app.data.EngineSettings
import com.bt3neon.app.data.K
import com.bt3neon.app.data.Paths
import org.libsdl.app.SDLActivity

/**
 * The game: SDL's activity (its Java side comes from SDL3, copied into this project by port/tools/android32.py), started in
 * its own process, ":bt3", where loader.c (libmain.so) loads the BT3 engine. This class gives the engine what it needs in place
 * (its folder, the unpacked disc as BT3_DATA, the settings file) and puts BT3 Neon's controller over the picture.
 */
class GameActivity : SDLActivity() {
    private lateinit var paths: Paths
    private var pad: TouchPad? = null
    private val handler = Handler(Looper.getMainLooper())

    /** The controller steps aside while the engine's own menu is open (then the touches are the engine's). */
    private val watchMenu = object : Runnable {
        override fun run() {
            pad?.visibility = if (TouchBridge.menuOpen()) View.INVISIBLE else View.VISIBLE
            handler.postDelayed(this, 250)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        paths = Paths(this).also { it.ensure() }
        runCatching {
            Os.setenv("BT3_DATA", paths.gameData.absolutePath, true) // where the engine reads the disc's files (and writes its mods/)
            Os.setenv("BT3_SETTINGS", paths.settings.absolutePath, true)
        }
        runCatching { EngineFiles.install(this, paths) }
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        super.onCreate(savedInstanceState)
        // SDL could not load the engine: it shows its own dialog with the reason and made no surface
        if (mBrokenLibraries) return
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideBars()
        addPad()
    }

    override fun getLibraries(): Array<String> = arrayOf("SDL3", "main")

    /** What loader.c's SDL_main receives: the engine's folder, the app's native libraries, no custom GPU driver, Lite off, Tag Team off. */
    override fun getArguments(): Array<String> =
        arrayOf(paths.root.path, applicationInfo.nativeLibraryDir, "", "", "0", "0")

    /** SDL picks an orientation from the window's size when it is made; this game is always in landscape. */
    override fun setOrientationBis(w: Int, h: Int, resizable: Boolean, hint: String?) {
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    private fun addPad() {
        val layout = SDLActivity.getContentView() as? ViewGroup ?: return
        val s = EngineSettings(paths.settings)
        if (s.get(K.PAD_ON, 1) == 0) return
        val view = TouchPad(
            this,
            opacity = s.get(K.PAD_ALPHA, 70).coerceIn(10, 100) / 100f,
            sizeScale = s.get(K.PAD_SIZE, 100).coerceIn(60, 140) / 100f,
            onMenu = {
                // the engine opens its own menu on the back key
                SDLActivity.onNativeKeyDown(KeyEvent.KEYCODE_BACK)
                SDLActivity.onNativeKeyUp(KeyEvent.KEYCODE_BACK)
            },
        )
        layout.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        pad = view
    }

    private fun hideBars() {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        c.hide(WindowInsetsCompat.Type.systemBars())
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !mBrokenLibraries) hideBars()
    }

    override fun onResume() {
        super.onResume()
        handler.post(watchMenu)
    }

    override fun onPause() {
        handler.removeCallbacks(watchMenu)
        TouchBridge.setPad(0, 128, 128, 128, 128)
        super.onPause()
    }
}
