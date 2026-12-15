package io.linguaspace.adapters

import android.app.Activity
import android.view.WindowManager
import io.linguaspace.translation.ITranslations
import io.linguaspace.translation.TextPolicy
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import java.io.File
import java.lang.reflect.Method

private class PlayerBridge(loader: ClassLoader, library: String) {
    private val bridge = loader.loadClass("io.linguaspace.player.TextBridge")
    private val tick = bridge.getMethod("tick", String::class.java, Any::class.java)

    init {
        check(bridge.classLoader === loader)
        bridge.getMethod("initialize", String::class.java).invoke(null, library)
    }

    fun scan(path: String, frame: UnityFrame) = tick.invoke(null, path, frame) as Int
}

/** Never send markup or attributes to a provider. Preserve them byte for byte. */
internal object UnityMarkup {
    private val tag = Regex("""</?(?:b|i|u|s|color|size|font|material|alpha|voffset|line-height|cspace|align|mark|sprite|br|nobr|sub|sup)(?:[= ][^<>\r\n]{1,100})?/?>""", RegexOption.IGNORE_CASE)

    fun transform(text: String, lookup: (String) -> String?): String? {
        val spans = tag.findAll(text).toList()
        val visible = tag.replace(text, "")
        if (!TextPolicy.accepts(visible.trim())) return null
        val output = StringBuilder()
        var start = 0
        var changed = false
        fun segment(end: Int) {
            val original = text.substring(start, end)
            val part = original.trim()
            val translated = if (TextPolicy.accepts(part)) lookup(part) else null
            if (translated == null || !TextPolicy.valid(part, translated)) output.append(original)
            else {
                output.append(original.replaceFirst(part, translated))
                changed = true
            }
        }
        for (match in spans) {
            segment(match.range.first)
            output.append(match.value)
            start = match.range.last + 1
        }
        segment(text.length)
        return if (changed && output.length <= 1024) output.toString() else null
    }
}

/** Owned by UnityMain. IDs are used only to match text, never as native pointers. */
internal class UnityFrame(private val waitForStableText: Boolean = false) {
    private data class State(val source: String, val rendered: String)
    private val applied = object : LinkedHashMap<Int, State>(128, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, State>?) = size > 1024
    }
    private val pending = mutableMapOf<Int, State>()
    private var last = mutableMapOf<Int, String>()
    private var observed = mutableMapOf<Int, String>()
    var settling = false
        private set
    private var enabled = false
    var localized = false
    private val kana = Regex("[ぁ-ヿ]")
    private val han = Regex("[一-龥]")
    private var dictionary = emptyMap<String, String>()
    val needed = linkedSetOf<String>()
    val counts = IntArray(3)
    var writes = 0
        private set
    var restores = 0
        private set
    val hasChanges get() = applied.isNotEmpty()

    fun begin(on: Boolean, answers: Map<String, String>) {
        enabled = on
        dictionary = answers
        val expired = last
        last = observed
        observed = expired.apply { clear() }
        settling = false
        pending.clear()
        needed.clear()
        counts.fill(0)
        writes = 0
        restores = 0
    }

    fun visit(id: Int, kind: Int, current: String): String? {
        counts[kind]++
        if (localized && id !in applied && han.containsMatchIn(current) && !kana.containsMatchIn(current)) return null
        val previous = applied[id]
        // A new dialogue line or recycled label must win over a stale answer.
        val source = if (previous != null && previous.rendered == current) previous.source
            else { applied.remove(id); current }
        var unresolved = false
        val translated = if (!enabled) null else UnityMarkup.transform(source) { part ->
            if (waitForStableText) {
                observed[id] = source
                if (last[id] != source) {
                    settling = true
                    unresolved = true
                    return@transform null
                }
            }
            dictionary[part]?.takeIf { it.isNotEmpty() } ?: run {
                if (!dictionary.containsKey(part)) {
                    unresolved = true
                    if (needed.size < 128) needed.add(part)
                }
                null
            }
        }
        // A fresh local lookup after resume should not briefly undo a confirmed translation.
        if (unresolved && previous?.rendered == current) return null
        val next = translated ?: source
        if (current == next) return null
        pending[id] = State(source, next)
        return next
    }

    fun glyphs(status: Int) {
        Health.event("Unity glyphs=$status")
    }

    fun committed(id: Int) {
        val next = pending.remove(id) ?: return
        if (next.source == next.rendered) { applied.remove(id); restores++ }
        else { applied[id] = next; writes++ }
    }
}

private class PlayerQueue(val instance: Any, private val queue: Method) {
    fun submit(work: Runnable) { queue.invoke(instance, work) }

    companion object {
        fun forActivity(activity: Activity): PlayerQueue? {
            val hierarchy = generateSequence<Class<*>>(activity.javaClass) { it.superclass }
            val owner = hierarchy.firstOrNull { it.name.startsWith("com.unity3d.player.UnityPlayer") }
                ?: return null
            return runCatching {
                val player = owner.getDeclaredField("mUnityPlayer").apply { isAccessible = true }
                    .get(activity) ?: return null
                val method = generateSequence<Class<*>>(player.javaClass) { it.superclass }
                    .flatMap { it.declaredMethods.asSequence() }
                    .firstOrNull { it.name == "queueGLThreadEvent" &&
                        it.parameterTypes.contentEquals(arrayOf(Runnable::class.java)) }
                    ?: return null
                PlayerQueue(player, method.apply { isAccessible = true })
            }.getOrNull()
        }
    }
}

