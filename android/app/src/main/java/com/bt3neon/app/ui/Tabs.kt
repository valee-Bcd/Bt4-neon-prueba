package com.bt3neon.app.ui

import android.app.AlertDialog
import android.content.Context
import android.view.Gravity
import android.view.View
import java.io.File
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import com.bt3neon.app.data.EngineSettings
import com.bt3neon.app.data.Installer
import com.bt3neon.app.data.K
import com.bt3neon.app.data.Paths
import com.bt3neon.app.data.Preset
import com.bt3neon.app.touch.Haptic
import com.bt3neon.app.touch.TouchLayout
import com.bt3neon.app.touch.TouchMode
import com.bt3neon.app.touch.TouchStore
import kotlin.math.roundToInt

/** Who made this version: change it to your name. */
const val AUTHOR = "Valee"

/** Where this version's source code is published (the AGPL-3.0 asks for it when the app is distributed): fill it in. */
const val SOURCE_URL = ""

private fun Context.page(vararg blocks: View): ScrollView = ScrollView(this).apply {
    isFillViewport = true
    val col = vertical().apply { setPadding(dp(16), dp(16), dp(16), dp(24)) }
    for (b in blocks) col.addView(b)
    addView(col, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
}

private fun Context.heading(title: String, info: String): View = vertical().apply {
    setPadding(dp(4), 0, dp(4), dp(14))
    addView(text(title, 26f, Neon.TEXT, true))
    addView(text(info, 13f, Neon.MUTED))
}

// ---------------------------------------------------------------------------------------------------------- settings

/** The settings page. Every change is saved at once; the engine reads the file when the game starts. */
fun Context.settingsPage(paths: Paths, settings: EngineSettings, installer: Installer, onDataRemoved: () -> Unit): View {
    val holder = ScrollView(this).apply { isFillViewport = true }

    val touch = TouchStore(File(paths.root, "touch"))

    fun build() {
        settings.load()
        val scale4 = intArrayOf(2, 3, 4, 6, 8)
        val look = settings.get(K.LOOK, 0)

        val presets = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, dp(4)) }
        val presetRow = android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(presets) }
        for (p in Preset.values()) {
            presets.addView(pill(p.title) {
                p.apply(settings)
                settings.save()
                build()
                android.widget.Toast.makeText(this, "${p.title}: ${p.info}", android.widget.Toast.LENGTH_LONG).show()
            }.apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(8) } })
        }

        val performance = card(
            "Rendimiento",
            text("Perfiles rápidos", 15f),
            presetRow,
            segmented(
                "Salto de cuadros", "Calcula el juego completo pero dibuja menos imágenes. Auto: solo cuando el celular se atrasa.",
                listOf("Apagado", "1", "2", "3", "Auto"), settings.get(K.SKIP, 4).coerceIn(0, 4),
            ) { settings.set(K.SKIP, it); settings.save() },
            segmented(
                "Resolución interna", "Menos resolución = más fluido.",
                listOf("0.5x", "0.75x", "1x", "1.5x", "2x"), scale4.indexOf(settings.get(K.SCALE4, 4)).coerceAtLeast(0),
            ) { settings.set(K.SCALE4, scale4[it]); settings.save() },
            switchRow("Modo ligero", "Hilo de dibujo aparte y menos pasadas de brillo (para GPU débiles).", settings.get(K.LITE, 0) != 0) {
                settings.set(K.LITE, if (it) 1 else 0); settings.save()
            },
            switchRow("Movimiento suave", "Imágenes intermedias (60 por segundo). Pide más a la GPU.", settings.get(K.INTERP, 0) != 0) {
                settings.set(K.INTERP, if (it) 1 else 0); settings.save()
            },
        )

        val visuals = card(
            "Gráficos y efectos",
            switchRow("Sombras de los personajes", "La sombra en el suelo bajo cada luchador.", look and 1 == 0) {
                settings.set(K.LOOK, if (it) settings.get(K.LOOK, 0) and 1.inv() else settings.get(K.LOOK, 0) or 1); settings.save()
            },
            switchRow("Personajes planos", "Sin capa de sombreado: colores lisos y mucho menos trabajo para la GPU.", look and 2 != 0) {
                settings.set(K.LOOK, if (it) settings.get(K.LOOK, 0) or 2 else settings.get(K.LOOK, 0) and 2.inv()); settings.save()
            },
            switchRow("Contornos", "", !settings.bit(K.FX_OFF, 1)) { settings.setBit(K.FX_OFF, 1, !it); settings.save() },
            switchRow("Tinte translúcido", "Al pasar detrás de algo.", !settings.bit(K.FX_OFF, 2)) { settings.setBit(K.FX_OFF, 2, !it); settings.save() },
            switchRow("Tinte de profundidad", "", !settings.bit(K.FX_OFF, 4)) { settings.setBit(K.FX_OFF, 4, !it); settings.save() },
            switchRow("Brillo (glow)", "Auras y energía brillantes.", !settings.bit(K.FX_OFF, 8)) { settings.setBit(K.FX_OFF, 8, !it); settings.save() },
            switchRow("Desenfoque", "Fondos y profundidad de campo.", !settings.bit(K.FX_OFF, 16)) { settings.setBit(K.FX_OFF, 16, !it); settings.save() },
            switchRow("Texturas personalizadas", "Paquetes de texturas en la carpeta textures/.", settings.get(K.TEXTURE_PACK, 0) != 0) {
                settings.set(K.TEXTURE_PACK, if (it) 1 else 0); settings.save()
            },
            segmented("Filtro de pantalla", "", listOf("Bilineal", "Nítido", "FXAA"), settings.get(K.FILTER, 0).coerceIn(0, 2)) {
                settings.set(K.FILTER, it); settings.save()
            },
            segmented("API gráfica", "OpenGL ES es la opción segura en celulares viejos.", listOf("OpenGL ES", "Vulkan"), if (settings.get(K.GPU_API, 1) == 1) 0 else 1) {
                settings.set(K.GPU_API, if (it == 0) 1 else 0); settings.save()
            },
        )

        var tc = touch.load()
        val controls = card(
            "Controles táctiles",
            switchRow("Mostrar los controles", "Si usás un joystick físico, apagalos.", tc.mode != TouchMode.OFF) {
                tc = tc.copy(mode = if (it) TouchMode.ALWAYS else TouchMode.OFF); touch.save(tc)
            },
            segmented("Distribución", "Del juego: botones de las acciones de BT3. Clásica: el control de consola.", listOf("Del juego", "Clásica"), if (tc.layout == TouchLayout.CLASSIC) 1 else 0) {
                tc = tc.copy(layout = if (it == 1) TouchLayout.CLASSIC else TouchLayout.MOBILE); touch.save(tc)
            },
            sliderRow("Opacidad", 10, 100, tc.opacity.coerceIn(10, 100), "%") { tc = tc.copy(opacity = it); touch.save(tc) },
            sliderRow("Tamaño", 60, 140, (tc.scale * 100).roundToInt().coerceIn(60, 140), "%") { tc = tc.copy(scale = it / 100f); touch.save(tc) },
            segmented("Vibración", "", listOf("Apagada", "Suave", "Fuerte"), tc.haptic.ordinal.coerceIn(0, 2)) {
                tc = tc.copy(haptic = Haptic.entries[it]); touch.save(tc)
            },
            text("Para mover o cambiar el tamaño de cada botón: abrí el juego y tocá el botón de opciones de los controles → Editar la distribución.", 12f, Neon.MUTED)
                .apply { setPadding(0, dp(8), 0, dp(6)) },
        )

        val sound = card(
            "Sonido e idioma",
            sliderRow("Música", 0, 200, settings.get(K.MUSIC, 100).coerceIn(0, 200), "%") { settings.set(K.MUSIC, it); settings.save() },
            sliderRow("Efectos y voces", 0, 200, settings.get(K.EFFECTS, 100).coerceIn(0, 200), "%") { settings.set(K.EFFECTS, it); settings.save() },
            segmented("Idioma del menú del juego", "El de los textos del disco depende de tu ISO.", listOf("English", "Português", "Español"), settings.get(K.LANG, 2).coerceIn(0, 2)) {
                settings.set(K.LANG, it); settings.save()
            },
        )

        val state = installer.state()
        val data = card(
            "Datos del juego",
            switchRow("Registro detallado", "El motor anota más datos (para reportar un cierre o una pantalla negra).", File(paths.root, "bt3_env.txt").exists()) { on ->
                val f = File(paths.root, "bt3_env.txt")
                if (on) f.writeText("BT3_WATCHDOG=1\nBT3_GS_VERBOSE=1\n") else f.delete()
            },
            text(
                if (state.installed) "Instalado: ${state.files} archivos · ${state.megabytes} MB" + (if (state.modified) " · imagen modificada" else "") else "Todavía no importaste tu ISO.",
                13f, Neon.MUTED,
            ).apply { setPadding(0, dp(8), 0, dp(10)) },
            pill("Borrar los datos instalados") {
                AlertDialog.Builder(this)
                    .setTitle("¿Borrar los datos?")
                    .setMessage("Se borra el juego desempaquetado (los guardados y los ajustes se quedan). Para volver a jugar tenés que importar la ISO otra vez.")
                    .setPositiveButton("Borrar") { _, _ -> installer.uninstall(); onDataRemoved() }
                    .setNegativeButton("Cancelar", null)
                    .show()
            }.apply { setPadding(dp(16), dp(11), dp(16), dp(11)) },
        )

        holder.removeAllViews()
        val col = vertical().apply { setPadding(dp(16), dp(16), dp(16), dp(24)) }
        col.addView(heading("Ajustes", "Se guardan solos y se aplican al empezar la partida."))
        for (c in listOf(performance, visuals, controls, sound, data)) col.addView(c)
        holder.addView(col, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    build()
    return holder
}

