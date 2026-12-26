package io.github.xhr666.wristchat.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.xhr666.wristchat.WristChatApp
import io.github.xhr666.wristchat.data.SettingsStore
import io.github.xhr666.wristchat.ui.*
import io.github.xhr666.wristchat.ui.balance.BalanceViewModel
import io.github.xhr666.wristchat.ui.balance.BalanceViewModelFactory

@Composable
fun BalanceScreen(settings: SettingsStore) {
    val app = LocalContext.current.applicationContext as WristChatApp
    val vm: BalanceViewModel = viewModel(factory = BalanceViewModelFactory(app))
    val ui by vm.ui.observeAsState()
    val updated by vm.updatedAt.observeAsState("")
    val updatedMillis by vm.updatedAtMillis.observeAsState(0L)
    // 仅在停留在余额页时按秒刷新"更新于 N 秒前"，不在后台邻页空转耗电
    var tick by remember { mutableStateOf(0L) }
    val listState = rememberLazyListState()
    val c = LocalWrist.current

    // 每次真正进入余额页都刷新(以页码为 key,而非 Boolean)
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

    settings.rev   // 订阅设置变化,服务商/模型切换后立即刷新本页文案
    ScreenScaffold(title = "余额", showTimeAlways = true,
        actions = { SmallAction("⟳") { vm.refresh() } },
        scrollIndicator = listState) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 20.dp, end = 20.dp,
                top = LocalListCenterPad.current,
                bottom = LocalListBottomPad.current,
            ),
        ) {
            item(key = "bal_peak") {
                Column(Modifier.fillMaxWidth().centerFocus()) {
                    val ago = if (updatedMillis <= 0L) "" else {
                        val sec = ((tick - updatedMillis) / 1000).coerceAtLeast(0)
                        "更新于 $updated（${sec}秒前）"
                    }
                    if (ago.isNotEmpty()) Text(ago, color = c.hint, fontSize = 11.sp,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp), textAlign = TextAlign.Center)
                    Text(ui?.peakLabel ?: "", color = c.text, fontSize = 12.sp, lineHeight = 16.sp,
                        modifier = Modifier.fillMaxWidth().background(c.surface, RoundedCornerShape(16.dp)).padding(10.dp))
                }
            }
            item(key = "bal_total") {
                Text(ui?.total ?: "--", color = c.text, fontSize = 40.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth().centerFocus().padding(top = 10.dp), textAlign = TextAlign.Center)
            }
            item(key = "bal_avail") {
                Text(ui?.available ?: "", color = if (ui?.available?.contains("✓") == true) c.accent else c.hint,
                    fontSize = 12.sp, modifier = Modifier.fillMaxWidth().centerFocus(), textAlign = TextAlign.Center)
            }
            item(key = "bal_sp1") { Spacer(Modifier.height(8.dp)) }
            item(key = "bal_topup") { WCard("充值余额", ui?.toppedUp ?: "") }
            item(key = "bal_grant") { WCard("赠送余额", ui?.granted ?: "") }
            item(key = "bal_curr") { WCard("币种", ui?.currency ?: "") }
            item(key = "bal_sp2") { Spacer(Modifier.height(4.dp)) }
            item(key = "bal_today") { WCard("今日已用", ui?.todayUsage ?: "") }
            if (!(ui?.todayTokens.isNullOrEmpty())) {
                item(key = "bal_tokens") { WCard("今日 tokens", ui?.todayTokens ?: "") }
            }
            item(key = "bal_total_cost") { WCard("本应用累计消费", ui?.appTotalCost ?: "") }
            item(key = "bal_src") { WCard("用量来源", ui?.usageSource ?: "") }
            item(key = "bal_hint") {
                Text(ui?.hint ?: "", color = c.hint, fontSize = 10.sp, lineHeight = 14.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().centerFocus().padding(top = 8.dp))
            }
        }
        RotaryList(listState, enabled = LocalCurrentPage.current == 2)
    }
}
