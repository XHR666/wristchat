package io.github.xhr666.wristchat.ui.screens

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.xhr666.wristchat.WristChatApp
import io.github.xhr666.wristchat.data.*
import io.github.xhr666.wristchat.ui.*
import io.github.xhr666.wristchat.ui.settings.SettingsViewModel
import io.github.xhr666.wristchat.ui.settings.SettingsViewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private val CATS = SettingsCatalog.root
private val CAT_TITLE = SettingsCatalog.entries.associate { it.key to it.title } +
    mapOf("mp_models" to "默认模型", "mp_prompts" to "提示词", "pref_model" to "模型参数",
        "pref_ui" to "界面", "pref_theme" to "主题", "pref_notify" to "通知",
        "pref_general" to "常规", "pref_net" to "网络", "quick" to "输入设置")

@Composable
fun SettingsMenuScreen(settings: SettingsStore) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as WristChatApp
    val vm: SettingsViewModel = viewModel(factory = SettingsViewModelFactory(app))
    val warn by vm.sessionWarn.observeAsState(false)
    var openCat by rememberSaveable { mutableStateOf<String?>(null) }
    var sponsorOpen by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val currentPage = LocalCurrentPage.current
    LaunchedEffect(currentPage) {
        if (currentPage == 3) vm.refreshSizes()
    }

    Box(Modifier.fillMaxSize()) {
        // 菜单常驻组合:分类页右滑返回时下面露出的就是它(不再黑屏)
        ScreenScaffold(title = "设置", showTimeAlways = true,
            scrollIndicator = if (openCat == null && !sponsorOpen) listState else null) {
            val c = LocalWrist.current
            Column(Modifier.fillMaxSize()) {
                if (warn) Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(c.warningBg)
                        .border(1.dp, c.warning.copy(alpha = 0.42f), RoundedCornerShape(14.dp))
                        .padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Warning, contentDescription = null, tint = c.warning, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("会话内容占用过多，建议清理", color = c.warning, fontSize = 11.sp,
                        fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f), maxLines = 2)
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "关闭提示",
                        tint = c.warning,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { vm.dismissStorageWarn() }
                            .padding(4.dp)
                            .size(14.dp),
                    )
                }
                LazyColumn(state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    // 圆表:首项居中 + 末项也能滚到中间(官方 ScalingLazyColumn 的居中语义)
                    contentPadding = PaddingValues(
                        start = 18.dp, end = 18.dp,
                        top = LocalListCenterPad.current,
                        bottom = LocalListBottomPad.current),
                ) {
                    items(CATS.size) { i ->
                        when (val row = CATS[i]) {
                            is SettingsCatalog.Row.Head -> Text(
                                row.title,
                                color = c.hint,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().centerFocus().padding(top = 10.dp, bottom = 3.dp),
                            )
                            is SettingsCatalog.Row.Entry -> WCard(row.title, row.desc, showChevron = true) {
                                if (row.key == "sponsor") sponsorOpen = true else openCat = row.key
                            }
                        }
                    }
                }
            }
            RotaryList(listState, enabled = RotaryGate.listen(LocalCurrentPage.current == 3, openCat != null || sponsorOpen))
        }
        openCat?.let { cat ->
            CategoryScreen(settings, vm, cat) { openCat = null }
        }
        if (sponsorOpen) {
            SideEffect { PagerLock.locked = true }
            DisposableEffect(Unit) { onDispose { PagerLock.locked = false } }
            SponsorPage { sponsorOpen = false }
        }
    }
}

@Composable
fun CategoryScreen(settings: SettingsStore, vm: SettingsViewModel, cat: String, onBack: () -> Unit) {
    val dialogs = remember { DialogController() }
    val listState = rememberLazyListState()
    var syncOpen by rememberSaveable { mutableStateOf(false) }
    var logPage by rememberSaveable { mutableStateOf<String?>(null) }  // crash / anr / run
    var sponsorOpen by rememberSaveable { mutableStateOf(false) }
    var subPage by rememberSaveable { mutableStateOf<String?>(null) }  // mp_models / mp_prompts

    // 分类页/同步页期间锁定横滑翻页:SideEffect 提交后写(不在组合期直接写)
    SideEffect { PagerLock.locked = true }
    DisposableEffect(Unit) { onDispose { PagerLock.locked = false } }
    LaunchedEffect(cat) { vm.refreshSizes() }

    settings.rev   // 订阅设置变化:服务商/Key/地址等改完立即反映到界面
    Box(Modifier.fillMaxSize()) {
        // 分类页本体:右滑跟手退出时,下面露出的是设置菜单(由上层组合提供)
        SwipeBackContainer(onBack = onBack) {
            ScreenScaffold(title = CAT_TITLE[cat] ?: "设置",
                actions = { SmallIconAction(Icons.Filled.KeyboardArrowLeft, "返回") { onBack() } },
                onHeaderSwipeBack = onBack,
                scrollIndicator = if (!syncOpen && logPage == null) listState else null) {
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 18.dp, end = 18.dp,
                        top = LocalListCenterPad.current,
                        bottom = LocalListBottomPad.current)) {
                    settings.rev
                    when (cat) {
                        "service" -> serviceRows(settings, dialogs)
                        "quick" -> quickRows(settings, dialogs)
                        "skills" -> skillRows(settings, vm, dialogs)
                        "assistant" -> assistantRows(settings, vm, dialogs)
                        "backup" -> backupRows(settings, vm, dialogs)
                        "storage" -> storageRows(settings, vm, dialogs)
                        "security" -> securityRows(settings, dialogs)
                        "about" -> {
                            updateRows(settings, dialogs)
                            aboutRows(dialogs)
                        }
                        "logs" -> logRows(dialogs) { logPage = it }
                        "search" -> searchRows(settings, dialogs)
                        "sync" -> item { WCard("打开同步", "四位 PIN，只在同一局域网") { syncOpen = true } }
                        "models_prompts" -> modelsPromptsRows(settings, dialogs) { subPage = it }
                        "prefs" -> prefRows { subPage = it }
                        "pref_ui" -> uiPrefRows(settings, dialogs)
                        "pref_theme" -> themePrefRows(settings, dialogs)
                        "pref_notify" -> notifyRows(settings, dialogs)
                        "pref_general" -> generalRows(settings, dialogs) { subPage = it }
                        "pref_model" -> modelParamRows(settings, dialogs)
                        "pref_net" -> netRows(settings, dialogs)
                        "mp_models" -> defaultModelRows(settings, dialogs)
                        "mp_prompts" -> promptRows(settings, dialogs)
                    }
                }
                RotaryList(listState, enabled = RotaryGate.listen(
                    LocalCurrentPage.current == 3,
                    syncOpen || logPage != null || subPage != null || sponsorOpen,
                ))
            }
        }
        // 子页(默认模型 / 提示词):叠在分类页之上,右滑返回露出上一层
        subPage?.let { sp ->
            CategoryScreen(settings, vm, sp, onBack = { subPage = null })
        }
        // 同步页 / 日志页:叠在分类页之上,返回时露出分类页
        if (syncOpen) {
            SyncOverlay(settings, vm) { syncOpen = false }
        }
        if (sponsorOpen) {
            SponsorPage { sponsorOpen = false }
        }
        logPage?.let { t ->
            val app = LocalContext.current.applicationContext as WristChatApp
            LogViewerScreen(
                title = when (t) { "crash" -> "崩溃日志"; "anr" -> "ANR/卡死日志"; "sess" -> "会话自检"; else -> "运行日志" },
                load = when (t) {
                    "crash" -> { { app.crashLogText() } }
                    "anr" -> { { app.anrLogText() } }
                    "sess" -> { { sessionSelfCheck(app) } }
                    else -> { {
                        io.github.xhr666.wristchat.data.AppLog.read().ifBlank { "(空)" }
                    } }
                },
                onBack = { logPage = null },
            )
        }
    }
    WDialogHost(dialogs)
}

