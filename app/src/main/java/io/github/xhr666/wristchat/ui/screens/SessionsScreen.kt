package io.github.xhr666.wristchat.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.xhr666.wristchat.data.SessionStore
import io.github.xhr666.wristchat.data.SettingsStore
import io.github.xhr666.wristchat.ui.*
import io.github.xhr666.wristchat.ui.chat.ChatViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 负一屏:会话列表(AI 标题),点击打开聊天;长按打开带明确图标的动作菜单 */
@Composable
fun SessionsScreen(settings: SettingsStore, vm: ChatViewModel, onOpenChat: () -> Unit) {
    val sessions by vm.sessions.observeAsState(emptyList())
    val currentSession by vm.session.observeAsState()
    val currentId = currentSession?.id
    val currentPage = LocalCurrentPage.current
    val listState = rememberLazyListState()
    val c = LocalWrist.current

    LaunchedEffect(currentPage) {
        if (currentPage == 0) { kotlinx.coroutines.delay(200); vm.refreshSessions() }
    }
    var actionTarget by remember { mutableStateOf<SessionStore.SessionBrief?>(null) }
    var renameTarget by remember { mutableStateOf<SessionStore.SessionBrief?>(null) }
    var deleteTarget by remember { mutableStateOf<SessionStore.SessionBrief?>(null) }

    ScreenScaffold(
        title = if (sessions.isEmpty()) "会话" else "会话(${sessions.size})",
        showTimeAlways = true,
        actions = {
            SmallIconAction(Icons.Filled.Add, "新建会话") {
                vm.newSession()
                onOpenChat()
            }
            SmallIconAction(Icons.Filled.Refresh, "刷新会话") { vm.refreshSessions() }
        },
        scrollIndicator = listState,
    ) {
        Column(Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 20.dp),
                contentPadding = PaddingValues(
                    top = LocalListCenterPad.current,
                    bottom = LocalListBottomPad.current,
                ),
            ) {
                itemsIndexed(sessions, key = { _, s -> s.id }) { _, s ->
                    val isCur = SessionRowState.isCurrent(s.id, currentId)
                    WCard(
                        title = s.title.ifBlank { "新会话" },
                        value = sub(s),
                        selected = isCur,
                        badge = SessionRowState.badgeText(isCur),
                        showChevron = true,
                        onClick = {
                            vm.setCurrentSession(s.id)
                            onOpenChat()
                        },
                        onLongClick = { actionTarget = s },
                    )
                }
                item { Spacer(Modifier.height(4.dp)) }
            }
            if (sessions.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
                    Text(
                        "暂无会话\n点右上角 ＋ 新建或回聊天页提问",
                        color = c.hint,
                        fontSize = 12.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.padding(bottom = 30.dp),
                    )
                }
            }
        }
        RotaryList(listState, enabled = currentPage == 0)
    }

    actionTarget?.let { s ->
        val actions = remember { UiActions.sessionMenuItems() }
        WActionSheet(
            title = s.title.ifBlank { "新会话" }.take(12),
            items = actions,
            onPick = { idx ->
                actionTarget = null
                if (idx == 0) renameTarget = s else deleteTarget = s
            },
            onCancel = { actionTarget = null },
        )
    }
    renameTarget?.let { s ->
        WInput(
            title = "重命名会话",
            initial = s.title.ifBlank { "新会话" },
            okText = "保存",
            onOk = { title ->
                val clean = title.trim()
                if (clean.isNotEmpty()) vm.renameSession(s.id, clean.take(24))
                renameTarget = null
            },
            onCancel = { renameTarget = null },
        )
    }
    deleteTarget?.let { s ->
        WConfirm(
            title = "删除会话",
            message = "删除「${s.title.take(14)}」?不可恢复",
            okText = "删除",
            danger = true,
            onOk = { vm.deleteSession(s.id); deleteTarget = null },
            onCancel = { deleteTarget = null },
        )
    }
}

private fun sub(s: SessionStore.SessionBrief): String {
    val cost = if (s.totalCost > 0) " · ¥%.4f".format(s.totalCost) else ""
    return "${s.msgCount} 条 · ${SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(s.updatedAt))}$cost"
}
