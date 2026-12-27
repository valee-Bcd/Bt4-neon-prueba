package com.bt3neon.app

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Typeface
import java.io.File
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import com.bt3neon.app.data.EngineSettings
import com.bt3neon.app.data.InstallError
import com.bt3neon.app.data.Installer
import com.bt3neon.app.data.Paths
import com.bt3neon.app.data.Preset
import com.bt3neon.app.data.Progress
import com.bt3neon.app.engine.GameActivity
import com.bt3neon.app.ui.Neon
import com.bt3neon.app.ui.NeonButton
import com.bt3neon.app.ui.aboutPage
import com.bt3neon.app.ui.dp
import com.bt3neon.app.ui.modsPage
import com.bt3neon.app.ui.pill
import com.bt3neon.app.ui.rounded
import com.bt3neon.app.ui.settingsPage
import com.bt3neon.app.ui.text

/**
 * BT3 Neon's launcher: four tabs. JUGAR imports the player's disc image once (a first-time screen), then is the glowing blue JUGAR
 * button; AJUSTES holds the performance and look options; MODS is the place for mods (not working yet); ACERCA DE has the credits.
 */
class MainActivity : Activity() {
    private lateinit var paths: Paths
    private lateinit var settings: EngineSettings
    private lateinit var installer: Installer
    private lateinit var content: FrameLayout
    private lateinit var tabViews: List<TextView>
    private var tab = 0

    private var installing = false
    private var progress: Progress? = null
    private var failure: String? = null
    private var progressBar: ProgressBar? = null
    private var progressStep: TextView? = null
    private var progressDetail: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        paths = Paths(this).also { it.ensure() }
        settings = EngineSettings(paths.settings)
        Preset.firstRun(settings)
        installer = Installer(this, paths)

