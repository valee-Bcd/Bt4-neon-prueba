package com.bt3neon.app.data

import java.io.Closeable
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/** A disc image in the ISO 9660 format with 2048-byte sectors (what a PS2 DVD dump is): its files by path. */
class IsoImage(private val channel: FileChannel) : Closeable {
    class Entry(val path: String, val offset: Long, val size: Long)

    val files = ArrayList<Entry>()
    private val byPath = HashMap<String, Entry>()

    init {
        val pvd = read(16L * SECTOR, SECTOR)
        if (pvd[0].toInt() != 1 || String(pvd, 1, 5, Charsets.ISO_8859_1) != "CD001") {
            throw IOException("not an ISO 9660 image")
        }
        // the root directory's record sits at byte 156 of the volume descriptor: extent at +2, length at +10
        walk("", le32(pvd, 156 + 2), le32(pvd, 156 + 10), 0)
    }

    private fun le32(b: ByteArray, o: Int): Long =
        (b[o].toLong() and 0xFF) or ((b[o + 1].toLong() and 0xFF) shl 8) or
            ((b[o + 2].toLong() and 0xFF) shl 16) or ((b[o + 3].toLong() and 0xFF) shl 24)

    private fun walk(prefix: String, extent: Long, length: Long, depth: Int) {
        if (depth > 16 || length <= 0 || length > (64 shl 20)) return
        val dir = read(extent * SECTOR, length.toInt())
        var p = 0
        while (p < dir.size) {
            val recLen = dir[p].toInt() and 0xFF
            if (recLen == 0) { // the rest of this sector is padding
                p = (p / SECTOR + 1) * SECTOR
                continue
            }
            if (p + recLen > dir.size || recLen < 34) break
            val flags = dir[p + 25].toInt()
            val nameLen = dir[p + 32].toInt() and 0xFF
            val at = le32(dir, p + 2)
            val size = le32(dir, p + 10)
            val raw = String(dir, p + 33, nameLen, Charsets.ISO_8859_1)
            p += recLen
            if (nameLen == 1 && (raw[0] == '\u0000' || raw[0] == '\u0001')) continue // "." and ".."
            val name = raw.substringBefore(';').trimEnd('.')
            val path = if (prefix.isEmpty()) name else "$prefix/$name"
            if (flags and 2 != 0) {
                walk(path, at, size, depth + 1)
            } else {
                val e = Entry(path, at * SECTOR, size)
                files += e
                byPath[path.uppercase()] = e
            }
        }
    }

    fun find(path: String): Entry? = byPath[path.uppercase()]

    fun read(position: Long, size: Int): ByteArray {
        val b = ByteBuffer.allocate(size)
        readInto(position, b)
        return b.array()
    }

    fun readInto(position: Long, buf: ByteBuffer) {
        var at = position
        while (buf.hasRemaining()) {
            val n = channel.read(buf, at)
            if (n <= 0) throw IOException("the image ends early")
            at += n
        }
    }

    override fun close() {
        runCatching { channel.close() }
    }

    companion object {
        const val SECTOR = 2048
    }
}
