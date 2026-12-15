package io.linguaspace.translation

import java.io.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.*

/** Read-only APK input. Build a separate Unity asset pack, excluding executable code. */
object UnityArchive {
    private const val BUNDLE = "assets/bin/Data/data.unity3d"
    private const val LIMIT = 32 * 1024 * 1024
    data class Counts(var scripts: Int = 0, var lines: Int = 0)

    fun identity(apk: File): String = ZipFile(apk).use { zip ->
        val entry = requireNotNull(zip.getEntry(BUNDLE))
        "Unity-v1-${entry.size}-${entry.crc}-${apk.length()}"
    }

    fun build(apk: File, dest: File, terms: Map<String, String>): Counts {
        require(terms.isNotEmpty())
        val dir = requireNotNull(dest.parentFile).apply { mkdirs() }
        val payload = File.createTempFile("bundle", ".tmp", dir)
        val archive = try {
            File.createTempFile("assets", ".tmp", dir)
        } catch (failure: IOException) {
            payload.delete()
            throw failure
        }
        val counts = Counts()
        try {
            ZipFile(apk).use { zip ->
                val entry = requireNotNull(zip.getEntry(BUNDLE))
                val crc = CRC32()
                zip.getInputStream(entry).buffered().use { src ->
                    CheckedOutputStream(payload.outputStream().buffered(), crc).use {
                        rewrite(src, it, entry.size, terms, counts)
                    }
                }
                require(counts.lines > 0)
                ZipOutputStream(archive.outputStream().buffered()).use { out ->
                    out.setComment(identity(apk))
                    for (e in zip.entries().asSequence()) {
                        if (!e.name.startsWith("assets/") || e.isDirectory) continue
                        require(".." !in e.name.split('/') && e.size in 0..2_147_483_647L)
                        val changed = e.name == BUNDLE
                        val file = ZipEntry(e.name).apply {
                            method = ZipEntry.STORED
                            size = if (changed) payload.length() else e.size
                            compressedSize = size
                            this.crc = if (changed) crc.value else e.crc
                        }
                        out.putNextEntry(file)
                        (if (changed) payload.inputStream() else zip.getInputStream(e)).use { it.copyTo(out, 131072) }
                        out.closeEntry()
                    }
                }
            }
            check(archive.setReadOnly() && archive.renameTo(dest))
            return counts
        } finally {
            payload.delete()
            archive.delete()
        }
    }

    private fun ByteBuffer.cstring(): String {
        val start = position()
        while (get().toInt() != 0) require(position() - start < 512)
        return String(array(), start, position() - start - 1, Charsets.UTF_8)
    }

    private fun InputStream.exact(n: Int) = readNBytes(n).also { require(it.size == n) }
    private fun align(n: Int, a: Int) = (n + a - 1) and -a
    private data class Block(val position: Int, val length: Int, val packed: Int, val codec: Int)

    // UnityFS v8, inline directory, LZ4/LZ4HC. Only the leading shared asset is decoded.
    internal fun rewrite(src: InputStream, out: OutputStream, size: Long, terms: Map<String, String>, counts: Counts) {
        val header = ByteBuffer.wrap(src.exact(64))
        require(header.cstring() == "UnityFS" && header.int == 8)
        header.cstring()
        header.cstring()
        val at = header.position()
        require(header.long == size)
        val compressed = header.int
        val length = header.int
        val flags = header.int
        require(align(header.position(), 16) == 64 && flags and 63.inv() == 0x240)
        require(compressed in 1..1048576 && length in 24..1048576)
        val info = ByteBuffer.wrap(decode(src.exact(compressed), length, flags and 63))
        src.exact(align(compressed, 16) - compressed)
        info.position(16)
        val blocks = List(info.int.also { require(it in 1..65536) }) {
            Block(info.position(), info.int, info.int, info.short.toInt() and 65535)
        }
        var start = -1
        var bytes = 0
        repeat(info.int.also { require(it in 1..10000) }) {
            val offset = info.long
            val len = info.long
            info.int
            if (info.cstring() == "sharedassets0.assets") {
                require(offset in 0L..LIMIT.toLong() && len in 64L..LIMIT.toLong() && offset + len <= LIMIT)
                start = offset.toInt()
                bytes = len.toInt()
            }
        }
        require(start >= 0)
        var span = 0
        val prefix = blocks.takeWhile { block ->
            if (span >= start + bytes) false else {
                require(block.length in 1..(LIMIT - span) && block.packed in 1..LIMIT)
                span += block.length
                true
            }
        }
        require(span >= start + bytes)
        val data = ByteArray(span)
        var pos = 0
        for (block in prefix) {
            decode(src.exact(block.packed), block.length, block.codec and 63).copyInto(data, pos)
            info.putInt(block.position + 4, block.length)
            info.putShort(block.position + 8, (block.codec and 63.inv()).toShort())
            pos += block.length
        }
        translate(data.copyOfRange(start, start + bytes), terms, counts).copyInto(data, start)
        val remaining = size - 64 - align(compressed, 16) - prefix.sumOf { it.packed.toLong() }
        header.putLong(at, 64L + align(length, 16) + span + remaining)
        header.putInt(at + 8, length)
        header.putInt(at + 16, flags and 63.inv())
        info.array().fill(0, 0, 16)
        out.write(header.array())
        out.write(info.array())
        out.write(ByteArray(align(length, 16) - length))
        out.write(data)
        check(src.copyTo(out, 131072) == remaining)
    }