        content = FrameLayout(this)
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(0xFF0F0820.toInt())
        }
        val names = listOf("JUGAR", "AJUSTES", "MODS", "ACERCA DE")
        tabViews = names.mapIndexed { i, name ->
            text(name, 12f, Neon.MUTED, true).apply {
                gravity = Gravity.CENTER
                letterSpacing = 0.1f
                setPadding(0, dp(16), 0, dp(16))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { show(i) }
            }
        }
        tabViews.forEach { bar.addView(it) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Neon.BG)
            addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        setContentView(root)
        show(0)
    }

    private fun show(index: Int) {
        tab = index
        tabViews.forEachIndexed { i, v ->
            v.setTextColor(if (i == index) Neon.BLUE else Neon.MUTED)
            v.background = if (i == index) rounded(0x15B86BFF, 0).also { } else null
        }
        progressBar = null; progressStep = null; progressDetail = null
        content.removeAllViews()
        val page: View = when (index) {
            0 -> playPage()
            1 -> settingsPage(paths, settings, installer) { show(0) }
            2 -> modsPage()
            else -> aboutPage()
        }
        content.addView(page, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    // ---- JUGAR -----------------------------------------------------------------------------------------------------

    private fun playPage(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(40), dp(24), dp(24))
        }
        col.addView(text("BT3 NEON", 34f, Neon.TEXT, true).apply { letterSpacing = 0.14f; gravity = Gravity.CENTER })
        col.addView(text("BUDOKAI TENKAICHI 3 · 32 BITS", 12f, Neon.BLUE, true).apply {
            letterSpacing = 0.2f
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(36))
        })
        val state = installer.state()
        when {
            installing -> {
                val p = progress
                col.addView(text("Importando tu ISO", 20f, Neon.TEXT, true).apply { gravity = Gravity.CENTER })
                col.addView(text("Puede tardar varios minutos. No cierres la app.", 13f, Neon.MUTED).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(6), 0, dp(24))
                })
                val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = 1000
                    progress = ((p?.fraction ?: 0f) * 1000).toInt()
                    progressTintList = android.content.res.ColorStateList.valueOf(Neon.BLUE)
                }
                val step = text(p?.step.orEmpty(), 15f, Neon.TEXT, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(14), 0, dp(2)) }
                val detail = text(p?.detail.orEmpty(), 12f, Neon.MUTED).apply { gravity = Gravity.CENTER }
                col.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                col.addView(step)
                col.addView(detail)
                progressBar = bar; progressStep = step; progressDetail = detail
            }
            state.installed -> {
                val play = NeonButton(this, "JUGAR")
                play.setOnClickListener { startGame() }
                col.addView(play, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(130)))
                col.addView(text("Datos listos · ${state.files} archivos · ${state.megabytes} MB" + (if (state.modified) " · imagen modificada" else ""), 12f, Neon.MUTED).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(18), 0, 0)
                })
                val freeMb = paths.root.usableSpace shr 20
                if (freeMb < 1024) {
                    col.addView(text("Poco espacio libre ($freeMb MB): liberá almacenamiento para que el juego pueda guardar.", 12f, Neon.WARN).apply {
                        gravity = Gravity.CENTER
                        setPadding(dp(12), dp(10), dp(12), 0)
                    })
                }
                col.addView(pill("Ver registro del juego") { showLog() }.apply {
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = dp(24)
                    }
                })
                col.addView(text("Con el juego abierto, el botón MENU de arriba o la tecla Atrás abren el menú del motor.", 12f, Neon.MUTED).apply {
                    gravity = Gravity.CENTER
                    setPadding(dp(12), dp(10), dp(12), 0)
                })
            }
            else -> {
                col.addView(text("Primera vez", 20f, Neon.TEXT, true).apply { gravity = Gravity.CENTER })
                col.addView(text(
                    "Importá tu ISO de Budokai Tenkaichi 3 (USA, SLUS-21678). Se hace una sola vez; después solo vas a ver JUGAR.",
                    14f, Neon.MUTED,
                ).apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, dp(24)) })
                val import = NeonButton(this, "IMPORTAR ISO")
                import.setOnClickListener { pickIso() }
                col.addView(import, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(130)))
                failure?.let {
                    col.addView(text(it, 14f, Neon.WARN).apply { gravity = Gravity.CENTER; setPadding(dp(8), dp(20), dp(8), 0) })
                }
                col.addView(text("Hace falta una ISO normal de PS2 (no .bin/.cue ni .chd) y unos 6 GB libres.", 12f, Neon.MUTED).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(20), 0, 0)
                })
            }
        }
        return ScrollView(this).apply {
            isFillViewport = true
            addView(col, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun startGame() {
        settings.load()
        startActivity(Intent(this, GameActivity::class.java))
    }

    private fun pickIso() {
        failure = null
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQ_ISO)
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode == REQ_ISO && resultCode == RESULT_OK && uri != null) importIso(uri)
    }

    private fun importIso(uri: Uri) {
        installing = true
        failure = null
        progress = Progress("Preparando", 0f, "")
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        show(0)
        Thread {
            try {
                installer.install(uri) { p -> runOnUiThread { progress = p; updateProgress() } }
                runOnUiThread { finishImport(null) }
            } catch (e: InstallError) {
                runOnUiThread { finishImport(e.message ?: "No se pudo importar la ISO.") }
            } catch (e: Throwable) {
                runOnUiThread { finishImport("Error inesperado: ${e.javaClass.simpleName} ${e.message ?: ""}") }
            }
        }.start()
    }

    private fun finishImport(error: String?) {
        installing = false
        failure = error
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (tab == 0) show(0)
        if (error == null) {
            AlertDialog.Builder(this).setTitle("Listo").setMessage("La ISO se importó bien. Ya podés tocar JUGAR.").setPositiveButton("OK", null).show()
        }
    }

    private fun updateProgress() {
        val p = progress ?: return
        progressBar?.progress = (p.fraction * 1000).toInt()
        progressStep?.text = p.step
        progressDetail?.text = p.detail
    }

    /** The engine's log of its last runs (loader.c writes it): what to send when the game closes by itself. */
    private fun showLog() {
        val file = listOf("bt3_log.txt", "bt3_log.1.txt", "bt3_log.2.txt").map { File(paths.root, it) }.firstOrNull { it.exists() && it.length() > 0 }
        val body = if (file == null) "Todavía no hay registro: tocá JUGAR una vez y volvé acá." else lowMapsOnly(file.readText()).takeLast(40000)
        val view = TextView(this).apply {
            text = body
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(Neon.TEXT)
            setTextIsSelectable(true)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        val scroll = ScrollView(this).apply { addView(view) }
        AlertDialog.Builder(this)
            .setTitle(file?.name ?: "Registro")
            .setView(scroll)
            .setPositiveButton("Compartir") { _, _ ->
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, body)
                }
                startActivity(Intent.createChooser(send, "Compartir registro"))
            }
            .setNeutralButton("Copiar") { _, _ ->
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("registro", body))
            }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    /** The engine's log has the whole memory map in it; only the lines below 0x30000000 (where the game's fixed regions go) matter. */
    private fun lowMapsOnly(text: String): String {
        val map = Regex("^\\s*([0-9a-f]{8})-[0-9a-f]{8} ")
        return text.lineSequence().filter { line ->
            val m = map.find(line)
            m == null || m.groupValues[1] < "30000000"
        }.joinToString("\n")
    }

    companion object {
        private const val REQ_ISO = 41
    }
}