// ---------- 各行内容 ----------

/** 偏好设置:主题、通知、常规、界面、网络。颜色模式在圆表上没有对应能力，不放。 */
private fun contextLimitLabel(n: Int): String =
    if (n <= 0) "不限制。输入 0 表示不限制，否则越大越好，推荐 0 或 20 以上"
    else "最近 $n 条。输入 0 表示不限制，否则越大越好，推荐 0 或 20 以上"

private fun maxTokenLabel(n: Int): String =
    if (n <= 0) "无限制。留空表示无限制" else "$n。留空表示无限制"

private fun editMaxTokens(s: SettingsStore, d: DialogController) {
    d.input("最大 Token 数", if (s.maxTokens <= 0) "" else s.maxTokens.toString(), ok = "保存") { raw ->
        val t = raw.trim()
        if (t.isEmpty()) {
            s.maxTokens = 0
            return@input
        }
        val n = t.toIntOrNull()
        if (n == null || n < 0) d.text("提示", "请输入非负整数，或留空表示无限制")
        else s.maxTokens = n.coerceAtMost(1_000_000)
    }
}

private fun LazyListScope.prefRows(openSub: (String) -> Unit) {
    item { WCard("主题", "浅色 / 深色 / AMOLED", showChevron = true) { openSub("pref_theme") } }
    item { WCard("通知", "更新提醒 / 回复完成", showChevron = true) { openSub("pref_notify") } }
    item { WCard("常规", "思考 / 参数 / 输入", showChevron = true) { openSub("pref_general") } }
    item { WCard("界面", "消息显示 / 字体 / 代码块", showChevron = true) { openSub("pref_ui") } }
    item { WCard("网络", "User-Agent / 超时", showChevron = true) { openSub("pref_net") } }
}

private fun LazyListScope.uiPrefRows(s: SettingsStore, d: DialogController) {
    s.rev
    item { WToggle("启用 LaTeX 渲染", s.latexEnabled, subtitle = "使用 LaTeX 语法渲染数学表达式和公式") { s.latexEnabled = it } }
    item { WToggle("在消息中显示日期和时间", s.showMessageTime, subtitle = "在每条消息下方显示日期和时间") { s.showMessageTime = it } }
    item { WCard("聊天字体", ChatFont.label(s.chatFont)) {
        d.choice("聊天字体", ChatFont.ids.map { ChatFont.label(it) }, ChatFont.ids.indexOf(ChatFont.normalize(s.chatFont))) { i ->
            s.chatFont = ChatFont.ids[i]
        }
    } }
    item { WCard("文字对齐", when (s.textAlignMode) { "center" -> "居中"; "right" -> "右对齐"; else -> "左对齐" }) {
        val opts = listOf("左对齐", "居中", "右对齐")
        val ids = listOf("left", "center", "right")
        d.choice("文字对齐", opts, ids.indexOf(s.textAlignMode).coerceAtLeast(0)) { i -> s.textAlignMode = ids[i] }
    } }
    item { WToggle("每行从右往左读", s.textRtl) { s.textRtl = it } }
    item { WToggle("用户和回复换边", s.messageSwap) { s.messageSwap = it } }
    item { WToggle("代码块自动换行", s.codeWrap) { s.codeWrap = it } }
    item {
        val act = LocalContext.current as? android.app.Activity
        WCard("字体大小", "%.2f".format(s.displayScale)) {
            val opts = (0 until 9).map { 0.9f + it * 0.05f }
            d.choice("字体大小", opts.map { "%.2f".format(it) }, ScaleOptionMatch.nearestIndex(opts, s.displayScale)) { i ->
                s.displayScale = opts[i]; act?.recreate()
            }
        }
    }
}

private fun LazyListScope.themePrefRows(s: SettingsStore, d: DialogController) {
    s.rev
    item {
        WCard("主题", themeName(s.theme)) {
            val ids = listOf("light", "dark", "amoled")
            d.choice("主题", ids.map { themeName(it) }, ids.indexOf(s.theme).coerceAtLeast(0)) { i ->
                // 颜色从设置版本重组，不重建 Activity。重建会把主题页退回设置根目录。
                s.theme = ids[i]
            }
        }
    }
}

private fun LazyListScope.notifyRows(s: SettingsStore, d: DialogController) {
    s.rev
    item {
        val ctx = LocalContext.current
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) s.notifyUpdate = true
        }
        WToggle("更新提醒", s.notifyUpdate) { on ->
            if (!on) s.notifyUpdate = false
            else if (android.os.Build.VERSION.SDK_INT >= 33 &&
                androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                d.confirm("即将离开", "将向系统申请通知权限", ok = "继续") {
                    launcher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }
            } else s.notifyUpdate = true
        }
    }
    item {
        val ctx = LocalContext.current
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) s.notifyReply = true
        }
        WToggle("回复完成时通知", s.notifyReply) { on ->
            if (!on) s.notifyReply = false
            else if (android.os.Build.VERSION.SDK_INT >= 33 &&
                androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                d.confirm("即将离开", "将向系统申请通知权限", ok = "继续") {
                    launcher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }
            } else s.notifyReply = true
        }
    }
    item { WCard("检查间隔(分钟)", s.updateCooldownMin.toString()) {
        d.num("间隔(5-60)", s.updateCooldownMin.toFloat(), 5f, 60f) { s.updateCooldownMin = it.toInt() }
    } }
    item { WCard("说明", "离开应用后回复完成才会通知。通知里只有“已完成”，没有回复内容。") }
}

