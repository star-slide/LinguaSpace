package io.linguaspace.translation

import org.junit.Assert.*
import org.junit.Test

class PolicyTest {
    @Test fun detectAndTranslateThreeLanguages() {
        assertEquals(Source.EN, TextPolicy.identify("Settings", Source.AUTO))
        assertEquals(Source.JA, TextPolicy.identify("ヘルプ", Source.AUTO))
        assertEquals(Source.KO, TextPolicy.identify("다음", Source.AUTO))
        assertNull(TextPolicy.identify("中文", Source.AUTO))
        assertEquals(Source.JA, TextPolicy.identify("検索", Source.JA))
        assertEquals("设置", LocalDictionary.lookup(" SETTINGS "))
        assertEquals("搜索", LocalDictionary.lookup("検索"))
        assertEquals("保存", LocalDictionary.lookup("저장"))
    }

    @Test fun noSecretsOrNonText() {
        listOf("Password", "验证码 12345", "a@b.cz", "123", "🔍", "https://example.org",
            "code 1234", "パスワード", "비밀번호", "token 123", "<b>html</b>").forEach {
            assertFalse(it, TextPolicy.accepts(it))
        }
    }

    @Test fun placeholdersAreOrdered() {
        assertTrue(TextPolicy.valid("Count %1\$d\n{item}", "数量 %1\$d\n{item}"))
        assertFalse(TextPolicy.valid("Count %1\$d", "数量 %s"))
        assertFalse(TextPolicy.valid("Time 12:24", "时间 12:22"))
        assertFalse(TextPolicy.valid("Load\nmore", "更多"))
        assertFalse(TextPolicy.valid("x", "<script>"))
    }

    @Test fun resultValidationPerRow() {
        assertEquals(listOf("打开", null), OnlineEngine.decode(
            listOf("Open", "Save %s"), """["打开","保存"]"""))
        assertThrows(IllegalArgumentException::class.java) {
            OnlineEngine.decode(listOf("Open"), "[]")
        }
    }

    @Test fun noCredentialsInUrlOrHttp() {
        listOf("http://localhost", "https://user:pass@test.org/v1", "https://test.org/?token=private").forEach {
            assertThrows(IllegalArgumentException::class.java) { Endpoint(base = it).url() }
        }
        assertEquals("https://test.org/v1/chat/completions", Endpoint(base = "https://test.org/v1/").url().toString())
    }

    @Test fun cacheNamespacesChangeWhenModelChanges() {
        val cfg = Endpoint()
        assertNotEquals(cfg.fingerprint, cfg.copy(model = "other").fingerprint)
        assertNotEquals(cfg.fingerprint, cfg.copy(prompt = "another").fingerprint)
        assertEquals(cfg.fingerprint, cfg.copy(timeout = 30).fingerprint)
    }

    @Test fun jsonAndCsvAreLossless() {
        val rows = listOf(Entry("app", "Go, \"home\"\nNow", "回家\n现在", true), Entry("app","Save","保存",true))
        listOf(true, false).forEach { assertEquals(rows, Exchange.decode("app", Exchange.encode(rows, it))) }
    }

    @Test fun rejectBadImport() {
        listOf("Invalid", "\"bad,broken", "Password,密码", "Count %s,数量").forEach {
            assertThrows(IllegalArgumentException::class.java) { Exchange.decode("a", it) }
        }
    }
}
