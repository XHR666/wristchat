package io.github.xhr666.wristchat.ui.lock

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.xhr666.wristchat.data.SettingsStore
import io.github.xhr666.wristchat.ui.LockGate
import io.github.xhr666.wristchat.ui.LocalWrist
import java.security.MessageDigest

@Composable
fun LockScreen(settings: SettingsStore, onUnlocked: () -> Unit) {
    val c = LocalWrist.current
    var input by remember { mutableStateOf("") }
    var hint by remember { mutableStateOf("请输入密码") }
    var isError by remember { mutableStateOf(false) }
    var lockedUntil by remember { mutableStateOf(0L) }
    var pendingReset by remember { mutableStateOf(settings.pendingReset0000) }

    fun check(pin: String) {
        val s = settings
        if (s.pendingReset0000 && pin == "0000") {
            s.passwordEnabled = false; s.passwordHash = ""; s.passwordSalt = ""
            s.pendingReset0000 = false; s.failCount = 0; s.lastFiveInputs = ""
            pendingReset = false
            LockGate.unlocked = true
            onUnlocked(); return
        }
        if (s.passwordHash.isNotEmpty() && hash(pin, s.passwordSalt) == s.passwordHash) {
            s.failCount = 0; s.lastFiveInputs = ""; s.pendingReset0000 = false
            pendingReset = false
            LockGate.unlocked = true
            onUnlocked(); return
        }
        s.failCount += 1
        val h = hashPinPlain(pin)
        val last = (s.lastFiveInputs.split(",").filter { it.isNotEmpty() } + h).takeLast(5)
        s.lastFiveInputs = last.joinToString(",")
        val h0 = hashPinPlain("0000")
        if (last.size >= 5 && last.all { it == h0 }) { s.pendingReset0000 = true; pendingReset = true }
        isError = true
        if (s.failCount >= 5) {
            lockedUntil = System.currentTimeMillis() + 30_000
            s.failCount = 0
            hint = "错误 5 次，锁定 30 秒"
        } else hint = "密码错误，还可尝试 ${5 - s.failCount} 次"
    }

    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(lockedUntil) {
        if (lockedUntil > 0L) {
            while (System.currentTimeMillis() < lockedUntil) {
                now = System.currentTimeMillis()
                kotlinx.coroutines.delay(250)
            }
            now = System.currentTimeMillis()
            isError = false
            hint = if (pendingReset) "提示：重置通道就绪" else "请输入密码"
        }
    }
    val locked = now < lockedUntil

    Column(
        Modifier
            .fillMaxSize()
            .background(c.bg),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val diameter = minOf(maxWidth.value, maxHeight.value)
            val key = LockPad.keyDp(diameter).dp
            val pad = (diameter * 0.055f).dp
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = pad, vertical = pad),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("WristChat", color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LockPad.pinSlots(input.length, 4).forEach { filled ->
                        Box(
                            Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(if (filled) c.accent else Color.Transparent)
                                .border(1.5.dp, if (filled) c.accent else c.hint.copy(alpha = 0.6f), CircleShape),
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    hint,
                    color = if (isError) c.danger else c.hint,
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
                Spacer(Modifier.height(5.dp))
                val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "", "0", "⌫")
                keys.chunked(3).forEach { rowKeys ->
                    Row {
                        rowKeys.forEach { k ->
                            val active = k.isNotEmpty()
                            Box(
                                Modifier
                                    .size(key)
                                    .padding(2.dp)
                                    .clip(CircleShape)
                                    .background(if (!active) Color.Transparent else c.surface)
                                    .then(
                                        if (active) Modifier.border(0.8.dp, c.border, CircleShape)
                                        else Modifier,
                                    )
                                    .clickable(enabled = !locked && active) {
                                        if (k == "⌫") {
                                            if (input.isNotEmpty()) input = input.dropLast(1)
                                        } else {
                                            if (input.length < 4) {
                                                isError = false
                                                input += k
                                                if (input.length == 4) { val p = input; input = ""; check(p) }
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    k,
                                    color = if (k == "⌫") c.hint else c.text,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun hash(pin: String, salt: String): String {
    val md = MessageDigest.getInstance("SHA-256")
    return md.digest("$salt:$pin".toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}

private fun hashPinPlain(pin: String): String {
    val md = MessageDigest.getInstance("SHA-256")
    return md.digest(pin.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}