private fun LazyListScope.generalRows(s: SettingsStore, d: DialogController, openSub: (String) -> Unit) {
    s.rev
    item { WToggle("启用流式输出", s.streamOutput) { s.streamOutput = it } }
    item { WCard("上下文消息限制", contextLimitLabel(s.contextMessages)) {
        d.input("上下文消息限制", s.contextMessages.toString(), ok = "保存") { raw ->
            val n = raw.trim().toIntOrNull()
            if (n == null || n < 0) d.text("提示", "请输入 0 或正整数。0 表示不限制")
            else s.contextMessages = n
        }
    } }
    item { WCard("最大 Token 数", maxTokenLabel(s.maxTokens)) { editMaxTokens(s, d) } }
    item { WToggle("启动时新建会话", s.newSessionOnLaunch) { s.newSessionOnLaunch = it } }
    item { WToggle("自动压缩上下文", s.autoCompress) { s.autoCompress = it } }
    if (s.autoCompress) {
        item { WCard("自动压缩阈值", "${s.compressThreshold}%") {
            d.num("压缩阈值(50-95)", s.compressThreshold.toFloat(), 50f, 95f) { s.compressThreshold = it.toInt() }
        } }
    }
    item { WToggle("自动滚动", s.autoScroll) { s.autoScroll = it } }
    item { WToggle("表冠滚动震动", s.crownHaptic) { s.crownHaptic = it } }
    item { WCard("快捷输入", "逐条管理") { openSub("quick") } }
}

private fun LazyListScope.modelParamRows(s: SettingsStore, d: DialogController) {
    s.rev
    item { WToggle("思考模式", s.thinkingEnabled) { s.thinkingEnabled = it } }
    item { WCard("思考强度", s.reasoningEffort) { val o = listOf("low", "high", "max")
        d.choice("思考强度", o, o.indexOf(s.reasoningEffort).coerceAtLeast(0)) { i -> s.reasoningEffort = o[i] } } }
    item { WCard("温度", s.temperature.toString()) { d.num("温度(0-2)", s.temperature, 0f, 2f) { s.temperature = it } } }
    item { WCard("Top P", s.topP.toString()) { d.num("Top P(0-1)", s.topP, 0f, 1f) { s.topP = it } } }
    item { WCard("最大 Token 数", maxTokenLabel(s.maxTokens)) { editMaxTokens(s, d) } }
    item { WCard("上下文窗口", s.contextWindow.toString()) { d.num("上下文窗口", s.contextWindow.toFloat(), 10000f, 2000000f) { s.contextWindow = it.toInt() } } }
    item { WToggle("自动生成会话标题", s.autoTitle) { s.autoTitle = it } }
}

private fun LazyListScope.netRows(s: SettingsStore, d: DialogController) {
    s.rev
    item { WCard("失败后自动重试", "${s.retryCount} 次") {
        d.num("重试次数(0-5)", s.retryCount.toFloat(), 0f, 5f) { s.retryCount = it.toInt() }
    } }
    item { WCard("请求超时(秒)", "${s.netTimeoutSec} 秒") {
        d.num("请求超时(20-180 秒)", s.netTimeoutSec.toFloat(), 20f, 180f) { s.netTimeoutSec = it.toInt() }
    } }
    item { WCard("User-Agent", s.userAgent) {
        d.input("User-Agent", s.userAgent) { s.userAgent = it }
    } }
    item { WCard("说明", "连接失败或服务暂时不可用时，按重试次数与超时设置自动重连。") }
}

private fun LazyListScope.searchRows(s: SettingsStore, d: DialogController) {
    s.rev
    item { WCard("搜索服务", "DeepSeek") {
        d.choice("搜索服务", listOf("DeepSeek"), 0) { }
    } }
    item {
        val has = s.providerKey(SettingsStore.PROVIDER_DEEPSEEK).isNotBlank()
        WCard("API Key", if (has) "使用提供商里 DeepSeek 的密钥" else "提供商里还没有 DeepSeek 的密钥")
    }
    item { WToggle("联网搜索", s.webSearch) { s.webSearch = it } }
    item { WToggle("阅读消息里的链接", s.webRead) { s.webRead = it } }
    item {
        val on = s.providerId == SettingsStore.PROVIDER_DEEPSEEK
        WCard("当前", if (on) "这一轮会带上搜索" else "当前服务商不是 DeepSeek，这一轮不搜索")
    }
}

/** 默认模型与提示词:两个入口 */
private fun LazyListScope.modelsPromptsRows(s: SettingsStore, d: DialogController, openSub: (String) -> Unit) {
    s.rev
    item { WCard("默认模型", "聊天 / 快速 / 标题 / 翻译 / OCR / 压缩", showChevron = true) { openSub("mp_models") } }
    item { WCard("模型参数", "思考 / 温度 / 输出长度", showChevron = true) { openSub("pref_model") } }
    item { WCard("提示词", "系统提示词 / 翻译 / 标题 / OCR / 压缩", showChevron = true) { openSub("mp_prompts") } }
    item { WCard("说明", "每类任务各用一个模型;提示词里的 {变量} 会被自动替换") }
}

/** 全局模型设置:一次把六个任务模型都设为同一个 */
private fun LazyListScope.globalModelRow(s: SettingsStore, d: DialogController) {
    item { WCard("全局模型设置", "把下面 6 个模型全部设为同一个") {
        val ms = Providers.resolve(s).models.ifEmpty { listOf("deepseek-flash") }
        d.choice("全局模型", ms, ms.indexOf(s.model).coerceAtLeast(0)) { i ->
            val m = ms[i]
            s.model = m; s.modelQuick = m; s.modelTitle = m
            s.modelTranslate = m; s.modelOcr = m; s.modelCompress = m
        }
    } }
}

