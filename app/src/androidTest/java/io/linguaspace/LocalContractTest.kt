package io.linguaspace

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.linguaspace.translation.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** Device-only coverage for ICU, SQLite, and per-package configuration. Uses test APK storage. */
@RunWith(AndroidJUnit4::class)
class LocalContractTest {
    @Test fun displayTokensOnAndroidIcu() {
        assertTrue(TextPolicy.accepts("Settings"))
        assertTrue(TextPolicy.valid("{name}: %1\$s", "{name}：%1\$s"))
        assertFalse(TextPolicy.accepts("Password"))
    }

    @Test fun isolatedGlossariesAndFallback() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val hub = Hub.get(context)
        val a = "fixture." + UUID.randomUUID()
        val b = "fixture." + UUID.randomUUID()
        val sample = "Settings"
        val original = Entry("", sample, "通用设置", true)
        try {
            hub.lexicon.write(original)
            hub.lexicon.write(Entry(a, sample, "专属设置", true))
            assertEquals("专属设置", hub.resolve(a, arrayOf(sample), false).single())
            assertEquals("通用设置", hub.resolve(b, arrayOf(sample), false).single())
            hub.settings.set(b, Profile(enabled = false))
            assertEquals("", hub.resolve(b, arrayOf(sample), true).single())
            hub.lexicon.clear(a)
            assertEquals("专属设置", hub.lexicon.manual(a, sample))
            hub.lexicon.remove(original)
            hub.settings.remove(b)
            assertEquals("设置", hub.resolve(b, arrayOf(sample), false).single())
            assertEquals("", hub.resolve(b, arrayOf("Password"), false).single())
        } finally {
            hub.settings.remove(a)
            hub.settings.remove(b)
            hub.lexicon.remove(original)
            hub.lexicon.clear(a, manual = true)
            hub.lexicon.clear(b, manual = true)
        }
    }
}
