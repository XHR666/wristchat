package io.github.xhr666.wristchat.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.xhr666.wristchat.WristChatApp
import io.github.xhr666.wristchat.data.SettingsStore
import io.github.xhr666.wristchat.data.SkillStore
import io.github.xhr666.wristchat.data.SyncNetwork
import io.github.xhr666.wristchat.data.SyncServer
import io.github.xhr666.wristchat.ui.LocalCurrentPage
import io.github.xhr666.wristchat.ui.LocalWrist
import io.github.xhr666.wristchat.ui.RotaryGate
import io.github.xhr666.wristchat.ui.RotaryScroll
import io.github.xhr666.wristchat.ui.SmallIconAction
import io.github.xhr666.wristchat.ui.SmallPillAction
import io.github.xhr666.wristchat.ui.common.QrUtil
import io.github.xhr666.wristchat.ui.settings.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 手机同步全屏页:二维码 + 地址 + 密钥;离开即停。同步期间保持亮屏避免手表休眠断流。 */
@Composable
fun SyncOverlay(settings: SettingsStore, vm: SettingsViewModel, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val c = LocalWrist.current
    var server by remember { mutableStateOf<SyncServer?>(null) }
    var candidates by remember { mutableStateOf<List<SyncNetwork.NetCandidate>>(emptyList()) }
    var candIdx by remember { mutableIntStateOf(0) }
    var refreshNonce by remember { mutableIntStateOf(0) }
    var url by remember { mutableStateOf("") }
    var ifaceLabel by remember { mutableStateOf("") }
    var qr by remember { mutableStateOf<Bitmap?>(null) }
    var hitCount by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("正在启动同步服务…") }

    // 同步页停留期间保持亮屏、唤醒并保持 WiFi 低延迟在线，避免手表休眠或仅走蓝牙代理导致扫码超时
    DisposableEffect(view, ctx) {
        val prev = view.keepScreenOn
        view.keepScreenOn = true
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
        val wifiCb = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) {
                mainHandler.post { refreshNonce++ }
            }
            override fun onLinkPropertiesChanged(
                network: android.net.Network,
                linkProperties: android.net.LinkProperties,
            ) {
                mainHandler.post { refreshNonce++ }
            }
            override fun onLost(network: android.net.Network) {
                mainHandler.post { refreshNonce++ }
            }
        }
        val wifiRequested = runCatching {
            val req = android.net.NetworkRequest.Builder()
                .addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            cm?.requestNetwork(req, wifiCb)
            true
        }.getOrDefault(false)
        val wifiLock = runCatching {
            val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? android.net.wifi.WifiManager
            wm?.createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "wristchat:sync")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()
        onDispose {
            view.keepScreenOn = prev
            if (wifiRequested) runCatching { cm?.unregisterNetworkCallback(wifiCb) }
            runCatching { if (wifiLock?.isHeld == true) wifiLock.release() }
        }
    }

    DisposableEffect(Unit) {
        onDispose { server?.stop() }
    }

    LaunchedEffect(Unit) {
        val s = settings
        if (s.syncPin.length != 4) s.syncPin = (1000..9999).random().toString()
        val app = ctx.applicationContext as WristChatApp
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        val svc = SyncServer(
            pin = s.syncPin,
            readConfig = { configJson(settings, vm) },
            applyConfig = { body -> applyConfigJson(settings, vm, body) },
            readLog = { name ->
                when (name) {
                    "crash" -> app.crashLogText()
                    "anr" -> app.anrLogText()
                    "app" -> io.github.xhr666.wristchat.data.AppLog.read(100_000)
                    else -> "(未知日志:$name)"
                }
            },
            onHit = { mainHandler.post { hitCount++ } },
        )
        val started = withContext(Dispatchers.IO) { svc.start() }
        if (started) {
            server = svc
            refreshNonce++
        } else {
            status = "启动失败,请重试"
        }
    }

    // 在 IO 线程刷新局域网候选地址并生成二维码
    LaunchedEffect(server, refreshNonce) {
        val svc = server ?: return@LaunchedEffect
        val list = withContext(Dispatchers.IO) { svc.localCandidates(ctx) }
        candidates = list
        if (candIdx >= list.size) candIdx = 0
        if (list.isEmpty()) {
            url = ""
            ifaceLabel = ""
            qr = null
            status = "未检测到 WiFi 局域网 IP（已自动跳过蜂窝网卡）。请先让手表连接与手机相同的 WiFi，再点右上角刷新"
        }
    }

    LaunchedEffect(server, candidates, candIdx) {
        val svc = server ?: return@LaunchedEffect
        val pick = candidates.getOrNull(candIdx) ?: return@LaunchedEffect
        val nextUrl = "http://${pick.ip}:${svc.port}"
        url = nextUrl
        ifaceLabel = pick.iface
        io.github.xhr666.wristchat.data.AppLog.i("sync", "addr iface=${pick.iface} ip=${pick.ip} port=${svc.port} total=${candidates.size}")
        val sizePx = (160 * ctx.resources.displayMetrics.density).toInt().coerceIn(180, 420)
        qr = withContext(Dispatchers.IO) { QrUtil.generate(nextUrl, sizePx) }
        status = if (hitCount > 0) "已收到手机连接($hitCount 次)" else "扫码或用浏览器打开下方地址,先输入密钥"
    }

    // 圆屏:顶栏按上沿弦宽内缩，中段与底部按钮留足圆屏底部滚入中线空间
    val scroll = androidx.compose.foundation.rememberScrollState()
    RotaryScroll(scroll, enabled = RotaryGate.listen(LocalCurrentPage.current == 3, false))
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().background(c.bg)) {
    val w = maxWidth
    val h = maxHeight
    val diameter = minOf(w.value, h.value)
    val topPad = 18.dp
    val headerInset = io.github.xhr666.wristchat.ui.common.RoundInsets.headerInset(diameter, topPad.value, 36f).dp
    val bottomSafe = (h * 0.24f).coerceAtLeast(52.dp)
    Box(Modifier.fillMaxSize()) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(top = topPad, bottom = bottomSafe)
            .imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            Modifier.fillMaxWidth().height(36.dp).padding(horizontal = headerInset + 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SmallIconAction(Icons.Filled.KeyboardArrowLeft, "返回") { onClose() }
            Text("手机同步", color = c.text, fontSize = 15.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
            SmallIconAction(Icons.Filled.Refresh, "刷新地址") { refreshNonce++ }
        }
        Spacer(Modifier.height(6.dp))
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                if (hitCount > 0) "已收到手机连接($hitCount 次)" else status,
                color = if (hitCount > 0) c.success else c.hint,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
            )
            qr?.let {
                Image(
                    bitmap = it.asImageBitmap(), contentDescription = "二维码",
                    modifier = Modifier
                        .size(148.dp)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White)
                        .border(1.dp, c.border, RoundedCornerShape(12.dp))
                        .padding(8.dp),
                )
            }
            Spacer(Modifier.height(6.dp))
            if (url.isNotEmpty()) {
                Text(url, color = c.text, fontSize = 11.sp, textAlign = TextAlign.Center)
                if (ifaceLabel.isNotBlank()) {
                    Text("网卡:$ifaceLabel" + if (candidates.size > 1) " (${candIdx + 1}/${candidates.size})" else "",
                        color = c.hint, fontSize = 10.sp)
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "密钥 ${settings.syncPin}",
                color = c.accent,
                fontSize = 13.5.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                letterSpacing = 1.5.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(c.accent.copy(alpha = 0.14f))
                    .border(1.dp, c.accent.copy(alpha = 0.45f), RoundedCornerShape(50))
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            )
            Spacer(Modifier.height(4.dp))
            Text("请关闭手机代理/VPN，确认手表与手机连同一 WiFi（部分公共 WiFi 开启了设备隔离会导致超时）",
                color = c.hint, fontSize = 10.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
                if (candidates.size > 1) {
                    SmallPillAction("切换IP") { candIdx = (candIdx + 1) % candidates.size }
                }
                if (url.isNotEmpty()) {
                    SmallPillAction("复制地址", accent = true) {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("sync", "$url\nPIN:${settings.syncPin}"))
                        android.widget.Toast.makeText(ctx, "已复制", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
                SmallPillAction("停止", danger = true) { onClose() }
            }
        }
    }
    if (scroll.maxValue > 0) {
        val vp = scroll.viewportSize.toFloat().coerceAtLeast(1f)
        val arc = io.github.xhr666.wristchat.ui.RimScroll.fromScroll(scroll.value.toFloat(), vp, scroll.maxValue.toFloat() + vp)
        if (arc != null) io.github.xhr666.wristchat.ui.RimArc(arc.first, arc.second)
    }
    }
    }
}