/** 六个任务模型 */
private fun LazyListScope.defaultModelRows(s: SettingsStore, d: DialogController) {
    s.rev
    fun choose(title: String, cur: String, apply: (String) -> Unit) {
        val ms = Providers.resolve(s).models.ifEmpty { listOf("deepseek-flash") }
        d.choice(title, ms, ms.indexOf(cur).coerceAtLeast(0)) { i -> apply(ms[i]) }
    }
    globalModelRow(s, d)
    item { WCard("聊天模型", s.model) { choose("聊天模型", s.model) { s.model = it } } }
    item { WCard("快速模型", s.modelQuick) { choose("快速模型", s.modelQuick) { s.modelQuick = it } } }
    item { WCard("标题总结模型", s.modelTitle) { choose("标题总结模型", s.modelTitle) { s.modelTitle = it } } }
    item { WCard("翻译模型", s.modelTranslate) { choose("翻译模型", s.modelTranslate) { s.modelTranslate = it } } }
    item { WCard("OCR 模型", s.modelOcr) { choose("OCR 模型", s.modelOcr) { s.modelOcr = it } } }
    item { WCard("压缩模型", s.modelCompress) { choose("压缩模型", s.modelCompress) { s.modelCompress = it } } }
}

/** 四段提示词 */
private fun LazyListScope.promptRows(s: SettingsStore, d: DialogController) {
    s.rev
    item {
        val cur = s.systemPrompt.ifBlank { s.customPrompt }
        WCard("系统提示词", if (cur.isBlank()) "未设置" else "已设置") {
            d.input("系统提示词", cur, ml = true) {
                s.systemPrompt = it
                s.customPrompt = ""
            }
        }
    }
    item { WCard("翻译提示词", "变量:{source_text} {target_lang}") { d.input("翻译提示词", s.promptTranslate, ml = true) { s.promptTranslate = it } } }
    item { WCard("标题生成提示词", "变量:{content} {locale}") { d.input("标题生成提示词", s.promptTitle, ml = true) { s.promptTitle = it } } }
    item { WCard("OCR 识别提示词", "变量:{images}") { d.input("OCR 识别提示词", s.promptOcr, ml = true) { s.promptOcr = it } } }
    item { WCard("上下文压缩提示词", "变量:{content} {target_tokens} {additional_context} {locale}") { d.input("上下文压缩提示词", s.promptCompress, ml = true) { s.promptCompress = it } } }
    item { WCard("恢复默认提示词", "全部还原为内置默认文本") {
        d.confirm("恢复默认", "四段提示词都会恢复为内置默认,确定?", ok = "恢复") { s.resetPrompts() }
    } }
}
private fun LazyListScope.serviceRows(s: SettingsStore, d: DialogController) {
    s.rev
    item { WCard("服务商", ProviderLabel.of(Providers.byId(s.providerId).name, s.providerKey(s.providerId).isNotBlank())) {
        val ids = listOf("deepseek", "qwen", "glm", "kimi", "volcano", "custom")
        d.choice("服务商", ids.map { id ->
            ProviderLabel.of(Providers.byId(id).name, s.providerKey(id).isNotBlank())
        }, ids.indexOf(s.providerId).coerceAtLeast(0)) { i ->
            s.providerId = ids[i]
            if (ids[i] != "custom") {
                val p = Providers.byId(ids[i])
                s.baseUrl = p.defaultBaseUrl
                s.apiPath = p.defaultPath
                s.model = Providers.pickModelForProvider(s.model, p)
                s.modelQuick = Providers.pickModelForProvider(s.modelQuick, p)
                s.modelTitle = Providers.pickModelForProvider(s.modelTitle, p)
                s.modelTranslate = Providers.pickModelForProvider(s.modelTranslate, p)
                s.modelOcr = Providers.pickModelForProvider(s.modelOcr, p)
                s.modelCompress = Providers.pickModelForProvider(s.modelCompress, p)
            }
        }
    } }
    item { WCard("API Key", if (s.apiKey.isBlank()) "(未设置)" else "已设置 · ${s.apiKey.takeLast(4)}") {
        d.input("API Key", s.apiKey, pw = true) { s.apiKey = it }
    } }
    item { WCard("平台 Token(可选)",
        (if (s.platformToken.isBlank()) "(未设置)\n" else "已设置\n") +
        "用途:余额页「今日已用」实时查询\n获取:DeepSeek 开放平台网页登录后,浏览器开发者工具里复制 Authorization 的 Bearer 值\n留空:自动用余额差值本地估算") {
        d.input("平台 Token", s.platformToken, pw = true) { s.platformToken = it }
    } }
    item { WCard("API Base URL", s.baseUrl.ifBlank { Providers.byId(s.providerId).defaultBaseUrl }) {
        d.input("API Base URL", s.baseUrl.ifBlank { Providers.byId(s.providerId).defaultBaseUrl }) { s.baseUrl = it }
    } }
    item { WCard("API 路径", s.apiPath.ifBlank { "/chat/completions" }) {
        d.input("API 路径", s.apiPath.ifBlank { "/chat/completions" }) { s.apiPath = it }
    } }
}

private fun LazyListScope.assistantRows(s: SettingsStore, vm: SettingsViewModel, d: DialogController) {
    s.rev
    item { WToggle("自动记忆", s.memoryAuto) { s.memoryAuto = it } }
    item {
        val mems by vm.memories.observeAsState(emptyList())
        var open by remember { mutableStateOf(false) }
        WCard("记忆", if (mems.isEmpty()) "(空)" else "${mems.size} 条") {
            if (mems.isEmpty()) d.text("记忆", "暂无记忆") else open = true
        }
        if (open) MemoryDialog(vm) { open = false }
    }
}

private fun LazyListScope.quickRows(s: SettingsStore, d: DialogController) {
    s.rev
    item { WCard("＋ 添加快捷输入", "单行,上限 20") { quickEditDialog(s, d, null, null) } }
    // 以设置版本号为 key:增删改后立刻刷新
    val quick = s.getQuickInputs()
    quick.forEachIndexed { i, q ->
        item {
            WCard(
                title = q.take(26),
                value = "点击编辑 · 长按删除",
                onLongClick = {
                    d.confirm("删除快捷输入", "删除「${q.take(18)}」?", ok = "删除") {
                        s.setQuickInputs(QuickInputOps.removeAt(s.getQuickInputs(), i))
                    }
                },
            ) { quickEditDialog(s, d, q, i) }
        }
    }
}