// ---------------------------------------------------------------------------------------------------------- mods

/** The Mods tab: a place for them, with nothing working yet (they arrive in a later update). */
fun Context.modsPage(): View = page(
    heading("Mods", "Próximamente"),
    card(
        "Gestor de mods",
        text("Acá vas a poder activar y desactivar mods, instalar paquetes de texturas, escenarios y canciones, y cargar scripts.", 14f, Neon.TEXT)
            .apply { setPadding(0, dp(10), 0, dp(6)) },
        text("Esta pestaña todavía no hace nada: la compatibilidad con mods llega en una actualización futura.", 13f, Neon.WARN)
            .apply { setPadding(0, dp(4), 0, dp(10)) },
    ),
    card(
        "Vista previa",
        switchRow("Paquetes de texturas", "En desarrollo", false) {}.apply { alpha = 0.4f; isEnabled = false; disable(this) },
        switchRow("Escenarios extra", "En desarrollo", false) {}.apply { alpha = 0.4f; disable(this) },
        switchRow("Canciones extra", "En desarrollo", false) {}.apply { alpha = 0.4f; disable(this) },
        switchRow("Scripts", "En desarrollo", false) {}.apply { alpha = 0.4f; disable(this) },
    ),
)

private fun disable(v: View) {
    v.isEnabled = false
    if (v is ViewGroup) for (i in 0 until v.childCount) disable(v.getChildAt(i))
}

