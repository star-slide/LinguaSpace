package io.linguaspace.translation

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.RemoteCallbackList
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class Hub private constructor(context: Context) {
    val unity = UnityReports()
    val settings = Settings(context)
    val lexicon = Lexicon(context)
    val engine: TranslationEngine = OnlineEngine()
    val callbacks = RemoteCallbackList<IChanges>()
    @Volatile var current: String = ""
    @Volatile var activated: (String) -> Unit = {}
    @Volatile var status: String = "尚未请求"
    val calls = AtomicInteger()
    val hits = AtomicInteger()
    private val version = AtomicLong()
    private val double = Semaphore(2, true)
    private val single = Semaphore(1, true)
    private val cooldown = AtomicLong()
    private val cacheLock = Any()

    @Synchronized fun notifyChange(app: String = "") {
        version.incrementAndGet()
        val count = callbacks.beginBroadcast()
        try {
            repeat(count) { runCatching { callbacks.getBroadcastItem(it).changed(app) } }
        } finally { callbacks.finishBroadcast() }
    }

    fun mode(app: String): Int {
        val profile = settings.get(app)
        return when {
            profile.safe || !profile.enabled -> 0
            !profile.online || settings.key.isEmpty() -> 1
            else -> 2
        }
    }

    fun resolve(app: String, inputs: Array<out String>, network: Boolean): Array<String> {
        require(inputs.size in 1..16 && app.length in 1..255)
        val revision = version.get()
        val result = Array(inputs.size) { "" }
        val profile = settings.get(app)
        if (!profile.enabled || profile.safe) return result
        val endpoint = settings.endpoint
        val missing = linkedMapOf<Source, MutableList<Int>>()
        fun variant(lang: Source) = "zh-CN/v1/${lang.name}/${endpoint.fingerprint}"
        inputs.forEachIndexed { i, text ->
            if (!TextPolicy.accepts(text)) return@forEachIndexed
            val source = TextPolicy.identify(text, profile.source)
            val value = lexicon.manual(app, text)
                ?: source?.let { lexicon.cached(app, text, variant(it)) }
                ?: LocalDictionary.lookup(text)
            if (value != null && TextPolicy.valid(text, value)) {
                result[i] = value
                unity.resolved(app, text)
                if (!network) hits.incrementAndGet()
                if (!network && source != null && LocalDictionary.lookup(text) == value &&
                    lexicon.cached(app, text, variant(source)) == null) {
                    lexicon.write(Entry(app, text, value, false), variant(source))
                }
            } else if (network && source != null && profile.online) {
                missing.getOrPut(source) { mutableListOf() }.add(i)
            }
        }
        val guard = if (endpoint.concurrency == 1) single else double
        for ((source, indices) in missing) for (group in indices.chunked(endpoint.batch)) {
            guard.acquire()
            try {
                if (version.get() != revision || endpoint !== settings.endpoint || mode(app) != 2 ||
                    cooldown.get() > android.os.SystemClock.elapsedRealtime()) break
                val texts = group.map { inputs[it] }
                calls.incrementAndGet()
                val response = engine.translate(texts, source, endpoint, settings.keyFor(endpoint))
                if (version.get() != revision) break
                status = "已收到 ${response.count { it != null }} 条有效译文"
                group.forEachIndexed { j, i ->
                    val translated = response[j] ?: return@forEachIndexed
                    unity.resolved(app, inputs[i])
                    result[i] = translated
                    lexicon.write(Entry(app, inputs[i], translated, false), variant(source))
                }
            } catch (e: Exception) {
                val code = (e as? ApiFailure)?.status
                status = if (code != null) "HTTP $code" else "请求失败或返回格式不符合要求"
                cooldown.set(android.os.SystemClock.elapsedRealtime() + if (code == 429) 30000L else 3000L)
            } finally { guard.release() }
        }
        if (network || hits.get() % 32 == 0) synchronized(cacheLock) { lexicon.trim(settings.cacheMb) }
        return result
    }

    companion object {
        private var instance: Hub? = null
        @Synchronized fun get(context: Context): Hub =
            instance ?: Hub(context.applicationContext).also { instance = it }
    }
}

class TranslationService : Service() {
    private val hub by lazy { Hub.get(this) }
    private val binder = object : ITranslations.Stub() {
        override fun connect(app: String, client: IChanges): Int {
            hub.callbacks.register(client)
            hub.current = app
            hub.activated(app)
            hub.settings.resumed(app)
            return hub.mode(app)
        }
        override fun disconnect(client: IChanges) { hub.callbacks.unregister(client) }
        override fun unityReport(app: String, status: Int, writes: Int, restores: Int, missing: Array<out String>) {
            hub.unity.record(app, status, writes, restores,
                if (hub.mode(app) == 0) emptyArray() else missing)
        }
        override fun lookup(app: String, originals: Array<out String>, useNetwork: Boolean): Array<String> =
            try { hub.resolve(app, originals, useNetwork) } catch (_: Exception) { Array(originals.size) { "" } }
    }
    override fun onBind(intent: Intent) = binder
}
