package io.linguaspace.adapters

import org.junit.Assert.*
import org.junit.Test

class UnityFrameTest {
    private val frame = UnityFrame()
    private val words = mapOf("Config" to "设置", "はじめから" to "新游戏", "閉じる" to "关闭")

    @Test fun replaceConfirmAndRestore() {
        frame.begin(true, words)
        assertEquals("设置", frame.visit(3, 0, "Config"))
        frame.committed(3)
        assertEquals(1, frame.writes)
        frame.begin(true, words)
        assertNull(frame.visit(3, 0, "设置"))
        assertTrue(frame.needed.isEmpty())
        frame.begin(false, emptyMap())
        assertEquals("Config", frame.visit(3, 0, "设置"))
        frame.committed(3)
        assertEquals(1, frame.restores)
        assertFalse(frame.hasChanges)
    }

    @Test fun preserveTagsAndWhitespace() {
        val text = "<color=#edbe10><b>  はじめから </b></color>"
        assertEquals("<color=#edbe10><b>  新游戏 </b></color>", UnityMarkup.transform(text, words::get))
        assertNull(UnityMarkup.transform("<unsupported>Config</unsupported>", words::get))
    }

    @Test fun editedLabelWins() {
        frame.begin(true, words)
        frame.visit(1, 1, "閉じる")
        frame.committed(1)
        frame.begin(false, emptyMap())
        assertNull(frame.visit(1, 1, "Recycled"))
        frame.begin(true, words)
        assertNull(frame.visit(1, 1, "Recycled"))
        assertEquals(setOf("Recycled"), frame.needed)
    }

    @Test fun unconfirmedWriteDoesNotAlterSource() {
        frame.begin(true, words)
        frame.visit(2, 2, "Config")
        frame.begin(false, emptyMap())
        assertNull(frame.visit(2, 2, "设置"))
    }

    @Test fun filterAndDeduplicate() {
        frame.begin(true, emptyMap())
        listOf("Password", "<b>パスワード</b>", "1234", "a@b.com", "Config", "Config")
            .forEachIndexed { id, text -> frame.visit(id, 1, text) }
        assertEquals(listOf("Config"), frame.needed.toList())
    }

    @Test fun correctionAndFormatting() {
        frame.begin(true, words)
        frame.visit(3, 0, "Config")
        frame.committed(3)
        frame.begin(true, mapOf("Config" to "选项", "Time %d" to "时间"))
        assertEquals("选项", frame.visit(3, 0, "设置"))
        assertNull(frame.visit(4, 0, "Time %d"))
    }

    @Test fun resumeWaitsForLocalLookup() {
        frame.begin(true, words)
        frame.visit(7, 1, "閉じる")
        frame.committed(7)
        frame.begin(true, emptyMap())
        assertNull(frame.visit(7, 1, "关闭"))
        assertEquals(setOf("閉じる"), frame.needed)
        frame.begin(true, mapOf("閉じる" to ""))
        assertEquals("閉じる", frame.visit(7, 1, "关闭"))
    }

    @Test fun typewriterWaitsForRepeatedLine() {
        val stable = UnityFrame(waitForStableText = true)
        for (part in listOf("こ", "こん", "こんにちは")) {
            stable.begin(true, emptyMap())
            assertNull(stable.visit(1, 1, part))
            assertTrue(stable.needed.isEmpty())
        }
        stable.begin(true, emptyMap())
        stable.visit(1, 1, "こんにちは")
        assertEquals(setOf("こんにちは"), stable.needed)
        val dictionary = mapOf("こんにちは" to "你好")
        stable.begin(true, dictionary)
        assertNull(stable.visit(2, 1, "こんにちは"))
        assertEquals("你好", stable.visit(1, 1, "こんにちは"))
        stable.committed(1)
        stable.begin(false, emptyMap())
        assertEquals("こんにちは", stable.visit(1, 1, "你好"))
    }
}