internal class UnitySession(host: android.content.pm.ApplicationInfo) {
    private val library = File(host.nativeLibraryDir, "liblingua_player.so").takeIf { it.isFile }?.absolutePath
        ?: "${host.sourceDir}!/lib/arm64-v8a/liblingua_player.so"
    private val frame = UnityFrame(waitForStableText = true)
    private var owner: String? = null
    private var loop: Job? = null
    @Volatile private var revision = 0
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun pause() {
        revision++
        loop?.cancel()
        loop = null
    }

    fun refresh(activity: Activity, app: String, service: ITranslations?, mode: Int) {
        pause()
        if (service == null || (mode == 0 && owner != app)) return
        if (!activity.javaClass.name.contains("UnityPlayer") &&
            !activity.javaClass.superclass.name.contains("UnityPlayer")) return
        fun unavailable(code: Int) {
            scope.launch(Dispatchers.IO) {
                runCatching { service.unityReport(app, code, 0, 0, emptyArray()) }
            }
        }
        val player = PlayerQueue.forActivity(activity)
        if (player == null) { unavailable(-12); return }
        val bridge = runCatching {
            PlayerBridge(player.instance.javaClass.classLoader!!, library)
        }.onFailure {
            unavailable(-13)
            Health.event("Unity plugin: ${(it.cause ?: it).javaClass.simpleName}")
        }.getOrNull() ?: return
        owner = app
        val path = File(activity.applicationInfo.nativeLibraryDir, "libil2cpp.so").absolutePath
        val id = revision
        val localized = activity.applicationInfo.sourceDir.endsWith(".unity.zip") ||
            activity.packageResourcePath.endsWith(".unity.zip")
        loop = scope.launch {
            val dictionary = linkedMapOf<String, String>()
            val network = Channel<List<String>>(8)
            val completed = Channel<Map<String, String>>(8)
            val worker = if (mode == 2) launch(Dispatchers.IO) {
                for (sources in network) {
                    if (!isActive || id != revision) break
                    val values = runCatching { service.lookup(app, sources.toTypedArray(), true) }.getOrNull()
                    if (values != null) completed.send(sources.zip(values.asList()).toMap())
                }
            } else null
            var lastStatus: Int? = null
            suspend fun report(status: Int, missing: List<String> = emptyList(), writes: Int = 0, restores: Int = 0) {
                if (lastStatus == status && writes == 0 && restores == 0 && missing.isEmpty()) return
                lastStatus = status
                withContext(Dispatchers.IO) {
                    runCatching { service.unityReport(app, status, writes, restores, missing.toTypedArray()) }
                }
            }
            var failures = 0
            var gap = 250L
            while (isActive && id == revision) {
                delay(gap)
                if (!activity.hasWindowFocus() && !activity.window.decorView.hasWindowFocus()) continue
                val secure = activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
                if (secure) {
                    report(-14)
                    gap = 700
                    continue
                }
                while (true) {
                    val answers = completed.tryReceive().getOrNull() ?: break
                    dictionary.putAll(answers)
                }
                val outcome = CompletableDeferred<Pair<Int, List<String>>>()
                val queued = runCatching {
                    player.submit(Runnable {
                        try {
                            if (outcome.isCancelled || id != revision || !isActive || Thread.currentThread().name != "UnityMain") {
                                outcome.complete(-12 to emptyList())
                                return@Runnable
                            }
                            frame.localized = localized
                            frame.begin(mode != 0, dictionary)
                            val status = bridge.scan(path, frame)
                            Health.event("Unity status=$status labels=${frame.counts.joinToString()} writes=${frame.writes} restores=${frame.restores}")
                            outcome.complete(status to frame.needed.toList())
                        } catch (e: Throwable) {
                            Health.event("Unity frame error: ${e.javaClass.simpleName}")
                            outcome.complete(-11 to emptyList())
                        }
                    })
                }
                if (queued.isFailure) {
                    report(-12)
                    Health.event("Unity: scheduler unavailable")
                    break
                }
                val result = withTimeoutOrNull(4500) { outcome.await() }
                if (result == null) {
                    Health.event("Unity: queue timeout")
                    outcome.cancel()
                    report(-12)
                    if (++failures >= 4) break
                    continue
                }
                val (status, needed) = result
                if (status < 0) {
                    report(status)
                }
                if (status == -10) { gap = 700; continue }
                if (status < 0) {
                    Health.event("Unity unavailable code=$status")
                    if (++failures >= 10) break
                    gap = 600
                    continue
                }
                failures = 0
                if (mode == 0) {
                    report(status, restores = frame.restores)
                    if (!frame.hasChanges) break
                    gap = 850
                    continue
                }
                gap = when {
                    frame.settling -> 160
                    needed.isNotEmpty() -> 75
                    else -> 420
                }
                val unresolved = mutableListOf<String>()
                for (batch in needed.chunked(16)) {
                    val answers = withContext(Dispatchers.IO) {
                        runCatching { service.lookup(app, batch.toTypedArray(), false) }.getOrNull()
                    } ?: continue
                    val missing = mutableListOf<String>()
                    batch.forEachIndexed { index, original ->
                        val answer = answers.getOrNull(index).orEmpty()
                        dictionary[original] = answer
                        if (answer.isEmpty()) missing.add(original)
                    }
                    unresolved.addAll(missing)
                }
                report(status, unresolved, frame.writes, frame.restores)
                if (mode == 2) {
                    for (batch in unresolved.chunked(16)) {
                        if (network.trySend(batch).isFailure) batch.forEach(dictionary::remove)
                    }
                }
                while (dictionary.size > 2048) dictionary.remove(dictionary.keys.first())
            }
            worker?.cancel()
        }
    }
}
