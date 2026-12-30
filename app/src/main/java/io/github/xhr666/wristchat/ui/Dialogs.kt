package io.github.xhr666.wristchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 对话框规格(统一由 DialogController 驱动,Compose 原生居中) */
sealed class WSpec {
    data class Confirm(
        val title: String,
        val message: String,
        val ok: String = "确定",
        val cancel: String = "取消",
        val countdown: Int = 0,
        val danger: Boolean = UiActions.isDangerConfirm(title, ok),
        val onOk: () -> Unit,
        val onCancel: () -> Unit = {},
    ) : WSpec()
    data class Choice(
        val title: String,
        val items: List<String>,
        val checked: Int,
        val onPick: (Int) -> Unit,
    ) : WSpec()
    data class Input(
        val title: String,
        val initial: String,
        val password: Boolean = false,
        val multiline: Boolean = false,
        val ok: String = "保存",
        val digits: Int = 0,
        val onOk: (String) -> Unit,
    ) : WSpec()
    data class Items(
        val title: String,
        val items: List<String>,
        val onPick: (Int) -> Unit,
        val neutral: String? = null,
        val onNeutral: (() -> Unit)? = null,
    ) : WSpec()
    data class Text(val title: String, val body: String) : WSpec()
}

class DialogController {
    var spec by mutableStateOf<WSpec?>(null)
        private set

    /** 统一入口:弹出新规格;若替换掉一个尚未关闭的 Confirm,先通知其取消,避免外部状态悬挂 */
    private fun show(s: WSpec) {
        val old = spec
        if (old != null && old !== s) (old as? WSpec.Confirm)?.onCancel?.invoke()
        spec = s
        runCatching { io.github.xhr666.wristchat.data.AppLog.i("dlg", "open ${s::class.simpleName}") }
    }

    fun confirm(
        t: String,
        m: String,
        ok: String = "确定",
        countdown: Int = 0,
        danger: Boolean = UiActions.isDangerConfirm(t, ok),
        onCancel: () -> Unit = {},
        onOk: () -> Unit,
    ) {
        show(WSpec.Confirm(t, m, ok, countdown = countdown, danger = danger, onOk = onOk, onCancel = onCancel))
    }

    fun choice(t: String, items: List<String>, checked: Int, onPick: (Int) -> Unit) {
        show(WSpec.Choice(t, items, checked, onPick))
    }

    fun input(t: String, init: String, pw: Boolean = false, ml: Boolean = false, ok: String = "保存", digits: Int = 0, onOk: (String) -> Unit) {
        show(WSpec.Input(t, init, pw, ml, ok, digits, onOk))
    }

    fun items(t: String, list: List<String>, onPick: (Int) -> Unit, neutral: String? = null, onNeutral: (() -> Unit)? = null) {
        show(WSpec.Items(t, list, onPick, neutral, onNeutral))
    }

    fun text(t: String, body: String) { show(WSpec.Text(t, body)) }
    fun close() { spec = null }
    fun num(t: String, init: Float, min: Float, max: Float, onOk: (Float) -> Unit) {
        val pretty = if (init % 1f == 0f) init.toInt().toString() else init.toString()
        show(WSpec.Input(t, pretty, ok = "保存", onOk = { s ->
            val v = s.replace(',', '.').toFloatOrNull()
            if (v == null || v < min || v > max) { show(WSpec.Text("提示", "无效输入($min-$max)")); return@Input }
            onOk(v)
        }))
    }
}