private fun quickEditDialog(s: SettingsStore, d: DialogController, existing: String?, index: Int?) {
    d.input(if (existing == null) "添加快捷输入" else "编辑快捷输入(留空删除)", existing ?: "") { text ->
        val v = text.trim()
        val l = s.getQuickInputs().toMutableList()
        if (v.isEmpty()) {
            if (existing != null && index != null && index in l.indices) {
                s.setQuickInputs(QuickInputOps.removeAt(l, index))
            } else {
                d.text("提示", "内容为空")
            }
            return@input
        }
        if (existing == null) { if (l.size >= 20) { d.text("提示", "已达 20 条上限"); return@input }; l.add(v) }
        else if (index != null && index < l.size) l[index] = v
        s.setQuickInputs(l)
    }
}

private fun LazyListScope.skillRows(s: SettingsStore, vm: SettingsViewModel, d: DialogController) {
    item {
        val ctx = LocalContext.current
        val scope = rememberCoroutineScope()
        val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri ?: return@rememberLauncherForActivityResult
            scope.launch(Dispatchers.IO) {
                val res = runCatching {
                    val name = queryName(ctx, uri) ?: "skill.md"
                    val content = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
                    vm.importSkill(name, content)
                }
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    res.onSuccess { saved -> d.text("导入", "已导入技能:$saved") }
                        .onFailure { d.text("导入失败", it.message ?: "读取失败") }
                }
            }
        }
        WCard("导入技能文件", "需系统文件选择器") {
            d.confirm("即将离开", "将打开系统文件选择", ok = "继续") {
                runCatching { importer.launch(arrayOf("*/*")) }
                    .onFailure { d.text("无法打开", "当前系统无文件选择器，请用「手机同步」导入技能") }
            }
        }
    }
    item {
        val skills by vm.skills.observeAsState(emptyList())
        val summary = if (skills.isEmpty()) "(空)" else skills.joinToString("\n") { "${if (it.enabled) "✓" else "○"} ${it.name}" }
        WCard("刷新扫描", summary) {
            vm.refreshSkillPrompt()
            d.text("扫描", "已触发技能重新扫描")
        }
    }
    item {
        val skills by vm.skills.observeAsState(emptyList())
        val scope = rememberCoroutineScope()
        WCard("技能管理", if (skills.isEmpty()) "暂无技能" else "共 ${skills.size} 个 · 点击切换启用") {
            if (skills.isEmpty()) { d.text("技能", "暂无技能"); return@WCard }
            d.items("技能(点击切换)", skills.map { "${if (it.enabled) "✓" else "○"} ${it.name}" }, { i ->
                val sk = skills[i]
                scope.launch(Dispatchers.IO) { vm.setSkillEnabled(sk.fileName, !sk.enabled) }
            }, neutral = "删除一个") {
                if (skills.isNotEmpty()) d.items("选择要删除的技能", skills.map { it.name }, { i ->
                    scope.launch(Dispatchers.IO) { vm.deleteSkill(skills[i].fileName) }
                })
            }
        }
    }
}

