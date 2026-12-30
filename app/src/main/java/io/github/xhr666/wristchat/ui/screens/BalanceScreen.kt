package io.github.xhr666.wristchat.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.xhr666.wristchat.WristChatApp
import io.github.xhr666.wristchat.data.SettingsStore
import io.github.xhr666.wristchat.ui.*
import io.github.xhr666.wristchat.ui.balance.BalanceFormat
import io.github.xhr666.wristchat.ui.balance.BalanceViewModel
import io.github.xhr666.wristchat.ui.balance.BalanceViewModelFactory

@Composable
fun BalanceScreen(settings: SettingsStore) {
    val app = LocalContext.current.applicationContext as WristChatApp
    val vm: BalanceViewModel = viewModel(factory = BalanceViewModelFactory(app))
    val ui by vm.ui.observeAsState()
    val updated by vm.updatedAt.observeAsState("")
    val updatedMillis by vm.updatedAtMillis.observeAsState(0L)
    val refreshing by vm.refreshing.observeAsState(false)
    var tick by remember { mutableStateOf(System.currentTimeMillis()) }
    val listState = rememberLazyListState()
    val c = LocalWrist.current

    val page = LocalCurrentPage.current
    LaunchedEffect(page) {
        if (page == 2) {
            vm.refresh()
            while (true) {
                tick = System.currentTimeMillis()
                kotlinx.coroutines.delay(1000)
            }
        }
    }

    settings.rev
    ScreenScaffold(
        title = "余额",
        showTimeAlways = true,
        actions = { SmallIconAction(Icons.Filled.Refresh, "刷新余额") { vm.refresh() } },
        scrollIndicator = listState,
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 20.dp, end = 20.dp,
                top = LocalListCenterPad.current,
                bottom = LocalListBottomPad.current,
            ),
        ) {
            item(key = "bal_hero") {
                val shape = RoundedCornerShape(18.dp)
                val availText = ui?.available.orEmpty()
                val isOk = availText.contains("可用") || availText.contains("✓")
                val statusColor = if (isOk) c.success else c.danger
                Column(
                    Modifier
                        .fillMaxWidth()
                        .centerFocus()
                        .padding(vertical = 4.dp)
                        .clip(shape)
                        .background(c.surface)
                        .border(1.dp, c.border, shape)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val ago = when {
                        refreshing && updatedMillis <= 0L -> "正在更新…"
                        updatedMillis <= 0L -> ""
                        else -> {
                            val sec = ((tick - updatedMillis) / 1000).coerceAtLeast(0)
                            val timeStr = if (sec < 3600) "${sec}秒前" else "${sec / 3600}小时前"
                            val suffix = if (refreshing) " · 更新中" else ""
                            "更新于 $updated · $timeStr$suffix"
                        }
                    }
                    if (ago.isNotEmpty()) {
                        Text(ago, color = c.hint, fontSize = 10.5.sp, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(4.dp))
                    }
                    Text(
                        ui?.total ?: "--",
                        color = c.text,
                        fontSize = 36.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    if (availText.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(statusColor.copy(alpha = 0.14f))
                                .padding(horizontal = 9.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(6.dp).clip(CircleShape).background(statusColor))
                            Spacer(Modifier.width(5.dp))
                            Text(availText, color = statusColor, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
            item(key = "bal_peak") {
                val isPeak = ui?.peak == true
                val peakTint = if (isPeak) c.warning else c.success
                val peakBg = if (isPeak) c.warningBg else c.surface
                val shape = RoundedCornerShape(14.dp)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .centerFocus()
                        .padding(vertical = 4.dp)
                        .clip(shape)
                        .background(peakBg)
                        .border(1.dp, if (isPeak) peakTint.copy(alpha = 0.4f) else c.border, shape)
                        .padding(horizontal = 11.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(peakTint))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        ui?.peakLabel ?: "",
                        color = if (isPeak) peakTint else c.text,
                        fontSize = 11.5.sp,
                        lineHeight = 15.5.sp,
                    )
                }
            }
            item(key = "bal_sp1") { Spacer(Modifier.height(4.dp)) }
            item(key = "bal_topup") { WCard("充值余额", BalanceFormat.cardValue("充值余额", ui?.toppedUp ?: "")) }
            item(key = "bal_grant") { WCard("赠送余额", BalanceFormat.cardValue("赠送余额", ui?.granted ?: "")) }
            item(key = "bal_curr") { WCard("币种", BalanceFormat.cardValue("币种", ui?.currency ?: "")) }
            item(key = "bal_sp2") { Spacer(Modifier.height(2.dp)) }
            item(key = "bal_today") { WCard("今日已用", BalanceFormat.cardValue("今日已用", ui?.todayUsage ?: "")) }
            if (!(ui?.todayTokens.isNullOrEmpty())) {
                item(key = "bal_tokens") { WCard("今日 tokens", BalanceFormat.cardValue("今日 tokens", ui?.todayTokens ?: "")) }
            }
            item(key = "bal_total_cost") { WCard("本应用累计消费", BalanceFormat.cardValue("本应用累计消费", ui?.appTotalCost ?: "")) }
            item(key = "bal_src") { WCard("用量来源", BalanceFormat.cardValue("用量来源", ui?.usageSource ?: "")) }
            item(key = "bal_hint") {
                Text(
                    ui?.hint ?: "",
                    color = c.hint,
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().centerFocus().padding(top = 8.dp),
                )
            }
        }
        RotaryList(listState, enabled = LocalCurrentPage.current == 2)
    }
}