@Composable
fun WDialogHost(d: DialogController) {
    val s = d.spec ?: return
    LaunchedEffect(s) {
        runCatching { io.github.xhr666.wristchat.data.AppLog.i("dlg", "host ${s.logTag()}") }
    }
    when (s) {
        is WSpec.Confirm -> {
            var remain by remember(s) { mutableStateOf(s.countdown) }
            LaunchedEffect(s.countdown) { if (s.countdown > 0) while (remain > 0) { kotlinx.coroutines.delay(1000); remain-- } }
            val c = LocalWrist.current
            CompactDialog(
                title = s.title,
                onDismiss = { d.close(); s.onCancel() },
                confirmText = s.ok,
                confirmEnabled = remain <= 0,
                confirmDanger = s.danger,
                onConfirm = {
                    d.close()
                    runCatching { s.onOk() }.onFailure { e ->
                        io.github.xhr666.wristchat.data.AppLog.i("dlg", "err ${e.javaClass.simpleName}")
                        d.text("出错", e.message ?: "操作异常")
                    }
                },
                dismissText = s.cancel.takeIf { it.isNotEmpty() },
            ) {
                Text(
                    (if (remain > 0) "确定 ${remain}s 后可用\n\n" else "") + s.message,
                    color = c.text,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier
                        .verticalScroll(LocalDialogScroll.current ?: rememberScrollState())
                        .padding(top = 4.dp, bottom = 20.dp),
                )
            }
        }
        is WSpec.Choice -> CompactDialog(title = s.title, onDismiss = { d.close() }, dismissText = "取消") {
            CompactRows(s.items, s.checked) { i ->
                d.close()
                runCatching { s.onPick(i) }.onFailure { e ->
                    io.github.xhr666.wristchat.data.AppLog.i("dlg", "err ${e.javaClass.simpleName}")
                    d.text("出错", e.message ?: "操作异常")
                }
            }
        }
        is WSpec.Input -> {
            var v by remember(s) { mutableStateOf(s.initial) }
            CompactDialog(
                title = s.title,
                onDismiss = { d.close() },
                confirmText = s.ok,
                onConfirm = {
                    d.close()
                    runCatching { s.onOk(v) }.onFailure { e ->
                        io.github.xhr666.wristchat.data.AppLog.i("dlg", "err ${e.javaClass.simpleName}")
                        d.text("出错", e.message ?: "操作异常")
                    }
                },
                dismissText = "取消",
            ) {
                NativeInput(
                    initial = s.initial,
                    password = s.password,
                    multiline = s.multiline,
                    digitLimit = s.digits,
                    onValueChange = { v = it },
                )
            }
        }
        is WSpec.Items -> CompactDialog(title = s.title, onDismiss = { d.close() }, dismissText = "关闭") {
            val c = LocalWrist.current
            val isDeleteList = s.title.contains("删除")
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(LocalDialogScroll.current ?: rememberScrollState())
                    .padding(top = 4.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                s.items.forEachIndexed { i, raw ->
                    val enabledState = when {
                        raw.startsWith("✓ ") -> true
                        raw.startsWith("○ ") -> false
                        else -> null
                    }
                    val label = if (enabledState != null) raw.drop(2) else raw
                    val shape = RoundedCornerShape(12.dp)
                    val tint = when {
                        isDeleteList -> c.danger
                        enabledState == true -> c.accent
                        else -> c.text
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(if (isDeleteList) c.danger.copy(alpha = 0.08f) else if (enabledState == true) c.accent.copy(alpha = 0.12f) else c.surface)
                            .border(
                                1.dp,
                                if (isDeleteList) c.danger.copy(alpha = 0.40f) else if (enabledState == true) c.accent.copy(alpha = 0.48f) else c.border,
                                shape,
                            )
                            .clickable {
                                d.close()
                                runCatching { s.onPick(i) }.onFailure { e ->
                                    io.github.xhr666.wristchat.data.AppLog.i("dlg", "err ${e.javaClass.simpleName}")
                                    d.text("出错", e.message ?: "操作异常")
                                }
                            }
                            .padding(horizontal = 11.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isDeleteList) {
                            Icon(Icons.Filled.Delete, contentDescription = null, tint = c.danger, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(8.dp))
                        } else if (enabledState == true) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = c.accent, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(8.dp))
                        } else if (enabledState == false) {
                            Box(Modifier.size(14.dp).border(1.5.dp, c.hint.copy(alpha = 0.55f), CircleShape))
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            label,
                            color = tint,
                            fontSize = 13.5.sp,
                            fontWeight = if (enabledState == true) FontWeight.Medium else FontWeight.Normal,
                            textAlign = if (isDeleteList || enabledState != null) TextAlign.Start else TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                s.neutral?.let { n ->
                    val neutralDanger = n.contains("删除")
                    val nTint = if (neutralDanger) c.danger else c.accent
                    val shape = RoundedCornerShape(12.dp)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp)
                            .clip(shape)
                            .background(nTint.copy(alpha = 0.12f))
                            .border(1.dp, nTint.copy(alpha = 0.45f), shape)
                            .clickable {
                                d.close()
                                runCatching { s.onNeutral?.invoke() }.onFailure { e ->
                                    io.github.xhr666.wristchat.data.AppLog.i("dlg", "err ${e.javaClass.simpleName}")
                                    d.text("出错", e.message ?: "操作异常")
                                }
                            }
                            .padding(horizontal = 11.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (neutralDanger) {
                            Icon(Icons.Filled.Delete, contentDescription = null, tint = nTint, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(n, color = nTint, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
        is WSpec.Text -> CompactDialog(title = s.title, onDismiss = { d.close() }, dismissText = "关闭") {
            Text(
                s.body,
                color = LocalWrist.current.text,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                modifier = Modifier
                    .verticalScroll(LocalDialogScroll.current ?: rememberScrollState())
                    .padding(top = 4.dp, bottom = 20.dp),
            )
        }
    }
}

/** 日志用的规格标识 */
private fun WSpec.logTag(): String = when (this) {
    is WSpec.Confirm -> "Confirm:$title"
    is WSpec.Choice -> "Choice:$title"
    is WSpec.Input -> "Input:$title"
    is WSpec.Items -> "Items:$title"
    is WSpec.Text -> "Text:$title"
}