private fun LazyListScope.sessionRows(s: SettingsStore, vm: SettingsViewModel, d: DialogController) {
    item {
        val ctx = LocalContext.current
        val scope = rememberCoroutineScope()
        val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri ?: return@rememberLauncherForActivityResult
            scope.launch(Dispatchers.IO) {
                val outMsg = runCatching {
                    val name = queryName(ctx, uri) ?: "chat.json"
                    val tmp = java.io.File(ctx.cacheDir, "import_${System.currentTimeMillis()}_${name.replace(Regex("[^\\w.\\-]"), "_")}")
                    try {
                        ctx.contentResolver.openInputStream(uri)?.use { ins ->
                            tmp.outputStream().use { ins.copyTo(it) }
                        } ?: return@runCatching "导入失败" to "无法读取所选文件"
                        when (val r = ImportParser.parse(tmp, name)) {
                            is ImportParser.ParseResult.Success -> {
                                vm.importSession(r.messages, r.title)
                                "导入" to "已导入 ${r.messages.size} 条"
                            }
                            is ImportParser.ParseResult.Error -> "导入失败" to r.message
                        }
                    } finally {
                        tmp.delete()
                    }
                }.getOrElse { "导入失败" to (it.message ?: "读取失败") }
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    d.text(outMsg.first, outMsg.second)
                }
            }
        }
        WCard("导入聊天记录", "JSON / chatbox(.zip) / 文本") {
            d.confirm("即将离开", "将打开系统文件选择", ok = "继续") {
                runCatching { importer.launch(arrayOf("*/*")) }
                    .onFailure { d.text("无法打开", "当前系统无文件选择器，请用「手机同步」或「粘贴导入」") }
            }
        }
    }
    item {
        val briefs by vm.briefs.observeAsState(emptyList())
        val sizeText by vm.sessionsSize.observeAsState("")
        val scope = rememberCoroutineScope()
        WCard("会话列表", "${briefs.size} 个" + if (sizeText.isNotBlank()) " · $sizeText" else "") {
            if (briefs.isEmpty()) { d.text("会话", "暂无会话"); return@WCard }
            d.items("会话(点击删除)", briefs.map { "${it.title.take(12)} · ${it.msgCount}条" }, { i ->
                val targetId = briefs[i].id
                scope.launch(Dispatchers.IO) { vm.deleteSession(targetId) }
            })
        }
    }
    item { val scope = rememberCoroutineScope()
        WCard("扫描导入文件夹", "filesDir/import/ 备用") {
            scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                val r = vm.importFromFolder()
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    d.text("扫描导入", if (r.isEmpty()) "未发现可导入文件" else "已导入:${r.joinToString()}")
                }
            }
        }
    }
    item {
        val scope = rememberCoroutineScope()
        WCard("粘贴导入(手表端)", "") {
            d.input("粘贴聊天 JSON/文本", "", ml = true, ok = "导入") { t ->
                if (t.isBlank()) {
                    d.text("导入结果", "内容为空")
                } else {
                    scope.launch(Dispatchers.IO) {
                        val msg = vm.importFromText(t, "paste.json")
                        kotlinx.coroutines.withContext(Dispatchers.Main) { d.text("导入结果", msg) }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.backupRows(s: SettingsStore, vm: SettingsViewModel, d: DialogController) {
    item {
        val ctx = LocalContext.current
        val scope = rememberCoroutineScope()
        WCard("导出会话", "只含会话，不含密钥") {
            val day = ExportTarget.todayDay()
            val stamp = ExportTarget.nowStamp()
            val absPath = ExportTarget.sessionsPath(day, stamp)
            d.confirm(
                "确认导出会话",
                ExportTarget.confirmMessage(absPath, "全部会话（不含密钥）"),
                ok = "导出",
            ) {
                scope.launch(Dispatchers.IO) {
                    val text = vm.sessionStore.exportBody()
                    val r = exportText(ctx, "sessions.json", text, day = day, stamp = stamp)
                    kotlinx.coroutines.withContext(Dispatchers.Main) { d.text("导出结果", r) }
                }
            }
        }
    }
    sessionRows(s, vm, d)
}

private fun LazyListScope.storageRows(s: SettingsStore, vm: SettingsViewModel, d: DialogController) {
    item {
        val info by vm.cacheInfo.observeAsState("")
        WCard("缓存详情", info.ifBlank { "统计中…" }) { vm.refreshSizes() }
    }
    // 文件删除移出主线程，避免卡顿
    item { val scope = rememberCoroutineScope()
        WCard("清理缓存", "只清临时文件;保留日志与更新包") {
            d.confirm("清理缓存", "删除临时文件,不影响会话和设置") {
                scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    val freed = vm.clearCache()
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { d.text("结果", "已释放 ${vm.human(freed)}") }
                }
            }
        }
    }
    item { val scope = rememberCoroutineScope()
        WCard("清理全部数据", "会话/记忆/技能/设置", danger = true) {
            d.confirm("清理全部数据", "将删除所有会话、记忆、技能和设置(不可恢复)", countdown = 5, danger = true) {
                scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    val freed = vm.clearAllData()
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { d.text("结果", "已释放 ${vm.human(freed)}") }
                }
            }
        }
    }
}

private fun LazyListScope.updateRows(s: SettingsStore, d: DialogController) {
    item {
        val ctx = LocalContext.current
        val scope = rememberCoroutineScope()
        var prog by remember { mutableStateOf<Int?>(null) }                  // null=无弹窗; -1=进行中
        var job by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
        var pendingApk by remember { mutableStateOf<java.io.File?>(null) }    // 等授权后自动安装
        var resultTitle by remember { mutableStateOf("更新") }
        var progLabel by remember { mutableStateOf<String?>(null) }
        var cachedKey by remember { mutableIntStateOf(0) }
        var downloadRepo by remember { mutableStateOf<UpdateRepository?>(null) }
        var autoInstall by remember { mutableStateOf<java.io.File?>(null) }

        // 授权页返回 → 自动继续安装(不管用户是右滑返回还是返回键)
        val permLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
        ) {
            val f = pendingApk
            pendingApk = null
            if (f != null) {
                if (io.github.xhr666.wristchat.data.Installer.canInstall(ctx)) autoInstall = f
                else d.text("需要授权", "仍未允许安装未知应用;开启后再点一次“安装已下载的包”")
            }
        }

        fun launchInstall(file: java.io.File) {
            progLabel = "正在打开系统安装器…"
            prog = -1
            job = scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                val out = try { doInstall(ctx, file) } catch (e: Exception) {
                    InstallOutcome.Failed(e.message ?: "安装异常")
                }
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    prog = null; progLabel = null
                    when (out) {
                        is InstallOutcome.Done -> { cachedKey++; d.text(resultTitle, out.text) }
                        is InstallOutcome.Failed -> d.text("安装失败", out.text)
                        is InstallOutcome.NeedPermission -> {
                            // 没权限:记下来,等授权页返回后自动继续
                            pendingApk = out.apk
                            d.confirm("需要授权",
                                "安装需要允许“安装未知应用”。\n点“去设置”开启后返回,会自动打开系统安装器。",
                                ok = "去设置") {
                                try {
                                    permLauncher.launch(android.content.Intent(
                                        android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                        android.net.Uri.parse("package:${ctx.packageName}")))
                                } catch (e: Exception) { d.text("打不开设置", e.message ?: "") }
                            }
                        }
                    }
                }
            }
        }

        // 需要安装时统一从这里发起(授权返回后也会走这里)
        LaunchedEffect(autoInstall) {
            val f = autoInstall ?: return@LaunchedEffect
            autoInstall = null
            launchInstall(f)
        }

        // 双保险:授权页返回时如果没收到 ActivityResult(例如从最近任务返回),
        // 轮询检测到已授权也自动安装一次,不需要用户再点
        LaunchedEffect(pendingApk) {
            val f = pendingApk ?: return@LaunchedEffect
            repeat(150) {
                kotlinx.coroutines.delay(800)
                if (io.github.xhr666.wristchat.data.Installer.canInstall(ctx)) {
                    pendingApk = null
                    autoInstall = f
                    return@LaunchedEffect
                }
            }
        }

        val gate = remember { UpdateFlowGate() }
        var checking by remember { mutableStateOf(false) }

        WCard("版本 ${s.versionName}", if (checking) "正在检查更新…" else "检查更新") {
            val token = gate.tryStartCheck()
            if (token < 0L) return@WCard
            checking = true
            val repo = UpdateRepository(s)
            io.github.xhr666.wristchat.data.AppLog.i("upd", "check start v=${s.versionName}")
            scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    val r = repo.check()
                    s.lastUpdateCheck = System.currentTimeMillis()
                    val logTag = when (r) {
                        is UpdateResult.Found -> "found ${r.info.tagName} size=${r.info.apkSize}"
                        is UpdateResult.UpToDate -> "up-to-date"
                        is UpdateResult.NoApk -> "no-apk ${r.latest}"
                        is UpdateResult.Error -> "error ${r.message}"
                    }
                    io.github.xhr666.wristchat.data.AppLog.i("upd", "check=$logTag")
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        checking = false
                        if (!gate.canShowResult(token)) return@withContext
                        when (r) {
                            is UpdateResult.Found -> {
                                if (!gate.enterPrompt(token)) return@withContext
                                resultTitle = "更新 ${r.info.tagName}"
                                d.confirm(
                                    "发现新版本 ${r.info.tagName}",
                                    "当前:${s.versionName} → ${r.info.tagName}\n${shortNote(r.info.body)}",
                                    ok = "下载更新",
                                    onCancel = { gate.finish() },
                                ) {
                                    if (!gate.tryStartDownload()) return@confirm
                                    io.github.xhr666.wristchat.data.AppLog.i("upd", "user taps download")
                                    progLabel = null
                                    prog = -1
                                    downloadRepo = repo
                                    val lastUiMs = java.util.concurrent.atomic.AtomicLong(0L)
                                    val lastPct = java.util.concurrent.atomic.AtomicInteger(-2)
                                    job = scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                        try {
                                            val out = installRelease(ctx, repo, r.info) { done, total ->
                                                val pct = if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 100) else -1
                                                val nowMs = System.currentTimeMillis()
                                                if (pct != lastPct.get() && (nowMs - lastUiMs.get() >= 120L || pct == 100)) {
                                                    lastUiMs.set(nowMs)
                                                    lastPct.set(pct)
                                                    scope.launch(kotlinx.coroutines.Dispatchers.Main) {
                                                        if (prog != null) prog = pct
                                                    }
                                                }
                                            }
                                            io.github.xhr666.wristchat.data.AppLog.i("upd", "outcome: $out")
                                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                                prog = null
                                                cachedKey++
                                                gate.finish()
                                                when (out) {
                                                    is InstallOutcome.Done -> { cachedKey++; d.text(resultTitle, out.text) }
                                                    is InstallOutcome.Failed -> d.text("更新失败", out.text)
                                                    is InstallOutcome.NeedPermission -> { pendingApk = out.apk; launchInstall(out.apk) }
                                                }
                                            }
                                        } catch (e: kotlinx.coroutines.CancellationException) {
                                            io.github.xhr666.wristchat.data.AppLog.i("upd", "cancelled by user")
                                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                                prog = null
                                                cachedKey++
                                                gate.finish()
                                                d.text("已取消", "下载已取消。已下载的部分会保留,下次点更新可续传。")
                                            }
                                            throw e
                                        } catch (e: Exception) {
                                            io.github.xhr666.wristchat.data.AppLog.i("upd", "err ${e.javaClass.simpleName}: ${e.message}")
                                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                                prog = null
                                                gate.finish()
                                                d.text("更新失败", UpdateTransfer.describeException(e))
                                            }
                                        }
                                    }
                                }
                            }
                            is UpdateResult.UpToDate -> { gate.finish(); d.text("更新", "已是最新(${r.latest})") }
                            is UpdateResult.NoApk -> { gate.finish(); d.text("更新", "发现 ${r.latest},但无 APK 资产") }
                            is UpdateResult.Error -> { gate.finish(); d.text("更新失败", r.message) }
                        }
                    }
                } catch (e: Exception) {
                    io.github.xhr666.wristchat.data.AppLog.i("upd", "check err ${e.javaClass.simpleName}: ${e.message}")
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        checking = false
                        gate.finish()
                        d.text("更新失败", UpdateTransfer.describeException(e))
                    }
                }
            }
        }
        // 已下载但没装上的包:补救入口(扫盘移出主线程避免进关于页卡顿)
        val cachedApk by produceState<java.io.File?>(initialValue = null, key1 = cachedKey) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                java.io.File(ctx.cacheDir, "updates").listFiles()
                    ?.filter { it.isFile && it.name.endsWith(".apk", true) && it.length() > 0L }
                    ?.maxByOrNull { it.lastModified() }
            }
        }
        WCard("安装已下载的包",
            cachedApk?.let { "${it.name} · ${it.length() / 1024 / 1024}MB" } ?: "暂无(先点上面的检查更新)") {
            val f = cachedApk
            if (f == null) { d.text("安装", "没有已下载的安装包"); return@WCard }
            d.confirm("安装", "用系统安装器安装已下载的\n${f.name}?", ok = "安装") { launchInstall(f) }
        }
        prog?.let { p ->
            CompactDialog(
                title = if (progLabel != null) "安装更新" else "下载更新",
                onDismiss = {
                    downloadRepo?.cancelDownload()
                    job?.cancel()
                    prog = null
                    progLabel = null
                    cachedKey++
                    gate.finish()
                },
                dismissText = "取消",
                onDismissButton = {
                    downloadRepo?.cancelDownload()
                    job?.cancel()
                    prog = null
                    progLabel = null
                    cachedKey++
                    gate.finish()
                },
            ) {
                Text(progLabel ?: (if (p < 0) "连接中…" else "下载中 $p%"),
                    color = LocalWrist.current.text, fontSize = 13.sp)
            }
        }
    }
    item { WCard("自动检查冷却(分钟)", s.updateCooldownMin.toString()) { d.num("冷却(5-60)", s.updateCooldownMin.toFloat(), 5f, 60f) { s.updateCooldownMin = it.toInt() } } }
}

