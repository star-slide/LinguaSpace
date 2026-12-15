package io.linguaspace.translation

import org.junit.Assert.*
import org.junit.Test

class UnityReportsTest {
    @Test fun boundedFilteredAndSeparated() {
        val reports = UnityReports()
        reports.record("a", 3, 2, 0, arrayOf("パスワード", "終了", "終了", "www.example.com"))
        assertEquals(listOf("終了"), reports.pending("a"))
        assertTrue(reports.pending("b").isEmpty())
        reports.record("a", 6, 3, 1, Array(110) { "台詞$it" })
        assertEquals(100, reports.pending("a").size)
        assertEquals("台詞109", reports.pending("a").first())
        assertEquals(UnityReports.Report(6, 5, 1), reports.report("a"))
        reports.resolved("a", "台詞109")
        assertEquals("台詞108", reports.pending("a").first())
        reports.clear("a")
        assertNull(reports.report("a"))
        assertTrue(reports.pending("a").isEmpty())
    }
}
