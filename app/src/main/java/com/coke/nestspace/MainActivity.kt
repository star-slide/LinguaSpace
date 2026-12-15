package com.coke.nestspace

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coke.nestspace.container.ContainerProcessPool
import com.coke.nestspace.data.VirtualApp
import io.linguaspace.*
import io.linguaspace.translation.*
import kotlinx.coroutines.*

class MainActivity : ComponentActivity() {
    private val returning = mutableIntStateOf(0)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val sessions = Sessions(application)
        setContent {
            val scheme = if (isSystemInDarkTheme()) darkColorScheme(
                primary = Color(0xff84ddc5), onPrimary = Color(0xff00382f),
                surface = Color(0xff101b1c), background = Color(0xff101b1c),
                surfaceContainer = Color(0xff1b2a2b), primaryContainer = Color(0xff134b45),
                onPrimaryContainer = Color(0xffa6f1db)
            ) else lightColorScheme(
                primary = Color(0xff006b5c), onPrimary = Color.White,
                surface = Color(0xfff5f8f7), background = Color(0xfff5f8f7),
                surfaceContainer = Color.White, primaryContainer = Color(0xffd2f3e8),
                onPrimaryContainer = Color(0xff083e37)
            )
            MaterialTheme(colorScheme = scheme) { Home(sessions, returning.intValue) }
        }
    }
    override fun onResume() { super.onResume(); returning.intValue++ }
}

internal val colors @Composable get() = MaterialTheme.colorScheme

@Composable internal fun Title(text: String) {
    Text(text, fontSize = 25.sp, fontWeight = FontWeight.Bold, color = colors.onSurface)
}

@Composable internal fun Detail(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = colors.onSurfaceVariant, fontSize = 13.sp, lineHeight = 20.sp)
}

@Composable internal fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Surface(color = colors.surfaceContainer, shape = RoundedCornerShape(21.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable internal fun Toggle(title: String, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f))
        Switch(enabled, change)
    }
}

@Composable internal fun Confirm(title: String, text: String, cancel: () -> Unit, yes: () -> Unit) {
    AlertDialog(onDismissRequest = cancel, title = { Text(title) }, text = { Text(text) },
        confirmButton = { TextButton(onClick = { cancel(); yes() }) { Text("确认") } },
        dismissButton = { TextButton(onClick = cancel) { Text("取消") } })
}

internal typealias Action = (suspend () -> String) -> Unit

