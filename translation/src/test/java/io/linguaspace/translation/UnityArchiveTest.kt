package io.linguaspace.translation

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class UnityArchiveTest {
    @Test fun lz4Overlap() {
        val result = UnityArchive.decode(byteArrayOf(0x21, 65, 66, 2, 0, 0x10, 67), 8, 2)
        assertEquals("ABABABAC", result.decodeToString())
    }

    @Test fun rejectBadOffset() {
        assertThrows(IllegalArgumentException::class.java) {
            UnityArchive.decode(byteArrayOf(0, 0, 0), 4, 3)
        }
    }

    private fun fixture(): ByteArray {
        val buf = ByteBuffer.allocate(256)
        buf.putInt(8, 22)
        buf.putLong(24, 256L)
        buf.putLong(32, 128L)
        buf.order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(49, 13)
        buf.putInt(54, 1)
        buf.putInt(58, 49)
        buf.putInt(81, 1)
        buf.putInt(104, 64)
        val script = "[bg]\r\n#人\r\nおはよう\r\n".encodeToByteArray()
        buf.putInt(132, script.size)
        script.copyInto(buf.array(), 136)
        buf.putInt(192, 789)
        return buf.array()
    }

    @Test fun preserveCommandsAndNeighbor() {
        val stats = UnityArchive.Counts()
        val data = UnityArchive.translate(fixture(), mapOf("[bg]" to "背景", "#人" to "人", "おはよう" to "早上好"), stats)
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("[bg]\r\n#人\r\n早上好\r\n", data.decodeToString(136, 136 + buf.getInt(132)))
        assertEquals(789, buf.getInt(192))
        assertEquals(UnityArchive.Counts(1, 1), stats)
    }

    @Test fun refuseOverflow() {
        assertThrows(IllegalArgumentException::class.java) {
            UnityArchive.translate(fixture(), mapOf("おはよう" to "早".repeat(50)), UnityArchive.Counts())
        }
    }
}