private fun configJson(s: SettingsStore, vm: SettingsViewModel): String = org.json.JSONObject().apply {
    put("temperature", s.temperature); put("topP", s.topP)
    put("maxTokens", s.maxTokens); put("thinking", s.thinkingEnabled)
    put("effort", s.reasoningEffort); put("model", s.model)
    put("provider", s.providerId); put("baseUrl", s.baseUrl); put("apiPath", s.apiPath)
    val provArr = org.json.JSONArray()
    io.github.xhr666.wristchat.data.SyncProviderMeta.entries { id -> s.providerKey(id).isNotBlank() }.forEach { entry ->
        provArr.put(org.json.JSONObject().apply {
            put("id", entry.id)
            put("name", entry.name)
            put("label", entry.label)
            put("defaultBaseUrl", entry.defaultBaseUrl)
            put("defaultPath", entry.defaultPath)
            put("defaultModel", entry.defaultModel)
            put("models", org.json.JSONArray(entry.models))
            put("hasKey", entry.hasKey)
            put("isCustom", entry.isCustom)
        })
    }
    put("providers", provArr)
    put("customPrompt", s.systemPrompt.ifBlank { s.customPrompt })
    put("quickInputs", org.json.JSONArray(s.getQuickInputs()))
    val skillArr = org.json.JSONArray()
    vm.skillStore.scan().forEach { sk ->
        skillArr.put(org.json.JSONObject().apply {
            put("fileName", sk.fileName)
            put("name", sk.name)
            put("description", sk.description)
            put("enabled", sk.enabled)
        })
    }
    put("skills", skillArr)
}.toString()