private fun LazyListScope.securityRows(s: SettingsStore, d: DialogController) {
    item { WToggle("后台时遮住内容", s.blankInBackground) { s.blankInBackground = it } }
    item { WCard("说明", "打开后，离开应用时最近任务里看不到对话。回到应用后内容还在。") }
    item { WToggle("启动密码", s.passwordEnabled) { on ->
        if (on) d.input("设置密码(4 位数字)", "", pw = true, ok = "开启", digits = 4) { pin ->
            if (pin.length == 4 && pin.all { it.isDigit() }) {
                val salt = randomSalt(); s.passwordSalt = salt
                s.passwordHash = hashPin(pin, salt); s.passwordEnabled = true
                s.graceLeft = s.graceDefault
            } else d.text("提示", "需为 4 位数字")
        } else d.confirm("关闭密码", "关闭后启动不再需要密码", ok = "关闭") { s.passwordEnabled = false }
    } }
    item { WCard("免密次数", s.graceDefault.toString()) { d.num("未来 N 次免密(0=每次都输)", s.graceDefault.toFloat(), 0f, 50f) { s.graceDefault = it.toInt(); s.graceLeft = it.toInt() } } }
}

private fun LazyListScope.aboutRows(d: DialogController) {
    item { WCard("开源许可", "MIT + 第三方库") { d.text("开源许可", licenseText()) } }
    item {
        val ctx = LocalContext.current
        WCard("开源仓库", "github.com/XHR666/wristchat") {
            d.confirm("即将离开", "将打开浏览器", ok = "继续") {
                runCatching {
                    ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse("https://github.com/XHR666/wristchat")))
                }.onFailure { d.text("无法打开", "当前设备未安装浏览器") }
            }
        }
    }
}

