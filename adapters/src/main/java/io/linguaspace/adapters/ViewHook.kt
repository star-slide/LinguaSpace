package io.linguaspace.adapters

import android.app.Activity
import android.content.*
import android.os.*
import android.text.*
import android.text.method.PasswordTransformationMethod
import android.text.method.TransformationMethod
import android.text.style.CharacterStyle
import android.util.LruCache
import android.view.*
import android.view.inspector.WindowInspector
import android.view.translation.*
import android.widget.EditText
import android.widget.TextView
import io.linguaspace.translation.*
import kotlinx.coroutines.*
import java.lang.ref.WeakReference
import java.util.WeakHashMap

internal object Health {
    private var destination: java.io.File? = null
    private val worker = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val recent = mutableSetOf<String>()
    fun bind(host: Context) {
        val suffix = android.app.Application.getProcessName().substringAfterLast(':')
        val file = java.io.File(host.filesDir, "diagnostics-$suffix.log")
        destination = file
        worker.launch { runCatching { file.writeText("") } }
    }
    fun event(message: String) {
        val file = destination ?: return
        worker.launch {
            if (recent.size >= 32 || !recent.add(message)) return@launch
            runCatching { file.appendText(message + "\n") }
        }
    }
}

interface HookEngine {
    fun lifecycle(activity: Activity, app: String, event: String)
}

interface UiAdapter {
    fun attach()
    fun detach()
}

class LifecycleHook(private val host: Context) : HookEngine, ServiceConnection {
    // Bind under the host identity before the guest Application is attached.
    private var remote: ITranslations? = null

    init {
        Health.bind(host)
        val bound = host.bindService(Intent(host, TranslationService::class.java), this, Context.BIND_AUTO_CREATE)
        Health.event("Host service binding: $bound")
    }
    override fun onServiceConnected(name: ComponentName, binder: IBinder) {
        remote = ITranslations.Stub.asInterface(binder)
        (adapter as? AndroidViews)?.connect(remote)
    }
    override fun onServiceDisconnected(name: ComponentName) {
        remote = null
        (adapter as? AndroidViews)?.connect(null)
    }

    private val unity = UnitySession(host.applicationInfo)
    private var active: WeakReference<Activity>? = null
    private var adapter: UiAdapter? = null

    override fun lifecycle(activity: Activity, app: String, event: String) {
        if (event == "dispatchActivityResumed") {
            adapter?.detach()
            active = WeakReference(activity)
            Health.event("Resumed guest; broker ready: ${remote != null}")
            adapter = AndroidViews(activity, app, remote, unity).also { it.attach() }
        } else if (active?.get() === activity && event in setOf(
                "dispatchActivityPaused", "dispatchActivityStopped", "dispatchActivityDestroyed")) {
            adapter?.detach()
            adapter = null
            active = null
        }
    }
}

/** Framework presentation transform used by Android UI translation. Never rewrite getText(). */
private object NativeDisplay {
    private val constructor by lazy {
        runCatching {
            Class.forName("android.text.method.TranslationTransformationMethod")
                .getConstructor(ViewTranslationResponse::class.java, TransformationMethod::class.java)
        }.onFailure { Health.event("Transform: ${it.javaClass.simpleName}") }.getOrNull()
    }
    fun make(view: TextView, result: String): TransformationMethod? {
        val factory = constructor ?: return null
        val value = TranslationResponseValue.Builder(TranslationResponseValue.STATUS_SUCCESS)
            .setText(result).build()
        val response = ViewTranslationResponse.Builder(view.autofillId)
            .setValue(ViewTranslationRequest.ID_TEXT, value).build()
        return factory.newInstance(response, view.transformationMethod) as TransformationMethod
    }
}

private class Binding(val original: String, val previous: TransformationMethod?) {
    var display: TransformationMethod? = null
}

