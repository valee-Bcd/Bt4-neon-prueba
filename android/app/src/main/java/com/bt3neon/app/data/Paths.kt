package com.bt3neon.app.data

import android.content.Context
import java.io.File

/**
 * Where everything lives (the layout the engine expects next to its program):
 *
 *   <root>/bt3_settings.txt      the engine's settings, `name=number` lines (EngineSettings)
 *   <root>/gamedata/disc/...     the disc's SLUS_216.78, BIN/ and DATA/ as they are (the engine reads the archives whole)
 *   <root>/textures/  saves/     texture packs and memory cards
 *   <root>/libbt3.so.dat .rel .mem   the engine's data lists (copied from the APK by EngineFiles)
 *
 * <root> is the app's folder on shared storage (Android/data/<package>/files), so a file manager can reach it.
 */
class Paths(context: Context) {
    val root: File = (context.getExternalFilesDir(null) ?: context.filesDir).also { it.mkdirs() }
    val gameData: File = File(root, "gamedata")
    val partData: File = File(root, "gamedata.part")
    val settings: File = File(root, "bt3_settings.txt")
    val textures: File = File(root, "textures")
    val saves: File = File(root, "saves")
    val installedMarker: File get() = File(gameData, ".installed")

    fun ensure() {
        textures.mkdirs()
        saves.mkdirs()
    }
}