@Composable private fun Home(sessions: Sessions, returning: Int) {
    val ctx = LocalContext.current
    val hub = remember { Hub.get(ctx) }
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf("") }
    var apps by remember { mutableStateOf(listOf<VirtualApp>()) }
    var slots by remember { mutableStateOf(listOf<ContainerProcessPool.RunningSlot>()) }
    var showImport by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf(listOf<String>()) }
    var busy by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    fun toast(text: String) { if (text.isNotBlank()) Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show() }
    val run: Action = { task ->
        if (!busy) scope.launch {
            busy = true
            try {
                // Launch returns before the system creates the slot process. Querying
                // liveness here can evict its reservation. Refresh on host resume.
                val feedback = task()
                if (feedback.isNotEmpty()) { toast(feedback); revision++ }
            }
            catch (e: CancellationException) { throw e }
            catch (e: OperationError) { error = e.description }
            catch (e: ApiFailure) { error = "接口返回 HTTP ${e.status}，请检查地址、模型和会话密钥。" }
            catch (e: IllegalArgumentException) { error = "请检查输入格式、占位符及配置范围。" }
            catch (e: Exception) { error = "操作失败 · ${e.javaClass.simpleName}。原始应用和安装文件未变更。" }
            finally { busy = false }
        }
    }
    val files = rememberLauncherForActivityResult(OpenMultipleDocuments()) { list ->
        pending = list.map(Uri::toString)
    }
    LaunchedEffect(returning, revision, tab) {
        runCatching {
            apps = sessions.catalog().sortedWith(compareByDescending<VirtualApp> { hub.settings.favorite(it.packageName) }
                .thenByDescending { it.instances.maxOfOrNull { i -> i.lastLaunchedAt } ?: 0L })
            slots = withContext(Dispatchers.IO) { ContainerProcessPool.runningSlots(ctx) }
        }.onFailure { if (it !is CancellationException) error = "应用库读取失败" }
    }
    val current = apps.firstOrNull { it.packageName == selected }
    val pages = listOf("应用库", "词库", "翻译引擎", "运行")
    BackHandler(selected.isNotEmpty() || tab != 0) {
        if (selected.isNotEmpty()) selected = "" else tab = 0
    }
    Scaffold(bottomBar = {
        if (selected.isEmpty()) NavigationBar(containerColor = colors.surfaceContainer) {
            pages.forEachIndexed { i, name ->
                NavigationBarItem(selected = tab == i, onClick = { tab = i },
                    icon = { Text(listOf("▦", "文", "译", "◉")[i], fontWeight = FontWeight.Bold, fontSize = 19.sp) },
                    label = { Text(name) }, colors = NavigationBarItemDefaults.colors(
                        indicatorColor = colors.primaryContainer, selectedIconColor = colors.primary))
            }
        }
    }) { insets ->
        Column(Modifier.padding(insets).padding(horizontal = 20.dp).fillMaxSize()) {
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (selected.isNotEmpty()) TextButton(onClick = { selected = "" }) { Text("‹ 返回") }
                Title(if (current != null) "应用设置" else if (tab == 0) "译界" else pages[tab])
                Spacer(Modifier.weight(1f))
                if (tab == 0 && current == null)
                    Button(onClick = { showImport = true }, enabled = !busy) { Text("＋ 添加应用") }
            }
            Spacer(Modifier.height(16.dp))
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            when {
                current != null -> AppDetails(current, hub, sessions, run, revision + returning,
                    close = { selected = "" }, refresh = { revision++ })
                tab == 0 -> LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                    item {
                        Surface(color = Color(0xff103c42), shape = RoundedCornerShape(24.dp)) {
                            Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("LINGUASPACE     /     01", color = Color(0xff89dcca), letterSpacing = 2.sp, fontSize = 11.sp)
                                Text(if (apps.isEmpty()) "从一个应用开始" else "已添加 ${apps.size} 个应用", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                Text(if (apps.isEmpty()) "导入可信应用的副本，保留原安装和数据。默认只使用本地词库。" else
                                    "运行中 ${slots.size} / 2  ·  简中  ·  ${if (hub.settings.key.isBlank()) "本地翻译" else "在线接口就绪"}",
                                    color = Color(0xffc1dfda), fontSize = 14.sp, lineHeight = 22.sp)
                            }
                        }
                    }
                    if (apps.isEmpty()) item { Panel {
                        Text("使用提示", fontWeight = FontWeight.Bold)
                        Detail("1   点击右上角添加应用，选择已安装的应用或 APK 文件。")
                        Detail("2   点击启动，在容器内使用独立副本。")
                        Detail("3   从系统快捷设置中添加「译界 · 汉化」，随时切换原文。")
                    } } else item {
                        OutlinedTextField(query, { query = it }, placeholder = { Text("搜索应用名称或包名") },
                            singleLine = true, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth())
                    }
                    items(apps.filter { it.label.contains(query, true) || it.packageName.contains(query, true) },
                        key = { it.packageName }) { app ->
                        val name = app.packageName
                        val profile = hub.settings.get(name)
                        Surface(color = colors.surfaceContainer, shape = RoundedCornerShape(20.dp)) {
                            Row(Modifier.fillMaxWidth().clickable { selected = name }.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                app.icon?.let { Image(it, null, Modifier.size(44.dp)) }
                                Column(Modifier.weight(1f)) {
                                    Text((if (hub.settings.favorite(name)) "★ " else "") + app.label, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Detail((if (slots.any { it.packageName == name }) "运行中 · " else "") +
                                        when { profile.safe -> "安全模式"; !profile.enabled -> "原文"; app.isUnity -> "Unity · IL2CPP 试验版"; profile.online -> "允许在线"; else -> "本地翻译" })
                                }
                                FilledTonalButton(onClick = { run { sessions.launch(name); "" } }, enabled = !busy) { Text("启动") }
                            }
                        }
                    }
                }
                tab == 1 -> Terms("", hub, run, revision)
                tab == 2 -> Engine(hub, run)
                else -> Running(hub, sessions, slots, run) { revision++ }
            }
        }
    }
    if (showImport) AlertDialog(onDismissRequest = { showImport = false },
        title = { Text("添加应用") }, text = { Text("导入文件时，请同时选择同一版本的 base.apk 和全部分包。") },
        confirmButton = { TextButton(onClick = { showImport = false; picker = true }) { Text("已安装的应用") } },
        dismissButton = { TextButton(onClick = { showImport = false; files.launch(arrayOf("*/*")) }) { Text("选择 APK 文件") } })
    if (picker) Picker(sessions, { picker = false }) { picker = false; pending = it.paths }
    if (pending.isNotEmpty()) {
        val importSet = pending
        Confirm("仅导入可信应用", "将复制 ${pending.size} 个文件。同包名、同签名的导入会更新已有副本。目标代码与译界共享系统 UID，可以联网，可能访问宿主数据。请勿导入不可信应用或输入敏感凭据。",
            { pending = emptyList() }) { run { val imported = sessions.install(importSet); "已添加 ${imported.label}" } }
    }
    if (error.isNotEmpty()) AlertDialog(onDismissRequest = { error = "" }, title = { Text("未完成操作") },
        text = { Text(error) }, confirmButton = { TextButton(onClick = { error = "" }) { Text("知道了") } })
}

@Composable private fun Picker(sessions: Sessions, close: () -> Unit, select: (Installed) -> Unit) {
    var all by remember { mutableStateOf<List<Installed>?>(null) }
    var search by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { all = runCatching { sessions.installed() }.getOrDefault(emptyList()) }
    AlertDialog(onDismissRequest = close, title = { Text("已安装的应用") }, text = {
        Column {
            OutlinedTextField(search, { search = it }, placeholder = { Text("搜索") }, singleLine = true)
            if (all == null) LinearProgressIndicator() else if (all.isNullOrEmpty()) Detail("没有可见的启动应用")
            LazyColumn(Modifier.heightIn(max = 410.dp)) {
                items(all.orEmpty().filter { it.label.contains(search, true) || it.name.contains(search, true) }) { app ->
                    Column(Modifier.fillMaxWidth().clickable { select(app) }.padding(vertical = 12.dp)) {
                        Text(app.label, fontWeight = FontWeight.Bold)
                        Detail(app.name)
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = close) { Text("取消") } })
}