private class AndroidViews(
    private val activity: Activity,
    private val app: String,
    private var service: ITranslations?,
    private val unity: UnitySession
) : UiAdapter {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val root get() = activity.window.decorView
    private val bindings = WeakHashMap<TextView, Binding>()
    private val roots = WeakHashMap<View, Boolean>()
    private val waiters = linkedMapOf<String, MutableList<WeakReference<TextView>>>()
    private val queue = linkedSetOf<String>()
    private val local = object : LruCache<String, String>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: String) = (key.length + value.length) * 2 + 96
    }
    private var online = false
    private var ready = false
    private var generation = 0
    private var scheduled = false
    private var flush: Job? = null
    private val layout = ViewTreeObserver.OnGlobalLayoutListener { schedule() }
    // TextWatcher would force editable buffers and disable length-changing transforms.
    // Only look at currently bound labels on frames Android already renders.
    private val preDraw = ViewTreeObserver.OnPreDrawListener {
        if (ready && !scheduled && bindings.any { (v, b) ->
                v.isDirty && (!b.original.contentEquals(v.text) ||
                    (b.display != null && v.transformationMethod !== b.display))
            }) schedule()
        true
    }
    private val focus = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
        schedule()
        if (!focused) root.postDelayed({ schedule() }, 180)
    }
    private val changes = object : IChanges.Stub() {
        override fun changed(app: String) {
            if (app.isEmpty() || app == this@AndroidViews.app) scope.launch { reset() }
        }
    }

    override fun attach() = reset()
    fun connect(channel: ITranslations?) {
        service = channel
        reset()
    }

    private fun reset() {
        unity.pause()
        ready = false
        val id = ++generation
        flush?.cancel()
        queue.clear()
        waiters.clear()
        local.evictAll()
        bindings.keys.toList().forEach(::forget)
        val remote = service ?: return
        scope.launch {
            val mode = withContext(Dispatchers.IO) { runCatching { remote.connect(app, changes) }.getOrDefault(0) }
            Health.event("Translation mode: $mode")
            if (id != generation) return@launch
            unity.refresh(activity, app, remote, mode)
            if (mode == 0) return@launch
            online = mode == 2
            ready = true
            schedule()
        }
    }

    override fun detach() {
        unity.pause()
        ready = false
        generation++
        scope.cancel()
        bindings.keys.toList().forEach(::forget)
        roots.keys.toList().forEach { v ->
            val observer = v.viewTreeObserver
            if (observer.isAlive) {
                observer.removeOnGlobalLayoutListener(layout)
                observer.removeOnPreDrawListener(preDraw)
                observer.removeOnWindowFocusChangeListener(focus)
            }
        }
        roots.clear()
        runCatching { service?.disconnect(changes) }
        service = null
    }

    private fun schedule() {
        if (!ready || scheduled) return
        scheduled = true
        root.postOnAnimation {
            scheduled = false
            Health.event("frame ready=$ready destroyed=${activity.isDestroyed}")
            if (ready && !activity.isDestroyed) runCatching { scan() }.onFailure {
                Health.event("Scan: ${it.javaClass.simpleName}")
                ready = false
                bindings.keys.toList().forEach(::forget)
            }
        }
    }

    private fun scan() {
        Health.event("root attached=${root.isAttachedToWindow} visible=${root.isShown}")
        if (activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0) {
            bindings.keys.toList().forEach(::forget)
            return
        }
        val windows = mutableListOf(root)
        for (window in WindowInspector.getGlobalWindowViews()) {
            val params = window.layoutParams as? WindowManager.LayoutParams ?: continue
            if (window === root.rootView || params.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
                continue
            // A dialog can have a distinct application token. Only inspect our guest's windows.
            if (window.applicationWindowToken == root.applicationWindowToken ||
                window.context.packageName == app || params.packageName == app) windows.add(window)
        }
        val stack = ArrayDeque<View>()
        for (window in windows) {
            if (roots.put(window, true) == null) {
                window.viewTreeObserver.addOnGlobalLayoutListener(layout)
                window.viewTreeObserver.addOnPreDrawListener(preDraw)
                window.viewTreeObserver.addOnWindowFocusChangeListener(focus)
            }
            stack.add(window)
        }
        val found = mutableListOf<TextView>()
        var remaining = 2048
        while (stack.isNotEmpty() && remaining-- > 0) {
            val v = stack.removeLast()
            if (!v.isShown || v.alpha == 0f) continue
            if (v is ViewGroup) for (i in 0 until minOf(v.childCount, 512)) stack.add(v.getChildAt(i))
            if (v !is TextView) continue
            if (v.transformationMethod is PasswordTransformationMethod ||
                v.inputType and 0xfff in setOf(0x81, 0x91, 0xe1, 0x12)) {
                // A password on the page prevents all network submissions from this screen.
                bindings.keys.toList().forEach(::forget)
                generation++
                flush?.cancel()
                queue.clear()
                waiters.clear()
                return
            }
            if (eligible(v)) found.add(v) else forget(v)
        }
        if (remaining <= 0) return
        Health.event("eligible=${found.size} visits=${2048-remaining}")
        found.forEach { runCatching { observe(it) }.onFailure { err ->
            Health.event("observe ${err.javaClass.simpleName} ${err.cause?.javaClass?.simpleName}")
        } }
        bindings.keys.toList().filterNot { it.isAttachedToWindow }.forEach(::forget)
    }

    private fun eligible(v: TextView): Boolean {
        if (v is EditText || v.isTextSelectable || v.text.isNullOrBlank() ||
            v.text.length > 384 || v.onCheckIsTextEditor() || v.filters.isNotEmpty() || v.text is Editable) return false
        val text = v.text
        if (text is Spanned && text.getSpans(0, text.length, CharacterStyle::class.java).isNotEmpty()) return false
        val method = v.transformationMethod ?: return true
        return method === bindings[v]?.display || method.javaClass.name in setOf(
            "android.text.method.AllCapsTransformationMethod", "android.text.method.SingleLineTransformationMethod")
    }

    private fun observe(v: TextView) {
        val text = v.text.toString()
        val old = bindings[v]
        if (old?.original == text && (old.display == null || old.display === v.transformationMethod)) return
        forget(v)
        if (!TextPolicy.accepts(text)) return
        val ref = WeakReference(v)
        bindings[v] = Binding(text, v.transformationMethod)
        val cached = local.get(text)
        if (cached != null) { show(v, text, cached); return }
        if (waiters.size >= 256 && text !in waiters) { forget(v); return }
        waiters.getOrPut(text) { queue.add(text); mutableListOf() }.add(ref)
        if (flush?.isActive != true) flush = scope.launch {
            delay(40)
            while (queue.isNotEmpty()) {
                val batch = queue.take(16)
                queue.removeAll(batch.toSet())
                resolve(batch, generation)
            }
        }
    }

    private suspend fun resolve(batch: List<String>, id: Int) {
        val remote = service ?: return
        val results = withContext(Dispatchers.IO) {
            runCatching { remote.lookup(app, batch.toTypedArray(), false) }.getOrNull()
        }
        if (id != generation) return
        Health.event("batch=${batch.size} results=${results?.count { it.isNotEmpty() }}")
        val misses = mutableListOf<String>()
        batch.forEachIndexed { i, text ->
            val value = results?.getOrNull(i)
            if (value.isNullOrEmpty()) misses.add(text) else deliver(text, value)
        }
        if (misses.isEmpty()) return
        if (!online) { misses.forEach { deliver(it, "") }; return }
        scope.launch {
            val online = withContext(Dispatchers.IO) {
                runCatching { remote.lookup(app, misses.toTypedArray(), true) }.getOrNull()
            }
            if (id == generation) misses.forEachIndexed { i, text -> deliver(text, online?.getOrNull(i).orEmpty()) }
        }
    }

    private fun deliver(text: String, value: String) {
        if (value.isNotBlank()) local.put(text, value)
        waiters.remove(text)?.forEach { it.get()?.let { v -> runCatching { show(v, text, value) } } }
    }

    private fun show(v: TextView, source: String, result: String) {
        val binding = bindings[v] ?: return
        if (!ready || !v.isAttachedToWindow || !v.isShown || binding.original != source ||
            !source.contentEquals(v.text) || !eligible(v) || !TextPolicy.valid(source, result)) return
        val display = NativeDisplay.make(v, result) ?: return
        try {
            binding.display = display
            v.transformationMethod = display
            Health.event("display applied")
            if (!source.contentEquals(v.text)) forget(v)
        } catch (_: Exception) { forget(v) }
    }

    private fun forget(view: TextView) {
        val value = bindings.remove(view) ?: return
        runCatching {
            if (value.display != null && view.transformationMethod === value.display)
                view.transformationMethod = value.previous
        }
    }
}

