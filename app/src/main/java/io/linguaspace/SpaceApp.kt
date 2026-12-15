package io.linguaspace

import android.app.Application
import android.content.Context
import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.coke.nestspace.AppGraph
import com.coke.nestspace.container.*
import com.coke.nestspace.container.api.RuntimeHostHooks
import com.coke.nestspace.container.api.RuntimeHostIdentity
import com.coke.nestspace.container.engine.*
import com.coke.nestspace.container.identity.HostIdentity
import com.coke.nestspace.core.i18n.AppLanguage
import com.coke.nestspace.data.VirtualApp
import io.linguaspace.adapters.*
import io.linguaspace.translation.Hub
import io.linguaspace.translation.Settings
import io.linguaspace.translation.UnityArchive
import java.io.File
import kotlinx.coroutines.*

class SpaceApp : Application() {
    override fun onCreate() {
        super.onCreate()
        RuntimeHostIdentity.packageName = packageName
        HostIdentity.captureProcess(this)
        AppLanguage.init(this)
        if (getProcessName() != packageName) {
            ContainerSessions.installHostActivityInstrumentation(this)
            val settings = Settings(this)
            val root = filesDir
            RuntimeHostHooks.unityResources = { app, path ->
                val profile = settings.get(app)
                val source = File(path)
                val pack = resourcePack(root, app)
                pack.absolutePath.takeIf {
                    profile.enabled && !profile.safe && pack.isFile &&
                        pack.lastModified() >= source.lastModified() && matches(pack, source)
                }
            }
            val hook: HookEngine = LifecycleHook(this)
            RuntimeHostHooks.targetLifecycle = hook::lifecycle
        } else {
            Hub.get(this).activated = { name ->
                // Reading the access-ordered assignment updates LRU, including system Recents.
                ContainerProcessPool.findRunningSlot(name)?.let {
                    ContainerProcessPool.slotForKey(this, it.key)
                }
            }
            ContainerProcessPool.retireStaleSlots(this)
            ContainerProcessPool.resetLaunchedFlagsAfterHostRestart(this)
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (getProcessName() == packageName) ContainerProcessPool.onTrimMemory(this, level)
    }
}

class SwitchTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        val hub = Hub.get(this)
        val app = hub.current
        val profile = hub.settings.get(app)
        qsTile?.apply {
            state = when {
                app.isBlank() || profile.safe -> Tile.STATE_UNAVAILABLE
                profile.enabled -> Tile.STATE_ACTIVE
                else -> Tile.STATE_INACTIVE
            }
            subtitle = app.ifBlank { "请先启动应用" }
            updateTile()
        }
    }

    override fun onClick() {
        val hub = Hub.get(this)
        val app = hub.current
        val p = hub.settings.get(app)
        if (app.isNotBlank() && !p.safe) {
            hub.settings.set(app, p.copy(enabled = !p.enabled))
            hub.notifyChange(app)
            onStartListening()
        }
    }
}

data class Installed(val label: String, val name: String, val paths: List<String>)

val VirtualApp.isUnity: Boolean
    get() = launcherActivity.startsWith("com.unity3d.player.") ||
        launcherActivity.contains("UnityPlayer", ignoreCase = true)

class OperationError(val description: String) : Exception()
private fun <T> EngineResult<T>.valueOrThrow(): T = when (this) {
    is EngineResult.Ok -> value
    is EngineResult.Error -> throw OperationError("$code · ${message.take(130)}")
}

private fun resourcePack(root: File, name: String) = File(root, "localized/$name.unity.zip")
private fun matches(pack: File, source: File): Boolean = runCatching {
    java.util.zip.ZipFile(pack).use { zip ->
        zip.comment == UnityArchive.identity(source)
    }
}.getOrDefault(false)

class Sessions(private val context: Context, private val engine: ContainerEngine = AppGraph.engine(context)) {
    private val hub = Hub.get(context)
    private val space = "virtual-1"

    suspend fun catalog(): List<VirtualApp> = engine.listInstalled(space).valueOrThrow()
    suspend fun install(paths: List<String>): VirtualApp {
        if (paths.isEmpty() || paths.size > 128) throw OperationError("请选择同一应用的完整 APK 文件集合")
        return engine.install(space, paths).valueOrThrow()
    }
    suspend fun launch(app: String) {
        val existing = ContainerProcessPool.findRunningSlot(app)
        if (existing != null && ContainerProcessPool.bringToFront(
                context, existing.slot, app, existing.instanceId)) return
        hub.settings.launched(app)
        engine.launch(space, app).valueOrThrow()
    }
    suspend fun stop(app: String) {
        engine.stop(space, app).valueOrThrow()
        if (hub.current == app) hub.current = ""
    }
    fun hasPack(app: String) = resourcePack(context.filesDir, app).isFile

    suspend fun scripts(app: String, remove: Boolean): String = withContext(Dispatchers.IO) {
        val pack = resourcePack(context.filesDir, app)
        if (remove) {
            if (pack.exists()) check(pack.delete())
            return@withContext "已移除中文资源，停止副本再启动生效"
        }
        val apk = (engine as? MiniContainerEngine)?.snapshot(space, app)
            ?: throw OperationError("当前容器无法读取资源")
        val terms = hub.lexicon.list(app, manualOnly = true).associate { it.original to it.result }
        if (terms.isEmpty()) throw OperationError("请先在专属词库导入翻译表")
        if (context.filesDir.usableSpace < apk.length() * 2 + 67108864L)
            throw OperationError("生成临时文件需要额外存储空间")
        val counts = try { UnityArchive.build(apk, pack, terms) }
        catch (_: Exception) { throw OperationError("未生成资源。请检查脚本格式、词条匹配、长度及可用空间。原资源未变更。") }
        "已生成 ${counts.scripts} 个脚本，替换 ${counts.lines} 行。停止副本再启动生效"
    }

    suspend fun remove(app: String) {
        stop(app)
        engine.uninstall(space, app).valueOrThrow()
        withContext(Dispatchers.IO) { hub.lexicon.clear(app, manual = true) }
        hub.unity.clear(app)
        resourcePack(context.filesDir, app).delete()
        hub.settings.remove(app)
        hub.notifyChange(app)
    }
    suspend fun clearData(app: VirtualApp) {
        stop(app.packageName)
        val instance = app.instances.firstOrNull() ?: return
        hub.unity.clear(app.packageName)
        engine.clearInstanceData(space, app.packageName, instance.id).valueOrThrow()
    }

    suspend fun installed(): List<Installed> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .mapNotNull { info ->
                val app = info.activityInfo.applicationInfo
                if (app.packageName == context.packageName) null else Installed(
                    info.loadLabel(pm).toString(), app.packageName,
                    listOf(app.sourceDir) + app.splitSourceDirs.orEmpty()
                )
            }.distinctBy { it.name }.sortedBy { it.label.lowercase() }
    }
}
