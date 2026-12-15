package com.coke.nestspace

import androidx.activity.compose.LocalActivity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.coke.nestspace.container.ContainerProcessPool
import com.coke.nestspace.data.VirtualApp
import io.linguaspace.Sessions
import io.linguaspace.isUnity
import io.linguaspace.translation.*
import kotlinx.coroutines.*

@Composable internal fun AppDetails(
    app: VirtualApp, hub: Hub, sessions: Sessions, run: Action, revision: Int,
    close: () -> Unit, refresh: () -> Unit
) {
    val name = app.packageName
    var terms by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf("") }
    if (terms) {
        BackHandler { terms = false }
        Text("专属词库与翻译记录 · ${app.label}", fontWeight = FontWeight.Bold)
        Terms(name, hub, run, revision)
        return
    }
    val settings = hub.settings
    val p = remember(name, revision) { settings.get(name) }
    fun update(profile: Profile) {
        settings.set(name, profile)
        hub.notifyChange(name)
        refresh()
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Panel {
            Text(app.label, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Detail("$name   ·   ${app.versionName ?: app.versionCode}")
            if (app.isUnity) Detail("尝试直接翻译 Unity IL2CPP 场景中的 Text、TextMeshPro 和 TextMesh 组件。逐字对白稳定后再翻译。TextMeshPro 缺字时尝试使用系统中文字体。贴图文字不处理。")
            if (app.isUnity) {
                hub.unity.report(name)?.let { report ->
                    val info = when (report.status) {
                        -10 -> "场景包含输入框，已暂停"
                        -14 -> "受保护窗口，已暂停"
                        in 0..384 -> "上次读到 ${report.status} 个文本组件"
                        else -> "适配暂不可用（${report.status}）"
                    }
                    Detail("$info · 累计回写 ${report.writes} 次 · 恢复 ${report.restores} 次")
                    Detail("本次会话中有 ${hub.unity.pending(name).size} 条待译，可在专属词库中补译。")
                }
            }
            Detail("签名 SHA-256   ${app.signatureSha256.take(20)}…")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { run { sessions.launch(name); "" } }) { Text("启动") }
                OutlinedButton(onClick = { run { sessions.stop(name); "已停止" } }) { Text("停止") }
                TextButton(onClick = { settings.star(name); refresh() }) {
                    Text(if (settings.favorite(name)) "取消收藏" else "收藏")
                }
            }
        }
        Panel {
            Toggle("显示简体中文", p.enabled) { update(p.copy(enabled = it)) }
            Toggle("允许在线翻译", p.online) { if (it) ask = "online" else update(p.copy(online = false)) }
            Detail("源语言")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Source.entries.forEach { source ->
                    FilterChip(selected = source == p.source, onClick = { update(p.copy(source = source)) },
                        label = { Text(source.title) })
                }
            }
            OutlinedButton(onClick = { terms = true }, modifier = Modifier.fillMaxWidth()) { Text("专属词库与翻译记录") }
            if (app.isUnity) {
                val installed = sessions.hasPack(name)
                Detail(if (installed) "已生成中文剧情资源。修改词库或更新游戏后请重新生成。"
                    else "实验功能 · 用专属词库生成独立剧情资源。仅支持部分 Unity 2021 游戏，生成时需预留约两份游戏资源的空间。")
                Row {
                    OutlinedButton(onClick = { run { sessions.scripts(name, false) } }) {
                        Text(if (installed) "重新生成" else "生成中文剧情")
                    }
                    if (installed) TextButton(onClick = { run { sessions.scripts(name, true) } }) { Text("移除资源") }
                }
                Detail("生成、移除和切换剧情语言后，需停止副本再启动。请先保存进度。")
            }
            Toggle("安全启动", p.safe) { update(p.copy(safe = it)) }
            Detail("安全模式保留容器，停用界面汉化。连续两次未能进入页面后，下次启动自动开启。")
        }
        Panel {
            Text("副本管理", fontWeight = FontWeight.Bold)
            Detail("只操作译界内的副本。删除副本将同时删除专属词库、缓存和配置。")
            Row {
                TextButton(onClick = { ask = "clear" }) { Text("清空数据") }
                TextButton(onClick = { ask = "remove" }) { Text("删除副本", color = colors.error) }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
    when (ask) {
        "online" -> Confirm("允许发送界面文本？",
            "本地未命中的界面文字将发送到 ${settings.endpoint.base}。过滤可能遗漏私人内容，仅对可信应用开启。更换服务地址后需要重新授权。",
            { ask = "" }) { update(p.copy(online = true)) }
        "clear" -> Confirm("清空副本数据？", "将停止应用并清除副本内的登录和文件。此操作无法撤销。",
            { ask = "" }) { run { sessions.clearData(app); "已清空副本数据" } }
        "remove" -> Confirm("删除 ${app.label} 的副本？", "副本内所有数据和词库将被删除，此操作无法撤销。",
            { ask = "" }) { run { sessions.remove(name); close(); "已删除副本" } }
    }
}

@Composable internal fun Terms(app: String, hub: Hub, run: Action, revision: Int) {
    val resolver = LocalContext.current.contentResolver
    var query by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf(emptyList<Entry>()) }
    var pending by remember(app) { mutableStateOf(emptyList<String>()) }
    var edit by remember { mutableStateOf<Entry?>(null) }
    var delete by remember { mutableStateOf<Entry?>(null) }
    var csv by remember { mutableStateOf(false) }
    val lexicon = hub.lexicon
    LaunchedEffect(app, query, revision) {
        pending = hub.unity.pending(app).filter { query in it }
        delay(120)
        entries = withContext(Dispatchers.IO) { runCatching { lexicon.list(app, query) }.getOrDefault(emptyList()) }
    }
    val load = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) run {
            val n = withContext(Dispatchers.IO) {
                val bytes = requireNotNull(resolver.openInputStream(uri)).use { it.readNBytes(4_194_305) }
                require(bytes.size <= 4_194_304)
                val count = lexicon.import(app, bytes.toString(Charsets.UTF_8))
                hub.unity.pending(app).forEach { if (lexicon.manual(app, it) != null) hub.unity.resolved(app, it) }
                count
            }
            hub.notifyChange(app)
            "已导入 $n 条词条"
        }
    }
    val save = rememberLauncherForActivityResult(CreateDocument("text/plain")) { uri ->
        if (uri != null) run {
            withContext(Dispatchers.IO) {
                val payload = lexicon.export(app, csv)
                requireNotNull(resolver.openOutputStream(uri, "wt")).bufferedWriter().use { it.write(payload) }
            }
            "已导出人工词条"
        }
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Detail(if (app.isBlank()) "全局词库适用于全部应用。专属修正优先，可在应用设置中管理。"
                else "点击记录修正译文。专属修正优先于全局词库。")
        }
        item { OutlinedTextField(query, { query = it }, placeholder = { Text("检索原文或译文") }, singleLine = true,
            modifier = Modifier.fillMaxWidth()) }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { edit = Entry(app, "", "", true) }) { Text("新词条") }
                TextButton(onClick = { load.launch(arrayOf("*/*")) }) { Text("导入") }
                TextButton(onClick = { csv = false; save.launch("lingua.json") }) { Text("导出 JSON") }
                TextButton(onClick = { csv = true; save.launch("lingua.csv") }) { Text("导出 CSV") }
            }
        }
        if (pending.isNotEmpty()) {
            item {
                Detail("Unity 待译 · 最近 100 条，仅在内存中保留。点击原文填写译文。")
                TextButton(onClick = {
                    hub.unity.clear(app)
                    pending = emptyList()
                }) { Text("清除本次待译与统计") }
            }
            items(pending) { original ->
                Text(original, modifier = Modifier.fillMaxWidth().clickable {
                    edit = Entry(app, original, "", true)
                }.padding(vertical = 8.dp))
                HorizontalDivider()
            }
        }
        if (entries.isEmpty() && pending.isEmpty()) item { Detail("暂无匹配词条") }
        items(entries) { row ->
            Row(Modifier.fillMaxWidth().clickable { edit = row }.padding(vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Detail(row.original)
                    Text(row.result, fontWeight = FontWeight.Bold)
                    Detail(if (row.manual) "人工词条" else "翻译缓存")
                }
                TextButton(onClick = { delete = row }) { Text("删除") }
            }
            HorizontalDivider()
        }
        if (entries.size == 200) item { Detail("已展示最近 200 项，可通过搜索缩小范围。") }
    }
    edit?.let { entry ->
        var original by remember(entry) { mutableStateOf(entry.original) }
        var result by remember(entry) { mutableStateOf(entry.result) }
        val valid = TextPolicy.accepts(original) && TextPolicy.valid(original, result)
        AlertDialog(onDismissRequest = { edit = null }, title = { Text("人工修正") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(original, { original = it }, label = { Text("原文") }, enabled = entry.original.isEmpty())
                OutlinedTextField(result, { result = it }, label = { Text("简体中文") })
                Detail("数字、换行及占位符须与原文一致。")
            }
        }, confirmButton = { TextButton(enabled = valid, onClick = {
            edit = null
            run {
                withContext(Dispatchers.IO) { lexicon.write(Entry(app, original, result, true)) }
                hub.unity.resolved(app, original)
                hub.notifyChange(app)
                "已保存"
            }
        }) { Text("保存") } }, dismissButton = { TextButton(onClick = { edit = null }) { Text("取消") } })
    }
    delete?.let { row ->
        Confirm("删除词条？", row.original, { delete = null }) {
            run { withContext(Dispatchers.IO) { lexicon.remove(row) }; hub.notifyChange(app); "已删除" }
        }
    }
}

