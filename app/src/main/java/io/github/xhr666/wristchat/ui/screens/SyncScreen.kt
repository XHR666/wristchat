package io.github.xhr666.wristchat.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.xhr666.wristchat.WristChatApp
import io.github.xhr666.wristchat.data.SettingsStore
import io.github.xhr666.wristchat.data.SkillStore
import io.github.xhr666.wristchat.data.SyncServer
import io.github.xhr666.wristchat.ui.LocalCurrentPage
import io.github.xhr666.wristchat.ui.LocalWrist
import io.github.xhr666.wristchat.ui.RotaryGate
import io.github.xhr666.wristchat.ui.RotaryScroll
import io.github.xhr666.wristchat.ui.SmallAction
import io.github.xhr666.wristchat.ui.roundInset
import io.github.xhr666.wristchat.ui.common.QrUtil
import io.github.xhr666.wristchat.ui.settings.SettingsViewModel
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context

/** 手机同步全屏页:二维码 + 地址 + 密钥;离开即停 */
@Composable
fun SyncOverlay(settings: SettingsStore, vm: SettingsViewModel, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val c = LocalWrist.current
    var server by remember { mutableStateOf<SyncServer?>(null) }
    var url by remember { mutableStateOf("") }
    var qr by remember { mutableStateOf<Bitmap?>(null) }
    var status by remember { mutableStateOf("正在启动同步服务…") }

    DisposableEffect(Unit) {
        onDispose { server?.stop() }
    }

    LaunchedEffect(Unit) {
        val s = settings
        if (s.syncPin.length != 4) s.syncPin = (1000..9999).random().toString()
        val app = ctx.applicationContext as WristChatApp
        val svc = SyncServer(
            pin = s.syncPin,
            readConfig = { configJson(settings) },
            applyConfig = { body -> applyConfigJson(settings, vm, body) },
            readLog = { name ->
                when (name) {
                    "crash" -> app.crashLogText()
                    "anr" -> app.anrLogText()
                    "app" -> io.github.xhr666.wristchat.data.AppLog.read()
                    else -> "(未知日志:$name)"
                }
            },
        )
        if (svc.start()) {
            server = svc
            val ip = svc.localIp()
            if (ip == null) {
                status = "已启动,但未取到 IP。请确认手表已连接 WiFi(手机需同网)"
            } else {
                url = "http://$ip:${svc.port}"
                qr = QrUtil.generate(url, (150 * ctx.resources.displayMetrics.density).toInt())
                status = "扫码或用浏览器打开下方地址,先输入密钥"
            }
        } else {
            status = "启动失败,请重试"
        }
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
            SmallAction("‹") { onClose() }
            Text("手机同步", color = c.text, fontSize = 15.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
            Spacer(Modifier.width(30.dp))
        }
        Spacer(Modifier.height(6.dp))
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(status, color = c.hint, fontSize = 12.sp, textAlign = TextAlign.Center)
            qr?.let {
                Image(
                    bitmap = it.asImageBitmap(), contentDescription = "二维码",
                    modifier = Modifier
                        .size(146.dp)
                        .padding(6.dp)
                        .background(Color.White, androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
                        .padding(4.dp),
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(url, color = c.text, fontSize = 11.sp, textAlign = TextAlign.Center)
            Text("密钥:${settings.syncPin}", color = c.text, fontSize = 14.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            Text("手机需与手表同一网络;打开网页先输入密钥", color = c.hint, fontSize = 10.sp, textAlign = TextAlign.Center)
            Text("日志:连上后网页底部「打开日志页」(崩溃/卡死/运行日志)", color = c.hint, fontSize = 10.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                androidx.compose.material3.TextButton(onClick = {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("sync", "$url\nPIN:${settings.syncPin}"))
                }) { Text("复制地址", color = c.accent, fontSize = 12.sp) }
                androidx.compose.material3.TextButton(onClick = { onClose() }) { Text("停止并返回", color = c.accent, fontSize = 12.sp) }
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

private fun configJson(s: SettingsStore): String = org.json.JSONObject().apply {
    put("temperature", s.temperature); put("topP", s.topP)
    put("maxTokens", s.maxTokens); put("thinking", s.thinkingEnabled)
    put("effort", s.reasoningEffort); put("model", s.model)
    put("provider", s.providerId); put("baseUrl", s.baseUrl); put("apiPath", s.apiPath)
    put("customPrompt", s.systemPrompt.ifBlank { s.customPrompt })
    put("quickInputs", org.json.JSONArray(s.getQuickInputs()))
}.toString()

private fun applyConfigJson(s: SettingsStore, vm: SettingsViewModel, body: String): String {
    return try {
        val o = org.json.JSONObject(body)
        s.temperature = o.optDouble("temperature", 1.0).toFloat().coerceIn(0f, 2f)
        s.topP = o.optDouble("topP", 1.0).toFloat().coerceIn(0f, 1f)
        s.maxTokens = o.optInt("maxTokens", s.maxTokens).let { if (it <= 0) 0 else it.coerceAtMost(1_000_000) }
        s.thinkingEnabled = o.optBoolean("thinking", true)
        s.reasoningEffort = o.optString("effort", "low")
        s.model = o.optString("model", s.model)
        s.providerId = o.optString("provider", s.providerId)
        s.baseUrl = o.optString("baseUrl", s.baseUrl)
        s.apiPath = o.optString("apiPath", s.apiPath)
        val syncedPrompt = o.optString("customPrompt", s.systemPrompt.ifBlank { s.customPrompt })
        s.systemPrompt = syncedPrompt
        s.customPrompt = ""
        o.optJSONArray("quickInputs")?.let { arr -> s.setQuickInputs((0 until arr.length()).map { arr.optString(it) }) }
        o.optString("apiKey").takeIf { it.isNotBlank() }?.let { s.apiKey = it }
        o.optString("skillContent").takeIf { it.isNotBlank() }?.let { c ->
            SkillStore(vm.appContext).importFile(o.optString("skillName").ifBlank { "web_import.md" }, c)
        }
        o.optString("chatImport").takeIf { it.isNotBlank() }?.let { c ->
            val r = vm.importFromText(c, "web_chat.json")
            return if (r.startsWith("已导入")) "已保存;$r" else "已保存(聊天导入失败:$r)"
        }
        "已保存"
    } catch (e: Exception) { "保存失败:${e.message}" }
    }