private fun applyConfigJson(s: SettingsStore, vm: SettingsViewModel, body: String): String {
    return try {
        val o = org.json.JSONObject(body)
        s.temperature = o.optDouble("temperature", 1.0).toFloat().coerceIn(0f, 2f)
        s.topP = o.optDouble("topP", 1.0).toFloat().coerceIn(0f, 1f)
        s.maxTokens = o.optInt("maxTokens", s.maxTokens).let { if (it <= 0) 0 else it.coerceAtMost(1_000_000) }
        s.thinkingEnabled = o.optBoolean("thinking", true)
        s.reasoningEffort = o.optString("effort", "low")
        val prevProvider = s.providerId
        val nextProvider = o.optString("provider", s.providerId)
        val rawModel = o.optString("model", s.model).trim()
        val rawBaseUrl = o.optString("baseUrl", s.baseUrl).trim()
        val rawApiPath = o.optString("apiPath", s.apiPath).trim()
        s.providerId = nextProvider
        val pCfg = io.github.xhr666.wristchat.data.Providers.byId(nextProvider)
        s.baseUrl = if (rawBaseUrl.isBlank() && !pCfg.isCustom) pCfg.defaultBaseUrl else rawBaseUrl
        s.apiPath = if (rawApiPath.isBlank() && !pCfg.isCustom) pCfg.defaultPath else rawApiPath
        s.model = if (nextProvider != prevProvider && !pCfg.isCustom) {
            io.github.xhr666.wristchat.data.Providers.pickModelForProvider(rawModel, pCfg)
        } else rawModel.ifBlank { s.model }
        if (nextProvider != prevProvider && !pCfg.isCustom) {
            s.modelQuick = io.github.xhr666.wristchat.data.Providers.pickModelForProvider(s.modelQuick, pCfg)
            s.modelTitle = io.github.xhr666.wristchat.data.Providers.pickModelForProvider(s.modelTitle, pCfg)
            s.modelTranslate = io.github.xhr666.wristchat.data.Providers.pickModelForProvider(s.modelTranslate, pCfg)
            s.modelOcr = io.github.xhr666.wristchat.data.Providers.pickModelForProvider(s.modelOcr, pCfg)
            s.modelCompress = io.github.xhr666.wristchat.data.Providers.pickModelForProvider(s.modelCompress, pCfg)
        }
        val syncedPrompt = o.optString("customPrompt", s.systemPrompt.ifBlank { s.customPrompt })
        s.systemPrompt = syncedPrompt
        s.customPrompt = ""
        o.optJSONArray("quickInputs")?.let { arr ->
            s.setQuickInputs((0 until arr.length()).map { arr.optString(it).trim() }.filter { it.isNotEmpty() })
        }
        o.optString("apiKey").takeIf { it.isNotBlank() }?.let { s.apiKey = it }

        val notes = mutableListOf<String>()
        // 1. 删除/切换已有技能
        o.optJSONArray("deleteSkills")?.let { delArr ->
            for (i in 0 until delArr.length()) {
                val fn = delArr.optString(i).trim()
                if (fn.isNotEmpty()) vm.deleteSkill(fn)
            }
            if (delArr.length() > 0) notes += "已删 ${delArr.length()} 个技能"
        }
        o.optJSONArray("skillStates")?.let { stArr ->
            for (i in 0 until stArr.length()) {
                val item = stArr.optJSONObject(i) ?: continue
                val fn = item.optString("fileName").trim()
                if (fn.isNotEmpty()) vm.setSkillEnabled(fn, item.optBoolean("enabled", false))
            }
        }
        // 2. 批量文件上传导入技能（支持 .md / .txt 与 .zip 技能包）
        var uploadedSkills = 0
        o.optJSONArray("skillFiles")?.let { sfArr ->
            for (i in 0 until sfArr.length()) {
                val item = sfArr.optJSONObject(i) ?: continue
                val name = item.optString("name").ifBlank { "skill_${i + 1}.md" }
                val zipB64 = item.optString("zipBase64")
                if (zipB64.isNotBlank()) {
                    val bytes = android.util.Base64.decode(zipB64, android.util.Base64.DEFAULT)
                    java.util.zip.ZipInputStream(bytes.inputStream()).use { zis ->
                        var entry = zis.nextEntry
                        while (entry != null) {
                            val en = entry.name.substringAfterLast('/')
                            if (!entry.isDirectory && (en.endsWith(".md", true) || en.endsWith(".txt", true))) {
                                val text = zis.readBytes().toString(Charsets.UTF_8)
                                if (text.isNotBlank()) {
                                    vm.importSkill(en, text)
                                    uploadedSkills++
                                }
                            }
                            zis.closeEntry()
                            entry = zis.nextEntry
                        }
                    }
                } else {
                    val content = item.optString("content")
                    if (content.isNotBlank()) {
                        vm.importSkill(name, content)
                        uploadedSkills++
                    }
                }
            }
        }
        // 兼容手动粘贴单个技能
        o.optString("skillContent").takeIf { it.isNotBlank() }?.let { c ->
            vm.importSkill(o.optString("skillName").ifBlank { "web_import.md" }, c)
            uploadedSkills++
        }
        if (uploadedSkills > 0) notes += "已导入 $uploadedSkills 个技能"

        // 3. 聊天记录导入（支持本地选择 .zip 二进制包与 .json/.txt 文本）
        val chatZipB64 = o.optString("chatImportZipBase64")
        val chatName = o.optString("chatImportName").ifBlank { "web_chat.json" }
        if (chatZipB64.isNotBlank()) {
            val bytes = android.util.Base64.decode(chatZipB64, android.util.Base64.DEFAULT)
            notes += vm.importFromBytes(bytes, chatName)
        } else {
            o.optString("chatImport").takeIf { it.isNotBlank() }?.let { c ->
                notes += vm.importFromText(c, chatName)
            }
        }
        if (notes.isEmpty()) "已保存" else "已保存；" + notes.joinToString("；")
    } catch (e: Exception) { "保存失败:${e.message}" }
}
