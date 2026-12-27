package com.bt3neon.app.engine

import android.content.Context
import com.bt3neon.app.data.Paths
import java.io.File

/**
 * What the engine finds beside itself in its working folder, copied from the APK's assets (put there by
 * port/tools/android32.py): the lists of the game's data tables (libbt3.so.dat, .rel, .mem: the names the loader and
 * plat_mem.c read them by) and the files the engine reads (fonts, tbo/ui), copied again whenever the app is updated.
 */
object EngineFiles {
    private const val BASE = ""

    fun install(context: Context, paths: Paths) {
        for (name in listOf("libbt3.so.dat", "libbt3.so.rel", "libbt3.so.mem")) {
            runCatching {
                val bytes = context.assets.open(BASE + name).use { it.readBytes() }
                val out = File(paths.root, name)
                if (!out.exists() || out.length() != bytes.size.toLong() || !out.readBytes().contentEquals(bytes)) out.writeBytes(bytes)
            }
        }
        val stamp = File(paths.root, ".engine-files")
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString() }.getOrDefault("0")
        if (!stamp.exists() || stamp.readText() != version) {
            runCatching {
                copyTree(context, "engine", paths.root, "engine")
                stamp.writeText(version)
            }
        }
    }

    private fun copyTree(context: Context, path: String, into: File, base: String) {
        val names = context.assets.list(path).orEmpty()
        if (names.isEmpty()) { // a file
            if (path == base) return
            val out = File(into, path.removePrefix("$base/"))
            out.parentFile?.mkdirs()
            context.assets.open(path).use { input -> out.outputStream().use { input.copyTo(it) } }
            return
        }
        for (n in names) copyTree(context, "$path/$n", into, base)
    }
}