    // SerializedFile v22, little endian, stripped type tree. Keep object offsets fixed.
    internal fun translate(data: ByteArray, terms: Map<String, String>, counts: Counts): ByteArray {
        val file = ByteBuffer.wrap(data)
        require(file.getInt(8) == 22 && file.get(16).toInt() == 0 && file.getLong(24) == data.size.toLong())
        val base = file.getLong(32).also { require(it in 48L..data.size.toLong()) }.toInt()
        file.order(ByteOrder.LITTLE_ENDIAN)
        file.position(48)
        file.cstring()
        require(file.int == 13 && file.get().toInt() == 0)
        val types = IntArray(file.int.also { require(it in 1..8192) }) {
            val id = file.int
            file.position(file.position() + if (id == 114) 35 else 19)
            id
        }
        val count = file.int
        require(count in 1..(base - file.position()) / 24)
        repeat(count) {
            file.position(align(file.position(), 4) + 8)
            val offset = file.long
            val sizeAt = file.position()
            val capacity = file.int
            if (types[file.int] != 49) return@repeat
            require(offset in 0L..(data.size - base).toLong())
            val obj = base + offset.toInt()
            require(capacity in 8..data.size - obj)
            val name = file.getInt(obj)
            require(name in 0..capacity - 8)
            val body = obj + 8 + align(name, 4)
            val n = file.getInt(body - 4)
            if (n !in 1..(obj + capacity - body) || n > 1048576) return@repeat
            val raw = data.decodeToString(body, body + n)
            if ('\uFFFD' in raw || '\u0000' in raw || '\n' !in raw || raw.lineSequence().none { it.startsWith("[") }) return@repeat
            var hits = 0
            val updated = raw.split('\n').joinToString("\n") { line ->
                val key = line.trim()
                val value = terms[key]
                if (value == null || key.startsWith("#") || key.startsWith("[") ||
                    value.trimStart().startsWith("#") || '[' in value || ']' in value ||
                    !TextPolicy.accepts(key) || !TextPolicy.valid(key, value)) line
                else { hits++; line.replaceFirst(key, value) }
            }.encodeToByteArray()
            if (hits == 0) return@repeat
            val used = body - obj + align(updated.size, 4)
            require(used <= capacity) { "Translated script exceeds its stored extent" }
            file.putInt(sizeAt, used)
            file.putInt(body - 4, updated.size)
            updated.copyInto(data, body)
            data.fill(0, body + updated.size, obj + capacity)
            counts.lines += hits
            counts.scripts++
        }
        return data
    }

    internal fun decode(input: ByteArray, length: Int, codec: Int): ByteArray {
        if (codec == 0) return input.also { require(it.size == length) }
        require(codec == 2 || codec == 3)
        val output = ByteArray(length)
        var i = 0
        var j = 0
        fun byte(): Int = input[i++].toInt() and 255
        fun run(n: Int): Int {
            var total = n
            if (n == 15) do {
                val next = byte()
                total += next
                require(total <= length)
            } while (next == 255)
            return total
        }
        while (i < input.size) {
            val token = byte()
            val literal = run(token ushr 4)
            input.copyInto(output, j, i, i + literal)
            i += literal
            j += literal
            if (i == input.size) break
            val distance = byte() + byte() * 256
            require(distance in 1..j)
            val match = run(token and 15) + 4
            require(match <= length - j)
            repeat(match) { output[j] = output[j - distance]; j++ }
        }
        require(j == length)
        return output
    }
}
