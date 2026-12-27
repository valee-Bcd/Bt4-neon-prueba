package com.bt3neon.app.data

import java.io.File

/**
 * The engine's settings file (bt4/port/src/plat_settings.c): `name=number` lines (names of a-z, 0-9 and _, at most 23
 * characters), then the few text settings as `name="text"`. The launcher writes it before the game starts; the engine
 * reads it at start. Lines this class does not understand (the text settings) are kept as they are.
 */
class EngineSettings(private val file: File) {
    private val values = LinkedHashMap<String, Int>()
    private val texts = ArrayList<String>()

    init {
        load()
    }

    fun load() {
        values.clear()
        texts.clear()
        if (!file.exists()) return
        for (raw in runCatching { file.readLines() }.getOrDefault(emptyList())) {
            val line = raw.trim()
            val m = NUMBER.matchEntire(line)
            if (m != null) {
                values[m.groupValues[1]] = m.groupValues[2].toIntOrNull() ?: continue
            } else if (line.contains("=\"")) {
                texts += line
            }
        }
    }

    fun has(name: String): Boolean = values.containsKey(name)

    fun get(name: String, default: Int): Int = values[name] ?: default

    fun set(name: String, value: Int) {
        require(name.length <= 23) { "setting name too long: $name" }
        values[name] = value
    }

    /** One bit of a setting that holds flags. */
    fun bit(name: String, mask: Int, default: Int = 0): Boolean = (get(name, default) and mask) != 0

    fun setBit(name: String, mask: Int, on: Boolean, default: Int = 0) {
        val now = get(name, default)
        set(name, if (on) now or mask else now and mask.inv())
    }

    fun save() {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(buildString {
            for ((k, v) in values) append(k).append('=').append(v).append('\n')
            for (t in texts) append(t).append('\n')
        })
        if (!tmp.renameTo(file)) {
            file.writeText(tmp.readText())
            tmp.delete()
        }
    }

    companion object {
        private val NUMBER = Regex("^([a-z0-9_]{1,23})=(-?\\d+)$")
    }
}

/** The settings names (some are the engine's own, the ones starting with bt4_ are this app's). */
object K {
    const val SKIP = "bt4_skip"            // frame skip: 0 off, 1..3 skip that many of every N+1 pictures, 4 automatic
    const val LOOK = "bt4_look"            // bit 1: no ground shadows under the fighters; bit 2: flat fighters (no toon layer)
    const val PAD_ON = "bt4_pad_on"        // on-screen controls: 1 shown (default)
    const val PAD_ALPHA = "bt4_pad_alpha"  // their opacity, 10..100 %
    const val PAD_SIZE = "bt4_pad_size"    // their size, 60..140 %
    const val SCALE4 = "scale4"            // internal resolution in quarters: 2 = 0.5x, 3 = 0.75x, 4 = 1x, 6 = 1.5x, 8 = 2x
    const val FX_OFF = "fx_off"            // bits of effects that are OFF: 1 outline, 2 see-through tint, 4 depth tint, 8 glow, 16 blur
    const val GPU_API = "gpu_api"          // 0 Vulkan, 1 OpenGL ES
    const val LITE = "dr_lite"             // light mode for weak GPUs
    const val INTERP = "interp"            // smooth motion (in-between pictures): 0 off
    const val TEXTURE_PACK = "texture_pack"
    const val FILTER = "filter"            // 0 bilinear, 1 sharp bilinear, 2 FXAA
    const val FRAG_DEPTH = "frag_depth"    // precise depth: 0 faster
    const val LANG = "dr_lang"             // the engine menu's language: 0 English, 1 Portuguese, 2 Spanish
    const val MUSIC = "music"
    const val EFFECTS = "effects"
    const val CFG = "bt4_cfg"              // version of the launcher's defaults already applied (2: the "Menús" preset)
}

/** Ready-made sets of settings. */
enum class Preset(val title: String, val info: String) {
    MENUS("Menús", "Para empezar: 0.5x, sin efectos ni sombras, personajes planos. Lo más liviano posible"),
    SAVER("Ahorro", "Lo más fluido posible: 0.75x, sin brillo ni desenfoque ni sombras"),
    BALANCED("Equilibrado", "1x, contornos y tintes, sin desenfoque"),
    QUALITY("Calidad", "1.5x con todos los efectos y movimiento suave"),
    FLAT("Plano", "El máximo de rendimiento: personajes planos, sin sombras ni efectos");

    fun apply(s: EngineSettings) {
        when (this) {
            MENUS -> set(s, scale4 = 2, fxOff = 31, lite = 1, interp = 0, skip = 4, look = 3, texturePack = 0)
            SAVER -> set(s, scale4 = 3, fxOff = 8 or 16 or 4, lite = 1, interp = 0, skip = 4, look = 1, texturePack = 0)
            BALANCED -> set(s, scale4 = 4, fxOff = 16, lite = 0, interp = 0, skip = 4, look = 0, texturePack = 1)
            QUALITY -> set(s, scale4 = 6, fxOff = 0, lite = 0, interp = 1, skip = 0, look = 0, texturePack = 1)
            FLAT -> set(s, scale4 = 3, fxOff = 31, lite = 1, interp = 0, skip = 4, look = 3, texturePack = 0)
        }
    }

    private fun set(s: EngineSettings, scale4: Int, fxOff: Int, lite: Int, interp: Int, skip: Int, look: Int, texturePack: Int) {
        s.set(K.SCALE4, scale4)
        s.set(K.FX_OFF, fxOff)
        s.set(K.LITE, lite)
        s.set(K.INTERP, interp)
        s.set(K.SKIP, skip)
        s.set(K.LOOK, look)
        s.set(K.TEXTURE_PACK, texturePack)
        s.set(K.FRAG_DEPTH, if (this == QUALITY) 1 else 0)
    }

    companion object {
        /** First start, and the first one after an update that changes the defaults: the lightest settings (menus first, fights later). */
        fun firstRun(s: EngineSettings) {
            if (s.get(K.CFG, 0) >= 2) return
            MENUS.apply(s)
            if (!s.has(K.GPU_API)) s.set(K.GPU_API, 1)
            if (!s.has(K.LANG)) s.set(K.LANG, 2)
            if (!s.has(K.PAD_ON)) {
                s.set(K.PAD_ON, 1)
                s.set(K.PAD_ALPHA, 70)
                s.set(K.PAD_SIZE, 100)
            }
            s.set(K.CFG, 2)
            s.save()
        }
    }
}
