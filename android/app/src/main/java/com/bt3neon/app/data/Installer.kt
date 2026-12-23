package com.bt3neon.app.data

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/** Why the import stopped; the text is shown to the player. */
class InstallError(message: String) : Exception(message)

/** What the import is doing now. */
class Progress(val step: String, val fraction: Float, val detail: String)

/**
 * Unpacks the player's own disc image (Budokai Tenkaichi 3, USA, SLUS-21678) the way the engine reads it: the program SLUS_216.78
 * and every file of BIN/ and DATA/ go, unchanged and in upper case, to gamedata/disc/. The engine reads the big archives whole.
 *
 * The program and the menu file are checked against the checksums of the unmodified release. A different image (a translation, a
 * mod) is installed too, and the app says so: its files are used as they are and the engine runs the original program.
 * The files go to gamedata.part first and the folder becomes gamedata only when all of it is in place.
 */
class Installer(private val context: Context, private val paths: Paths) {

    data class State(val installed: Boolean, val files: Int, val megabytes: Long, val modified: Boolean)

    fun state(): State {
        val marker = paths.installedMarker
        if (!marker.exists() || !File(paths.gameData, "disc").isDirectory) return State(false, 0, 0, false)
        val lines = runCatching { marker.readLines() }.getOrDefault(emptyList())
        fun value(key: String) = lines.firstOrNull { it.startsWith("$key=") }?.substringAfter('=').orEmpty()
        return State(true, value("files").toIntOrNull() ?: 0, (value("bytes").toLongOrNull() ?: 0L) shr 20, lines.any { it == "modified=1" })
    }

    fun uninstall() {
        paths.partData.deleteRecursively()
        paths.gameData.deleteRecursively()
    }

    /** Runs on the calling thread (call it from a background one); [report] is called often and from that thread. */
    fun install(uri: Uri, report: (Progress) -> Unit): State {
        report(Progress("Revisando la imagen", 0f, "Abriendo el archivo…"))
        val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: throw InstallError("No se pudo abrir el archivo elegido.")
        var files = 0
        var bytes = 0L
        var modified = false
        pfd.use {
            val channel = FileInputStream(it.fileDescriptor).channel
            val iso = try {
                IsoImage(channel)
            } catch (e: IOException) {
                throw InstallError("Ese archivo no es una imagen de disco ISO válida (hace falta una ISO normal de PS2, no .bin/.cue ni .chd).")
            }
            iso.use {
                val slus = iso.find(ELF)
                val menu = iso.find("BIN/DBZP.BIN")
                if (slus == null || menu == null) {
                    throw InstallError("Esa imagen no es Budokai Tenkaichi 3 (USA): falta $ELF o BIN/DBZP.BIN.")
                }
                report(Progress("Revisando la imagen", 0.02f, "Comprobando que sea la versión original…"))
                modified = !(sha1(romImage(iso.read(slus.offset, slus.size.toInt()))) == ROM_SHA1 && sha1(iso.read(menu.offset, menu.size.toInt())) == MENU_SHA1)

                val take = iso.files.filter {
                    val u = it.path.uppercase()
                    u == ELF || u.startsWith("BIN/") || u.startsWith("DATA/")
                }
                val total = take.sumOf { it.size }
                val freeMb = paths.root.usableSpace shr 20
                val needMb = (total shr 20) + 256
                if (freeMb < needMb) throw InstallError("Falta espacio: se necesitan $needMb MB libres y hay $freeMb MB.")

                paths.partData.deleteRecursively()
                paths.partData.mkdirs()
                val buf = ByteBuffer.allocate(4 shl 20)
                var done = 0L
                var lastReport = 0L
                for (f in take) {
                    val out = File(paths.partData, "disc/" + f.path.uppercase())
                    out.parentFile?.mkdirs()
                    FileOutputStream(out).use { os ->
                        var pos = f.offset
                        var left = f.size
                        while (left > 0) {
                            buf.clear()
                            buf.limit(minOf(buf.capacity().toLong(), left).toInt())
                            iso.readInto(pos, buf)
                            os.write(buf.array(), 0, buf.limit())
                            pos += buf.limit()
                            left -= buf.limit()
                            done += buf.limit()
                            val now = System.nanoTime()
                            if (now - lastReport > 200_000_000L) {
                                lastReport = now
                                report(Progress("Desempaquetando", done.toFloat() / total, "${done shr 20} / ${total shr 20} MB · $files archivos"))
                            }
                        }
                    }
                    if (out.length() != f.size) throw InstallError("No se pudo copiar ${f.path} completo.")
                    files++
                    bytes += f.size
                }
            }
        }
        File(paths.partData, ".installed").writeText("files=$files\nbytes=$bytes\nlayout=afs\n" + (if (modified) "modified=1\n" else ""))
        paths.gameData.deleteRecursively()
        if (!paths.partData.renameTo(paths.gameData)) throw InstallError("No se pudo terminar la instalación (renombrar la carpeta).")
        return State(true, files, bytes shr 20, modified)
    }

    /** The program's memory image between ROM_BASE and ROM_END, made from the ELF's allocated sections (what the checksum is of). */
    private fun romImage(elf: ByteArray): ByteArray {
        val rom = ByteArray((ROM_END - ROM_BASE).toInt())
        if (elf.size > 0x34 && elf[0] == 0x7F.toByte() && elf[1] == 'E'.code.toByte()) {
            val b = ByteBuffer.wrap(elf).order(ByteOrder.LITTLE_ENDIAN)
            val shoff = b.getInt(0x20).toLong() and 0xFFFFFFFFL
            val shentsize = b.getShort(0x2E).toInt() and 0xFFFF
            val shnum = b.getShort(0x30).toInt() and 0xFFFF
            for (i in 0 until shnum) {
                val at = shoff + i.toLong() * shentsize
                if (at + 24 > elf.size) break
                val p = at.toInt()
                val type = b.getInt(p + 4).toLong() and 0xFFFFFFFFL
                val flags = b.getInt(p + 8).toLong() and 0xFFFFFFFFL
                val addr = b.getInt(p + 12).toLong() and 0xFFFFFFFFL
                val off = b.getInt(p + 16).toLong() and 0xFFFFFFFFL
                val size = b.getInt(p + 20).toLong() and 0xFFFFFFFFL
                if ((flags and 2L) != 0L && type != 8L && size != 0L && addr >= ROM_BASE && addr + size <= ROM_END && off + size <= elf.size) {
                    System.arraycopy(elf, off.toInt(), rom, (addr - ROM_BASE).toInt(), size.toInt())
                }
            }
        }
        return rom
    }

    private fun sha1(data: ByteArray): String = MessageDigest.getInstance("SHA-1").digest(data).joinToString("") { "%02x".format(it) }

    companion object {
        const val ELF = "SLUS_216.78"
        private const val ROM_SHA1 = "caee6c2269bba89fc51eea9e7beac3adbec9dc52"
        private const val MENU_SHA1 = "4f910969e05d9b25c83af7642b60da9949a4348b"
        private const val ROM_BASE = 0x100000L
        private const val ROM_END = 0x2FF180L
    }
}