// ---------------------------------------------------------------------------------------------------------- about

fun Context.aboutPage(): View {
    val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "?"
    fun item(title: String, body: String): View = vertical().apply {
        setPadding(0, dp(8), 0, dp(6))
        addView(text(title, 15f, Neon.TEXT, true))
        addView(text(body, 13f, Neon.MUTED))
    }
    return page(
        vertical().apply {
            setPadding(dp(4), 0, dp(4), dp(14))
            addView(text("BT3 NEON", 28f, Neon.BLUE, true).apply { letterSpacing = 0.12f })
            addView(text("Budokai Tenkaichi 3 para Android de 32 bits · versión $version", 13f, Neon.MUTED))
        },
        card(
            "Hecho por",
            item(AUTHOR, "Port a Android de 32 bits, interfaz violeta, ajustes y modos de rendimiento."),
        ),
        card(
            "Esta app es una base de",
            item("Dragon Rage — DFD (dfdx047)", "La app de Android, el diseño de los controles táctiles y la capa de plataforma del motor (carga, dibujo y entrada). Este proyecto parte de ese trabajo."),
            item("Tenkaichi3Decomp — z3xox", "La decompilación de Budokai Tenkaichi 3 y su port de PC: el código del juego que corre en el motor."),
        ),
        card(
            "Licencia",
            item("GNU AGPL-3.0", "Esta aplicación es software libre. Si la distribuís, tenés que publicar su código fuente con la misma licencia y conservar estos créditos."),
            item("Código fuente", if (SOURCE_URL.isEmpty()) "(todavía sin publicar)" else SOURCE_URL),
        ),
        card(
            "Bibliotecas",
            text("SDL3 · Dear ImGui · miniaudio · Lua · astcenc · xBRZ · miniz · monocypher · xxHash · y otras (port/third_party). Cada una con su licencia.", 13f, Neon.MUTED)
                .apply { setPadding(0, dp(8), 0, dp(6)) },
        ),
        card(
            "Aviso",
            text(
                "No incluye ningún dato del juego: necesitás tu propia copia de Budokai Tenkaichi 3 (USA, SLUS-21678). Dragon Ball y Budokai Tenkaichi son marcas de sus dueños; esta app no está afiliada a ellos.",
                13f, Neon.MUTED,
            ).apply { setPadding(0, dp(8), 0, dp(6)) },
        ),
    )
}

@Suppress("unused")
private val keepGravity = Gravity.CENTER