@Composable internal fun Engine(hub: Hub, run: Action) {
    val ctx = LocalActivity.current ?: return
    DisposableEffect(ctx) {
        ctx.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { ctx.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    val cfg = hub.settings
    var base by remember { mutableStateOf(cfg.endpoint.base) }
    var model by remember { mutableStateOf(cfg.endpoint.model) }
    var prompt by remember { mutableStateOf(cfg.endpoint.prompt) }
    var timeout by remember { mutableStateOf(cfg.endpoint.timeout.toString()) }
    var batch by remember { mutableStateOf(cfg.endpoint.batch.toString()) }
    var concurrent by remember { mutableStateOf(cfg.endpoint.concurrency == 2) }
    var secret by remember { mutableStateOf("") }
    var present by remember { mutableStateOf(cfg.key.isNotEmpty()) }
    fun apply() {
        val new = Endpoint(base.trim(), model.trim(), prompt, timeout.toIntOrNull() ?: 0,
            batch.toIntOrNull() ?: 0, if (concurrent) 2 else 1)
        val changed = new.base != cfg.endpoint.base
        val key = secret.ifBlank { if (changed) "" else cfg.key }
        cfg.update(new, key)
        secret = ""
        present = key.isNotBlank()
        hub.notifyChange()
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel {
            Text("本地优先", fontWeight = FontWeight.Bold)
            Detail("离线使用内置词库、人工修正和已缓存译文。在线翻译须在每个应用中单独开启。")
        }
        Panel {
            Text("OpenAI 兼容接口", fontWeight = FontWeight.Bold)
            OutlinedTextField(base, { base = it }, label = { Text("HTTPS 接口根地址，含版本路径") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(model, { model = it }, label = { Text("模型名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(secret, { secret = it }, label = { Text(if (present) "本次会话已有密钥" else "本次会话 API Key") },
                visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
            Detail("密钥不落盘。更换接口地址会撤销所有应用的在线授权，并且不沿用旧密钥。")
            OutlinedTextField(prompt, { prompt = it }, label = { Text("翻译提示词") }, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(timeout, { timeout = it }, label = { Text("超时 3–45 秒") }, modifier = Modifier.weight(1f))
                OutlinedTextField(batch, { batch = it }, label = { Text("每批 1–16 条") }, modifier = Modifier.weight(1f))
            }
            Toggle("允许两个并行请求", concurrent) { concurrent = it }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                Button(onClick = { run { apply(); "已保存" } }) { Text("保存") }
                TextButton(onClick = { run {
                    apply()
                    if (!present) "请先填写会话密钥" else {
                        val result = withContext(Dispatchers.IO) {
                            val endpoint = cfg.endpoint
                            hub.engine.translate(listOf("Settings"), Source.EN, endpoint, cfg.keyFor(endpoint)).first()
                        }
                        result?.let { "Settings → $it" } ?: "返回格式不正确"
                    }
                } }) { Text("保存并测试") }
                TextButton(onClick = {
                    cfg.update(cfg.endpoint, ""); secret = ""; present = false; hub.notifyChange()
                }) { Text("清除密钥") }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable internal fun Running(hub: Hub, sessions: Sessions,
    slots: List<ContainerProcessPool.RunningSlot>, run: Action, refresh: () -> Unit) {
    var clear by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    var cap by remember { mutableFloatStateOf(hub.settings.cacheMb.toFloat()) }
    var low by remember { mutableStateOf(ContainerProcessPool.slotLimitMode(ctx) == 1) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel {
            Text("运行实例 · ${slots.size}", fontWeight = FontWeight.Bold)
            slots.forEach { slot ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Detail("${slot.packageName}\n${slot.memoryKb / 1024} MB", Modifier.weight(1f))
                    TextButton(onClick = { run { sessions.stop(slot.packageName); "已停止" } }) { Text("停止") }
                }
            }
            Toggle("省内存模式", low) { value ->
                low = value
                run {
                    withContext(Dispatchers.IO) { ContainerProcessPool.applySlotLimit(ctx, if (value) 1 else 2) }
                    "已更新"
                }
            }
            Detail("开启后只保留一个运行实例，超出限制的后台副本将停止。系统仍可能回收进程。")
            OutlinedButton(onClick = refresh) { Text("刷新状态") }
        }
        Panel {
            Text("翻译缓存 · ${cap.toInt()} MB", fontWeight = FontWeight.Bold)
            Slider(cap, { cap = it }, valueRange = 4f..256f, onValueChangeFinished = { hub.settings.cacheMb = cap.toInt() })
            Detail("本次命中 ${hub.hits.get()} 条 · 在线请求 ${hub.calls.get()} 次\n${hub.status}")
            TextButton(onClick = { clear = true }) { Text("清空自动翻译缓存") }
        }
        Panel {
            Text("译界 0.3 · Android 17 / ARM64", fontWeight = FontWeight.Bold)
            Detail("实验版仅适用于可信应用。副本共享宿主 UID，隔离有局限。仅汉化支持的原生文字控件，遇到不兼容内容保留原文。")
            Detail("容器基于 NestSpace（Apache 2.0）。第三方声明随安装包提供。")
        }
        Spacer(Modifier.height(20.dp))
    }
    if (clear) Confirm("清空自动翻译缓存？", "保留人工词条和专属配置。", { clear = false }) {
        run { withContext(Dispatchers.IO) { hub.lexicon.clear() }; hub.notifyChange(); "已清空缓存" }
    }
}