private fun LazyListScope.logRows(d: DialogController, openLog: (String) -> Unit) {
    item { WCard("会话文件自检", "磁盘上有哪些会话、是否能解析") { openLog("sess") } }
    item { WCard("查看崩溃日志", "crash.log · 闪退堆栈") { openLog("crash") } }
    item { WCard("ANR/卡死日志", "anr.log · 界面卡死的主线程堆栈") { openLog("anr") } }
    item { WCard("请求与运行日志", "只记状态码和工具名，不含对话和密钥") { openLog("run") } }
    item {
        val scope = rememberCoroutineScope()
        val ctx = LocalContext.current
        WCard("导出日志到 Download", "Download/WristChat/ · 数据线可取出") {
            val day = ExportTarget.todayDay()
            val stamp = ExportTarget.nowStamp()
            val absDir = ExportTarget.logsDirPath(day)
            d.confirm(
                "确认导出日志",
                ExportTarget.confirmMessage(absDir, "崩溃/ANR/运行日志与会话自检（共 4 个文件）"),
                ok = "导出",
            ) {
                scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    val r = exportLogs(ctx.applicationContext, day = day, stamp = stamp)
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        d.text("导出结果", r)
                    }
                }
            }
        }
    }
    item { WCard("说明", "可在本页查看，或导出到 Download/WristChat") }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MemoryDialog(vm: SettingsViewModel, onClose: () -> Unit) {
    val mems by vm.memories.observeAsState(emptyList())
    val scope = rememberCoroutineScope()
    var focus by remember { mutableStateOf<io.github.xhr666.wristchat.data.MemoryItem?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val c = LocalWrist.current
    val title = when {
        deleting && focus != null -> "删除记忆"
        focus != null -> "记忆详情"
        else -> "记忆"
    }
    CompactDialog(title = title, onDismiss = onClose, dismissText = "返回", onDismissButton = {
        when {
            deleting -> deleting = false
            focus != null -> focus = null
            else -> onClose()
        }
    }) {
        val scroll = LocalDialogScroll.current ?: androidx.compose.foundation.rememberScrollState()
        when {
            deleting && focus != null -> Column(Modifier.verticalScroll(scroll).padding(top = 4.dp, bottom = 20.dp)) {
                Text(focus!!.content, color = c.text, fontSize = 13.sp, lineHeight = 18.sp)
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.danger.copy(alpha = 0.14f))
                        .border(1.dp, c.danger.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                        .clickable {
                            val id = focus!!.id
                            focus = null
                            deleting = false
                            scope.launch(Dispatchers.IO) { vm.deleteMemory(id) }
                        }
                        .padding(vertical = 9.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = null, tint = c.danger, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("删除记忆", color = c.danger, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
            }
            focus != null -> Text(focus!!.content, color = c.text, fontSize = 13.sp,
                modifier = Modifier.verticalScroll(scroll).padding(top = 4.dp, bottom = 20.dp))
            mems.isEmpty() -> Text("暂无记忆", color = c.hint, fontSize = 13.sp, textAlign = TextAlign.Center)
            else -> Column(Modifier.verticalScroll(scroll).padding(top = 4.dp, bottom = 20.dp)) {
                mems.forEachIndexed { i, m ->
                    if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
                    Text(m.content, color = c.text, fontSize = 13.sp, maxLines = 3,
                        modifier = Modifier.fillMaxWidth().combinedClickable(
                            onClick = { focus = m; deleting = false },
                            onLongClick = { focus = m; deleting = true },
                        ).padding(vertical = 8.dp))
                }
            }
        }
    }
}

@Composable
private fun SponsorPage(onBack: () -> Unit) {
    val url = "https://afdian.com/a/xferoni66"
    val ctx = LocalContext.current
    val c = LocalWrist.current
    val qr by produceState<android.graphics.Bitmap?>(initialValue = null, key1 = url) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            QrImages.bitmap(url, 240)
        }
    }
    val dialogs = remember { DialogController() }
    val scroll = androidx.compose.foundation.rememberScrollState()
    RotaryScroll(scroll, enabled = RotaryGate.listen(LocalCurrentPage.current == 3, false))
    SwipeBackContainer(onBack = onBack) {
        ScreenScaffold(title = "赞助", actions = { SmallIconAction(Icons.Filled.KeyboardArrowLeft, "返回") { onBack() } }, onHeaderSwipeBack = onBack) {
            Column(
                Modifier.fillMaxSize().verticalScroll(scroll)
                    .padding(start = 28.dp, end = 28.dp, top = 12.dp, bottom = LocalListBottomPad.current),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("如果这个应用对你有帮助，可以在爱发电支持后续更新。谢谢。",
                    color = c.text, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                qr?.let { bmp ->
                    androidx.compose.foundation.Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "爱发电二维码",
                        modifier = Modifier
                            .size(116.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White)
                            .padding(4.dp),
                    )
                } ?: Box(Modifier.size(116.dp), contentAlignment = Alignment.Center) {
                    Text("生成中…", color = c.hint, fontSize = 11.sp)
                }
                Text("爱发电", color = c.hint, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                Text(url, color = c.accent, fontSize = 11.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp).clickable {
                    dialogs.confirm("即将离开", "将打开浏览器", ok = "继续") {
                        runCatching {
                            ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
                        }.onFailure { dialogs.text("无法打开", "当前设备未安装浏览器") }
                    }
                })
                Spacer(Modifier.height(10.dp))
                SmallPillAction("复制链接", accent = true) {
                    val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("afdian", url))
                    android.widget.Toast.makeText(ctx, "已复制", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    WDialogHost(dialogs)
}

/** 浮点缩放档位最近邻匹配（容差匹配避免 1.0500001f 落回首项）。 */
object ScaleOptionMatch {
    fun nearestIndex(options: List<Float>, current: Float): Int {
        if (options.isEmpty()) return 0
        var bestIdx = 0
        var bestDiff = Float.MAX_VALUE
        options.forEachIndexed { idx, v ->
            val diff = kotlin.math.abs(v - current)
            if (diff < bestDiff) {
                bestDiff = diff
                bestIdx = idx
            }
        }
        return bestIdx
    }
}

/** 快捷输入列表安全删除。 */
object QuickInputOps {
    fun removeAt(items: List<String>, index: Int): List<String> =
        if (index in items.indices) items.filterIndexed { i, _ -> i != index } else items
}
