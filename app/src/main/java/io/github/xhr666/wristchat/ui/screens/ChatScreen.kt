package io.github.xhr666.wristchat.ui.screens

import android.widget.TextView
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import io.github.xhr666.wristchat.data.ThinkLabel
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import io.github.xhr666.wristchat.data.FormulaText
import io.github.xhr666.wristchat.data.MdTables
import io.github.xhr666.wristchat.data.MessageStamp
import io.github.xhr666.wristchat.data.RichDoc
import io.github.xhr666.wristchat.ui.ChatFont
import io.github.xhr666.wristchat.data.Session
import io.github.xhr666.wristchat.data.SettingsStore
import io.github.xhr666.wristchat.ui.*
import io.github.xhr666.wristchat.ui.chat.ChatViewModel
import io.github.xhr666.wristchat.ui.chat.RichText
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.repeatOnLifecycle
import io.noties.markwon.Markwon
import kotlinx.coroutines.launch

@Composable
fun ChatScreen(settings: SettingsStore, vm: ChatViewModel) {
    val session by vm.session.observeAsState()
    val title by vm.title.observeAsState("")
    val status by vm.status.observeAsState()
    val quickInputs by vm.quickInputs.observeAsState(emptyList())
    var quickPanel by remember { mutableStateOf(false) }
    // 设置里改了快捷输入 → 聊天页立刻刷新(原来要重启应用)
    LaunchedEffect(settings.rev) { vm.refreshQuickInputs() }
    var fullscreenInput by remember { mutableStateOf(false) }
    var showDetails by remember { mutableStateOf(false) }
    var newSessionAsk by remember { mutableStateOf(false) }
    var msgMenuTarget by remember { mutableStateOf<io.github.xhr666.wristchat.data.ChatMessage?>(null) }
    var thinkViewer by remember { mutableStateOf<ThinkViewerData?>(null) }
    val currentPage = LocalCurrentPage.current
    val c = LocalWrist.current

    val frame by vm.frame.observeAsState(0)
    val streamingTs by vm.streamingTs.observeAsState(0L)
    val liveContent by vm.liveContent.observeAsState("")
    val liveReason by vm.liveReason.observeAsState("")
    val liveTool by vm.liveTool.observeAsState("")
    val thinkStart by vm.thinkStartMs.observeAsState(0L)
    val sending by vm.sending.observeAsState(false)
    val totalCount = remember(frame, session) { session?.messages?.size ?: 0 }
    // Markwon 全进程复用一份,避免每次进聊天页在主线程重建插件链
    val screenCtx = LocalContext.current
    val markwon = remember(screenCtx) { RichText.markwon(screenCtx) }
    // 列表倒序:第 0 项就是最后一条,打开时已经在底部,不会从顶上滚下来。
    val sessionId = session?.id
    var visibleLimit by remember(sessionId) { mutableIntStateOf(io.github.xhr666.wristchat.data.MessageWindow.INITIAL) }
    val visibleReversed = remember(frame, session, visibleLimit) {
        io.github.xhr666.wristchat.data.MessageWindow.sliceLatestReversed(session?.messages, visibleLimit)
    }
    val hiddenOlder = io.github.xhr666.wristchat.data.MessageWindow.hiddenCount(totalCount, visibleLimit)
    val listState = remember(sessionId) { androidx.compose.foundation.lazy.LazyListState(0, 0) }
    var stickToEnd by remember(sessionId) { mutableStateOf(true) }
    // 跟底的那一下自己也会改滚动位置。这段时间不能当成用户往上翻。
    var following by remember(sessionId) { mutableStateOf(false) }
    fun atBottom() = listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset <= 8
    LaunchedEffect(sessionId, listState) {
        androidx.compose.runtime.snapshotFlow {
            Triple(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset, listState.isScrollInProgress)
        }.collect { (firstIdx, _, inProgress) ->
            if (following) return@collect
            // 还停在最后一条、但已经往上翻进这条消息里面时,下标仍是 0。
            // 只看下标的话,流式输出会继续把画面拽回底部。
            if (!atBottom()) stickToEnd = false
            else if (!inProgress) stickToEnd = true
            // 滚近已加载窗口顶端时自动向前扩容一批历史消息
            val total = session?.messages?.size ?: 0
            if (visibleLimit < total && firstIdx >= (visibleLimit - 5).coerceAtLeast(1)) {
                visibleLimit = io.github.xhr666.wristchat.data.MessageWindow.expand(visibleLimit, total)
            }
        }
    }
    // 进入聊天页、切回前台或单轮生成结束时补齐磁盘状态，取消空闲 3 秒轮询省电
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    LaunchedEffect(currentPage) {
        if (currentPage != 1) quickPanel = false
    }
    LaunchedEffect(sessionId, currentPage, sending, lifecycleOwner) {
        if (currentPage != 1 || sending) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            vm.catchUpFromDisk()
        }
    }
    val tailMark = visibleReversed.firstOrNull()?.let { it.content.length + it.reasoning.length } ?: 0
    LaunchedEffect(sessionId, tailMark, settings.autoScroll, stickToEnd) {
        if (!settings.autoScroll || !stickToEnd || visibleReversed.isEmpty() || !atBottom()) return@LaunchedEffect
        if (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0) return@LaunchedEffect
        kotlinx.coroutines.delay(48)
        if (!stickToEnd) return@LaunchedEffect
        following = true
        try {
            listState.scrollToItem(0)
        } finally {
            following = false
        }
    }

    WToast(status)

    if (fullscreenInput) {
        FullscreenInputOverlay(vm, onClose = { fullscreenInput = false })
        return
    }

    settings.rev   // 订阅设置变化(模型名等)
    ScreenScaffold(
        title = title.ifBlank { settings.model }.let { if (it == "新会话") settings.model else it },
        showTimeAlways = true,
        scrollIndicator = listState,
        scrollFromEnd = true,
        actions = {
            SmallIconAction(Icons.Filled.Info, "对话详情") { showDetails = true }
            SmallIconAction(Icons.Filled.List, "快捷输入", highlighted = quickPanel) { quickPanel = !quickPanel }
            SmallIconAction(Icons.Filled.Add, "新会话") { newSessionAsk = true }
        },
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
        val cfg = androidx.compose.ui.platform.LocalConfiguration.current
        val screenDiameter = minOf(cfg.screenWidthDp, cfg.screenHeightDp).toFloat()
        val quickInset = io.github.xhr666.wristchat.ui.common.RoundInsets.barInset(screenDiameter, 64f, 160f).coerceAtLeast(18f).dp
        val pillHeight = 32.dp
        val pillBottom = 14.dp
        val pillWidth = io.github.xhr666.wristchat.ui.common.RoundInsets.floatingPillWidth(
            diameter = screenDiameter,
            pillHeight = pillHeight.value,
            bottomMargin = pillBottom.value,
            safetyMargin = 5f,
        ).dp
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                reverseLayout = true,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 18.dp,
                    bottom = pillHeight + pillBottom + 16.dp,
                ),
            ) {
                itemsIndexed(
                    visibleReversed,
                    key = { _, m -> "${m.role}-${m.ts}" },
                    contentType = { _, m -> if (m.role == "user") "user" else "ai" },
                ) { _, m ->
                    MessageItem(
                        m, markwon, settings, listState,
                        streaming = m.ts == streamingTs && streamingTs != 0L,
                        thinkStartMs = thinkStart,
                        liveContent = if (m.ts == streamingTs && streamingTs != 0L) liveContent else null,
                        liveReason = if (m.ts == streamingTs && streamingTs != 0L) liveReason else null,
                        liveTool = if (m.ts == streamingTs && streamingTs != 0L) liveTool else null,
                        onLongPress = { msgMenuTarget = m },
                        onOpenThink = { thinkViewer = it },
                    )
                }
                if (hiddenOlder > 0) {
                    item(key = "load_older", contentType = "footer") {
                        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                            Text(
                                "加载更早消息（还有 $hiddenOlder 条）",
                                color = c.accent,
                                fontSize = 11.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(c.surface)
                                    .border(1.dp, c.border, RoundedCornerShape(50))
                                    .clickable {
                                        visibleLimit = io.github.xhr666.wristchat.data.MessageWindow.expand(visibleLimit, totalCount)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
            }
            if (quickPanel) {
                Column(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(horizontal = quickInset, vertical = 3.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(c.surface.copy(alpha = 0.96f))
                        .border(1.dp, c.border, RoundedCornerShape(16.dp))
                        .heightIn(max = 140.dp)
                        .verticalScroll(androidx.compose.foundation.rememberScrollState())
                        .padding(vertical = 4.dp),
                ) {
                    quickInputs.forEachIndexed { i, q ->
                        if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
                        Text(q, color = c.text, fontSize = 13.sp, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { vm.useQuickInput(q); quickPanel = false }
                                .padding(horizontal = 12.dp, vertical = 8.dp))
                    }
                    if (quickInputs.isEmpty()) Text("暂无快捷输入(设置里添加)", color = c.hint, fontSize = 12.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(12.dp))
                }
            }
            val tail = visibleReversed.firstOrNull()
            val draft by vm.draft.observeAsState("")
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = pillBottom),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (!sending && tail != null && tail.role == "assistant" && tail.incomplete) {
                    Text(
                        "继续生成",
                        color = c.accent,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .padding(bottom = 5.dp)
                            .clip(RoundedCornerShape(50))
                            .background(c.surface.copy(alpha = 0.95f))
                            .border(1.dp, c.accent.copy(alpha = 0.45f), RoundedCornerShape(50))
                            .clickable { vm.continueLast() }
                            .padding(horizontal = 11.dp, vertical = 3.5.dp),
                    )
                }
                Row(
                    Modifier
                        .width(pillWidth)
                        .height(pillHeight)
                        .clip(RoundedCornerShape(50))
                        .background(c.surface.copy(alpha = 0.94f))
                        .border(1.dp, c.border, RoundedCornerShape(50))
                        .clickable { quickPanel = false; fullscreenInput = true }
                        .padding(start = 11.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        draft.ifEmpty { "输入消息…" },
                        color = if (draft.isBlank()) c.hint else c.text,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(5.dp))
                    Box(
                        Modifier
                            .size(23.dp)
                            .clip(CircleShape)
                            .background(c.accent),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.Send, contentDescription = "输入消息", tint = Color.White, modifier = Modifier.size(12.dp))
                    }
                }
            }
        }
        }
        RotaryList(listState, enabled = currentPage == 1, sign = -1)
    }

    // 只在打开详情时才刷新一次,不再在组合期间调用
    LaunchedEffect(showDetails) { if (showDetails) vm.refreshDetails() }
    val details by vm.details.observeAsState()
    if (showDetails && details != null) {
        WConfirm("对话详情", detailsText(details!!), okText = "关闭", cancelText = "",
            onOk = { showDetails = false }, onCancel = { showDetails = false })
    }
    if (newSessionAsk) {
        WConfirm("新会话", "开始新会话?当前对话保留在历史中", okText = "确定",
            onOk = { vm.newSession(); newSessionAsk = false }, onCancel = { newSessionAsk = false })
    }
    msgMenuTarget?.let { target ->
        val hasReason = target.role != "user" && target.reasoning.isNotBlank()
        val menuItems = remember(hasReason) { UiActions.messageMenuItems(hasReason) }
        WActionSheet(
            title = if (target.role == "user") "消息操作" else "回复操作",
            items = menuItems,
            onPick = { idx ->
                msgMenuTarget = null
                val cm = screenCtx.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                    as? android.content.ClipboardManager
                when (idx) {
                    0 -> {
                        cm?.setPrimaryClip(android.content.ClipData.newPlainText("plain", UiActions.messagePlainText(target.content)))
                        android.widget.Toast.makeText(screenCtx, "已复制纯文本", android.widget.Toast.LENGTH_SHORT).show()
                    }
                    1 -> {
                        cm?.setPrimaryClip(android.content.ClipData.newPlainText("markdown", target.content))
                        android.widget.Toast.makeText(screenCtx, "已复制原 Markdown", android.widget.Toast.LENGTH_SHORT).show()
                    }
                    2 -> {
                        cm?.setPrimaryClip(android.content.ClipData.newPlainText("reasoning", target.reasoning))
                        android.widget.Toast.makeText(screenCtx, "已复制思考过程", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onCancel = { msgMenuTarget = null },
        )
    }
    thinkViewer?.let { data ->
        val segs = remember(data) {
            io.github.xhr666.wristchat.data.ThinkText.pieces(data.reasoning, data.toolNote, data.citations)
        }
        CompactDialog(
            title = data.title,
            onDismiss = { thinkViewer = null },
            confirmText = "复制",
            onConfirm = {
                val cm = screenCtx.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                    as? android.content.ClipboardManager
                val full = if (segs.isEmpty()) data.reasoning else segs.joinToString("\n\n") { it.text }
                cm?.setPrimaryClip(android.content.ClipData.newPlainText("reasoning", full))
                android.widget.Toast.makeText(screenCtx, "已复制思考过程", android.widget.Toast.LENGTH_SHORT).show()
                thinkViewer = null
            },
            dismissText = "关闭",
        ) {
            val scroll = LocalDialogScroll.current ?: rememberScrollState()
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(scroll)
                    .padding(top = 4.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (segs.isEmpty()) {
                    Text(data.reasoning, color = c.text, fontSize = 12.5.sp, lineHeight = 18.sp)
                } else {
                    segs.forEach { seg ->
                        Text(
                            seg.text,
                            color = if (seg.tool) c.accent else c.text,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                        )
                    }
                }
            }
        }
    }
}

data class ThinkViewerData(
    val title: String,
    val reasoning: String,
    val toolNote: String,
    val citations: String,
)

private fun detailsText(d: io.github.xhr666.wristchat.ui.chat.ConvDetails): String = buildString {
    append("消息数:${d.messageCount}\n")
    append("请求次数:${d.requests}\n")
    append("总 tokens:${d.totalTokens}\n")
    append("缓存命中率:${"%.1f".format(d.cacheHitRate * 100)}%\n")
    append("当前上下文:${d.contextTokens} / ${d.contextWindow}\n")
    append("消耗余额:¥${"%.4f".format(d.totalCost)}\n")
    append("已压缩消息:${d.compressed}")
}

/** 消息气泡 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MessageItem(
    m: io.github.xhr666.wristchat.data.ChatMessage,
    markwon: Markwon,
    settings: SettingsStore,
    listState: androidx.compose.foundation.lazy.LazyListState,
    streaming: Boolean = false,
    thinkStartMs: Long = 0L,
    liveContent: String? = null,
    liveReason: String? = null,
    liveTool: String? = null,
    onLongPress: (() -> Unit)? = null,
    onOpenThink: ((ThinkViewerData) -> Unit)? = null,
) {
    val c = LocalWrist.current
    val isUser = m.role == "user"
    val alignRight = ChatBubbleLayout.alignRight(isUser, settings.messageSwap)
    val corners = ChatBubbleLayout.cornerRadiiDp(alignRight)
    val bubbleShape = RoundedCornerShape(
        topStart = corners.topStart.dp,
        topEnd = corners.topEnd.dp,
        bottomStart = corners.bottomStart.dp,
        bottomEnd = corners.bottomEnd.dp,
    )
    val bubbleLongPress = if (streaming) null else onLongPress
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.5.dp),
        horizontalAlignment = if (alignRight) Alignment.End else Alignment.Start,
    ) {
        val reason = io.github.xhr666.wristchat.data.StreamText.show(m.reasoning, liveReason, streaming)
        val note = if (streaming && liveTool != null) liveTool else m.toolNote
        val body = io.github.xhr666.wristchat.data.StreamText.show(m.content, liveContent, streaming)
        if (!isUser && (reason.isNotBlank() || note.isNotBlank() || m.citations.isNotBlank())) {
            ThinkBlock(m.copy(reasoning = reason), streaming, thinkStartMs, note, m.citations, onOpenThink)
        }
        Box(
            Modifier
                .widthIn(max = if (isUser) 174.dp else 202.dp)
                .padding(top = 3.dp)
                .clip(bubbleShape)
                .background(if (isUser) c.bubbleUser else c.bubbleAi)
                .then(if (!isUser) Modifier.border(0.8.dp, c.border, bubbleShape) else Modifier)
                .then(
                    if (bubbleLongPress != null) {
                        Modifier.combinedClickable(onClick = {}, onLongClick = bubbleLongPress)
                    } else Modifier,
                )
                .padding(horizontal = 10.dp, vertical = 9.dp),
        ) {
            Column {
                m.imgs.firstOrNull()?.let { MsgImage(it) }
                if (m.imgs.size > 1) {
                    Text("共 ${m.imgs.size} 张图片", color = LocalWrist.current.hint, fontSize = 10.sp,
                        modifier = Modifier.padding(bottom = 2.dp))
                }
                if (body.isBlank() && reason.isBlank() && !isUser) {
                    Text(if (streaming) "正在输出…" else "思考中…", color = c.hint, fontSize = 12.sp,
                        fontFamily = chatFamily(settings.chatFont))
                } else if (body.isNotBlank() || m.imgs.isEmpty()) {
                    MsgContent(body, isUser, markwon, settings, streaming = streaming && !isUser, onLongPress = bubbleLongPress)
                }
            }
        }
        if (!isUser && !streaming && m.content.isNotBlank()) {
            var copied by remember(m.ts) { mutableStateOf(false) }
            LaunchedEffect(copied) {
                if (copied) {
                    kotlinx.coroutines.delay(1600)
                    copied = false
                }
            }
            Row(
                Modifier.padding(top = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (m.cost > 0 || (m.usage?.totalTokens ?: 0) > 0) {
                    Text("tokens:${m.usage?.totalTokens ?: 0} · ¥%.4f".format(m.cost), color = c.hint, fontSize = 9.sp)
                }
                val ctx = LocalContext.current
                Text(
                    if (copied) "已复制" else "复制",
                    color = if (copied) c.success else c.accent,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (copied) c.success.copy(alpha = 0.14f) else c.surface)
                        .border(
                            0.8.dp,
                            if (copied) c.success.copy(alpha = 0.5f) else c.border,
                            RoundedCornerShape(50),
                        )
                        .clickable {
                            val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                                as? android.content.ClipboardManager
                            cm?.setPrimaryClip(android.content.ClipData.newPlainText("reply", m.content))
                            copied = true
                            android.widget.Toast.makeText(ctx, "已复制", android.widget.Toast.LENGTH_SHORT).show()
                        }
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
        }
        if (settings.showMessageTime) {
            val stamp = MessageStamp.text(m.ts)
            if (stamp.isNotEmpty()) Text(stamp, color = c.hint, fontSize = 10.sp, fontFamily = chatFamily(settings.chatFont),
                modifier = Modifier.padding(top = 1.dp))
        }
    }
}

@Composable
private fun ThinkBlock(
    m: io.github.xhr666.wristchat.data.ChatMessage,
    streaming: Boolean,
    thinkStartMs: Long,
    toolNote: String,
    citations: String,
    onOpenThink: ((ThinkViewerData) -> Unit)? = null,
) {
    val c = LocalWrist.current
    var wide by remember(m.ts) { mutableStateOf(false) }
    var follow by remember(m.ts) { mutableStateOf(true) }
    val scroll = androidx.compose.foundation.rememberScrollState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(streaming) {
        while (streaming) {
            now = System.currentTimeMillis()
            kotlinx.coroutines.delay(500)
        }
    }
    val seconds = if (streaming && thinkStartMs > 0L) {
        ((now - thinkStartMs).coerceAtLeast(0L)) / 1000L
    } else m.reasoningMs / 1000L
    val gate = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && scroll.value < scroll.maxValue - 8) follow = false
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(scroll) {
        androidx.compose.runtime.snapshotFlow { scroll.value to scroll.maxValue }.collect { (v, max) ->
            if (!follow && max > 0 && v >= max - 4) follow = true
        }
    }
    LaunchedEffect(m.reasoning, follow, streaming, wide) {
        if (streaming && follow) scroll.scrollTo(scroll.maxValue)
    }
    val label = if (streaming) ThinkLabel.streaming(seconds) else ThinkLabel.done(seconds)
    Column(Modifier.fillMaxWidth().padding(bottom = 3.dp)) {
        val pillShape = RoundedCornerShape(10.dp)
        Row(
            Modifier
                .fillMaxWidth()
                .clip(pillShape)
                .background(c.surface)
                .border(0.8.dp, c.border, pillShape)
                .clickable {
                    if (ThinkSheetMode.shouldOpenDialog(streaming)) {
                        onOpenThink?.invoke(ThinkViewerData(label, m.reasoning, toolNote, citations))
                    } else {
                        wide = !wide
                        if (wide) follow = true
                    }
                }
                .padding(horizontal = 9.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                label,
                color = c.hint, fontSize = 11.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            Icon(
                if (streaming && wide) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowRight,
                contentDescription = if (streaming) "切换预览高度" else "查看思考过程",
                tint = c.accent,
                modifier = Modifier.size(16.dp),
            )
        }
        if (streaming) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, start = 4.dp)
                    .height(IntrinsicSize.Min),
            ) {
                Box(
                    Modifier
                        .width(2.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(1.dp))
                        .background(c.accent.copy(alpha = 0.55f)),
                )
                Spacer(Modifier.width(7.dp))
                Box(
                    Modifier
                        .weight(1f)
                        .height(if (wide) 180.dp else 72.dp)
                        .nestedScroll(gate)
                        .verticalScroll(scroll),
                ) {
                    val segs = io.github.xhr666.wristchat.data.ThinkText.pieces(m.reasoning, toolNote, citations)
                    Column(Modifier.padding(vertical = 2.dp)) {
                        if (segs.isEmpty()) {
                            Text(m.reasoning, color = c.hint, fontSize = 11.5.sp, lineHeight = 16.sp)
                        } else {
                            segs.forEach { seg ->
                                Text(
                                    seg.text,
                                    color = if (seg.tool) c.accent else c.hint,
                                    fontSize = 11.5.sp,
                                    lineHeight = 16.sp,
                                    modifier = Modifier.padding(vertical = 1.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 消息内图片缩略图(IO 解码,不卡主线程) */
@Composable
private fun MsgImage(name: String) {
    val ctx = LocalContext.current
    val bmp by produceState<android.graphics.Bitmap?>(null, name) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            io.github.xhr666.wristchat.data.Attachments.loadThumb(ctx, name)
        }
    }
    bmp?.let { b ->
        Box(Modifier.fillMaxWidth().heightIn(max = 150.dp), contentAlignment = Alignment.Center) {
            androidx.compose.foundation.Image(
                bitmap = b.asImageBitmap(),
                contentDescription = "图片",
                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)),
                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
            )
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
fun MsgContent(
    text: String,
    isUser: Boolean,
    markwon: Markwon,
    settings: SettingsStore,
    streaming: Boolean = false,
    onLongPress: (() -> Unit)? = null,
) {
    val c = LocalWrist.current
    val shown = if (!isUser && io.github.xhr666.wristchat.ui.chat.TextTransform.shouldReverse(settings.textRtl, text) &&
        !io.github.xhr666.wristchat.ui.chat.Latex.hasMath(text)) {
        io.github.xhr666.wristchat.ui.chat.TextTransform.reversePerLine(text)
    } else text
    val color = c.text.toArgbCompat()
    if (streaming) {
        Text(shown, color = c.text, fontSize = 14.sp, lineHeight = 18.sp, fontFamily = chatFamily(settings.chatFont))
        return
    }
    if (isPlainTextFastPath(shown)) {
        PlainComposeText(shown, color, settings)
        return
    }
    val bubbleInnerDp = if (isUser) 152.dp else 180.dp
    if (!settings.latexEnabled) {
        MdPieces(shown, color, markwon, settings, text, onLongPress)
        return
    }
    DocumentBody(shown, color, markwon, settings, text, bubbleInnerDp, onLongPress = onLongPress)
}

/** 不含任何 Markdown 标记、公式分隔符、SVG 或盒绘字符时，直接走 Compose 原生 Text（免 AndroidView 与解析开销）。 */
private fun isPlainTextFastPath(text: String): Boolean {
    if (text.isEmpty()) return true
    for (ch in text) {
        if (ch in "`*_#$\\|<>[]~" || ch.code in 0x2500..0x259F || ch.code in 0x2800..0x28FF) return false
    }
    if (text.contains("- ") || text.contains("1. ")) return false
    return true
}

@Composable
private fun PlainComposeText(text: String, color: Int, settings: SettingsStore) {
    val align = when (settings.textAlignMode) {
        "center" -> androidx.compose.ui.text.style.TextAlign.Center
        "right" -> androidx.compose.ui.text.style.TextAlign.End
        else -> androidx.compose.ui.text.style.TextAlign.Start
    }
    Text(
        text = text,
        color = Color(color),
        fontSize = 14.sp,
        lineHeight = 18.sp,
        fontFamily = chatFamily(settings.chatFont),
        textAlign = align,
    )
}

private fun chatFamily(id: String): FontFamily = when (ChatFont.normalize(id)) {
    "serif" -> FontFamily.Serif
    "mono" -> FontFamily.Monospace
    else -> FontFamily.Default
}

private fun chatTypeface(id: String): android.graphics.Typeface = when (ChatFont.normalize(id)) {
    "serif" -> android.graphics.Typeface.SERIF
    "mono" -> android.graphics.Typeface.MONOSPACE
    else -> android.graphics.Typeface.DEFAULT
}

@Composable
private fun DocumentBody(
    text: String,
    color: Int,
    markwon: Markwon,
    settings: SettingsStore,
    raw: String,
    maxWidthDp: androidx.compose.ui.unit.Dp,
    depth: Int = 0,
    onLongPress: (() -> Unit)? = null,
) {
    val parts = remember(text) { MdTables.split(text) }
    if (parts.isEmpty()) {
        LaidText(text, color, markwon, settings, raw, maxWidthDp, depth, onLongPress)
        return
    }
    Column(Modifier.fillMaxWidth()) {
        parts.forEach { seg ->
            when (seg) {
                is MdTables.Seg.Prose -> LaidText(seg.text, color, markwon, settings, raw, maxWidthDp, depth, onLongPress)
                is MdTables.Seg.Grid -> TableBlock(seg.table, settings, markwon, color, latex = true, onLongPress = onLongPress)
            }
        }
    }
}

@Composable
private fun LaidText(
    text: String,
    color: Int,
    markwon: Markwon,
    settings: SettingsStore,
    raw: String,
    maxWidthDp: androidx.compose.ui.unit.Dp,
    depth: Int = 0,
    onLongPress: (() -> Unit)? = null,
) {
    val c = LocalWrist.current
    val ctx = LocalContext.current
    val density = LocalDensity.current
    if (isPlainTextFastPath(text)) {
        PlainComposeText(text, color, settings)
        return
    }
    val availPx = with(density) { maxWidthDp.toPx() }.toInt().coerceAtLeast(1)
    val inlineMaxPx = (availPx * 92 / 100).coerceAtLeast(1)
    val inlineTextPx = with(density) { 14.sp.toPx() }
    val layoutKey = remember(text, color, inlineTextPx, inlineMaxPx) {
        RichText.layoutKey(text, color, inlineTextPx, inlineMaxPx)
    }
    val cached = remember(layoutKey) { RichText.cachedLayout(layoutKey) }
    val layoutState by produceState(initialValue = cached, key1 = layoutKey) {
        if (value == null) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                RichText.computeLayout(ctx, text, color, inlineTextPx, inlineMaxPx)
            }
        }
    }
    val ready = layoutState
    if (ready == null) {
        if (text.isNotBlank()) PlainComposeText(text, color, settings)
        return
    }
    val (blocks, pending) = ready
    if (blocks.isEmpty() && pending.isEmpty()) {
        if (text.isNotBlank()) PlainComposeText(text, color, settings)
        return
    }
    Column(Modifier.fillMaxWidth()) {
        blocks.forEach { block ->
            when (block) {
                is RichDoc.RenderBlock.Paragraph -> RichParagraphBlock(block, color, markwon, settings, raw, inlineTextPx, onLongPress)
                is RichDoc.RenderBlock.WideMath -> MathBlock(block.body, color)
                is RichDoc.RenderBlock.Box -> RichBoxBlock(block.title, block.content, color, markwon, settings, (maxWidthDp - 18.dp).coerceAtLeast(80.dp), depth, onLongPress)
                is RichDoc.RenderBlock.Code -> CodeScrollBlock(block, color, settings)
                is RichDoc.RenderBlock.Diagram -> DiagramBlock(block.kind, block.source, color, settings)
            }
        }
        if (pending.isNotEmpty()) {
            PlainComposeText(pending, color, settings)
        }
    }
}

@Composable
private fun RichBoxBlock(
    title: String,
    content: String,
    color: Int,
    markwon: Markwon,
    settings: SettingsStore,
    innerWidthDp: androidx.compose.ui.unit.Dp,
    depth: Int,
    onLongPress: (() -> Unit)? = null,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .border(1.dp, Color(color).copy(alpha = 0.55f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        if (title.isNotBlank()) {
            Text(
                title,
                color = Color(color),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 3.dp),
            )
        }
        if (depth < 2) {
            DocumentBody(content, color, markwon, settings, content, innerWidthDp, depth = depth + 1, onLongPress = onLongPress)
        } else {
            MdBlock(content, color, markwon, settings, content, onLongPress)
        }
    }
}

@Composable
private fun MdPieces(
    text: String,
    color: Int,
    markwon: Markwon,
    settings: SettingsStore,
    raw: String,
    onLongPress: (() -> Unit)? = null,
) {
    val parts = remember(text) { MdTables.split(text) }
    if (parts.isEmpty()) {
        MdBlock(text, color, markwon, settings, raw, onLongPress)
        return
    }
    parts.forEach { seg ->
        when (seg) {
            is MdTables.Seg.Prose -> MdBlock(seg.text, color, markwon, settings, raw, onLongPress)
            is MdTables.Seg.Grid -> TableBlock(seg.table, settings, markwon, color, onLongPress = onLongPress)
        }
    }
}

@Composable
private fun TableBlock(
    table: MdTables.Table,
    settings: SettingsStore,
    markwon: Markwon,
    color: Int,
    latex: Boolean = false,
    onLongPress: (() -> Unit)? = null,
) {
    val c = LocalWrist.current
    val cols = table.header.size
    val widths = remember(table) {
        (0 until cols).map { col ->
            val texts = listOf(table.header.getOrElse(col) { "" }) + table.rows.map { it.getOrElse(col) { "" } }
            (texts.maxOf { it.length }.coerceAtLeast(1) * 11).coerceIn(48, 220).dp
        }
    }
    val scrollState = rememberScrollState()
    Column(
        Modifier
            .fillMaxWidth()
            .horizontalPagerGate(scrollState)
            .horizontalScroll(scrollState)
            .padding(vertical = 4.dp),
    ) {
        TableRow(table.header, widths, c.border, markwon, settings, color, latex, header = true, onLongPress = onLongPress)
        table.rows.forEach { row ->
            TableRow(row, widths, c.border, markwon, settings, color, latex, header = false, onLongPress = onLongPress)
        }
    }
}

@Composable
private fun TableRow(
    cells: List<String>,
    widths: List<androidx.compose.ui.unit.Dp>,
    border: androidx.compose.ui.graphics.Color,
    markwon: Markwon,
    settings: SettingsStore,
    color: Int,
    latex: Boolean,
    header: Boolean,
    onLongPress: (() -> Unit)? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        cells.forEachIndexed { i, cell ->
            val cellW = widths.getOrElse(i) { 64.dp }
            Box(
                Modifier
                    .width(cellW)
                    .border(1.dp, border)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            ) {
                if (isPlainTextFastPath(cell)) {
                    Text(
                        text = cell,
                        color = Color(color),
                        fontSize = 13.sp,
                        lineHeight = 16.sp,
                        fontWeight = if (header) FontWeight.Bold else FontWeight.Normal,
                        fontFamily = chatFamily(settings.chatFont),
                    )
                } else if (latex) {
                    LaidText(cell, color, markwon, settings, cell, (cellW - 10.dp).coerceAtLeast(40.dp), onLongPress = onLongPress)
                } else {
                    MdBlock(cell, color, markwon, settings, cell, onLongPress)
                }
            }
        }
    }
}

@Composable
private fun RichParagraphBlock(
    paragraph: RichDoc.RenderBlock.Paragraph,
    color: Int,
    markwon: Markwon,
    settings: SettingsStore,
    raw: String,
    textPx: Float,
    onLongPress: (() -> Unit)? = null,
) {
    if (paragraph.inlineFormulas.isEmpty() && isPlainTextFastPath(paragraph.markdown)) {
        PlainComposeText(paragraph.markdown, color, settings)
        return
    }
    val ctx = LocalContext.current
    val pKey = remember(paragraph, color, textPx) { RichText.paragraphKey(paragraph, color, textPx) }
    val cached = remember(pKey) { RichText.cachedParagraph(pKey) }
    val spanned by produceState(initialValue = cached, key1 = pKey, key2 = markwon) {
        if (value == null) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                RichText.renderParagraph(ctx, markwon, paragraph, color, textPx)
            }
        }
    }
    val ready = spanned
    if (ready != null) {
        SpannedTextBlock(ready, color, settings, raw, onLongPress)
    } else {
        PlainComposeText(paragraph.markdown, color, settings)
    }
}

@Composable
private fun MdBlock(
    text: String,
    color: Int,
    markwon: Markwon,
    settings: SettingsStore,
    raw: String,
    onLongPress: (() -> Unit)? = null,
) {
    if (isPlainTextFastPath(text)) {
        PlainComposeText(text, color, settings)
        return
    }
    val spanned by produceState<CharSequence?>(initialValue = null, key1 = text, key2 = markwon) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            markwon.toMarkdown(text)
        }
    }
    val ready = spanned
    if (ready != null) {
        SpannedTextBlock(ready, color, settings, raw, onLongPress)
    } else {
        PlainComposeText(text, color, settings)
    }
}

@Composable
private fun SpannedTextBlock(
    spanned: CharSequence,
    color: Int,
    settings: SettingsStore,
    raw: String,
    onLongPress: (() -> Unit)? = null,
) {
    val currentLongPress by rememberUpdatedState(onLongPress)
    AndroidView(
        modifier = Modifier.fillMaxWidth(),
        factory = { ctx2 ->
            TextView(ctx2).apply {
                setTextColor(color)
                textSize = 14f
                setLineSpacing(2f, 1.08f)
                setHorizontallyScrolling(!settings.codeWrap)
                textAlignment = when (settings.textAlignMode) {
                    "center" -> android.view.View.TEXT_ALIGNMENT_CENTER
                    "right" -> android.view.View.TEXT_ALIGNMENT_VIEW_END
                    else -> android.view.View.TEXT_ALIGNMENT_VIEW_START
                }
                if (settings.textRtl && !io.github.xhr666.wristchat.ui.chat.Latex.hasMath(raw)) {
                    textDirection = android.view.View.TEXT_DIRECTION_RTL
                    gravity = android.view.Gravity.END
                }
                typeface = chatTypeface(settings.chatFont)
            }
        },
        onReset = { tv ->
            tv.text = ""
            tv.tag = null
            tv.setOnLongClickListener(null)
        },
        update = { tv ->
            tv.setHorizontallyScrolling(!settings.codeWrap)
            tv.setTextColor(color)
            tv.typeface = chatTypeface(settings.chatFont)
            tv.textAlignment = when (settings.textAlignMode) {
                "center" -> android.view.View.TEXT_ALIGNMENT_CENTER
                "right" -> android.view.View.TEXT_ALIGNMENT_VIEW_END
                else -> android.view.View.TEXT_ALIGNMENT_VIEW_START
            }
            if (currentLongPress != null) {
                tv.isLongClickable = true
                tv.setOnLongClickListener {
                    currentLongPress?.invoke()
                    true
                }
            } else {
                tv.isLongClickable = false
                tv.setOnLongClickListener(null)
            }
            if (tv.tag !== spanned) {
                tv.tag = spanned
                tv.text = spanned
            }
        },
    )
}

@Composable
private fun DiagramBlock(kind: RichDoc.DiagramKind, source: String, color: Int, settings: SettingsStore) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val cached = remember(kind, source, color) { RichText.cachedDiagram(kind, source, color) }
    var failed by remember(kind, source, color) { mutableStateOf(false) }
    val bmp by produceState(initialValue = cached, key1 = kind, key2 = source, key3 = color) {
        if (value == null) {
            val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                RichText.diagramBitmap(ctx, kind, source, color)
            }
            if (res == null) failed = true else value = res
        }
    }
    val b = bmp
    if (b != null) {
        val scrollState = rememberScrollState()
        Box(
            Modifier
                .fillMaxWidth()
                .horizontalPagerGate(scrollState)
                .horizontalScroll(scrollState)
                .padding(vertical = 3.dp),
        ) {
            Image(
                bitmap = b.asImageBitmap(),
                contentDescription = kind.name,
                modifier = Modifier.size(with(density) { b.width.toDp() }, with(density) { b.height.toDp() }),
            )
        }
    } else if (failed && kind != RichDoc.DiagramKind.PYTHON_PLOT) {
        CodeScrollBlock(
            RichDoc.RenderBlock.Code(kind.name.lowercase(), source, isAsciiArt = true),
            color,
            settings,
        )
    }
}

@Composable
private fun CodeScrollBlock(block: RichDoc.RenderBlock.Code, color: Int, settings: SettingsStore) {
    val c = LocalWrist.current
    val ctx = LocalContext.current
    val wrap = !block.isAsciiArt && settings.codeWrap
    val scrollState = rememberScrollState()
    var copied by remember(block.content) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(1800)
            copied = false
        }
    }
    val headerTitle = remember(block.lang, block.isAsciiArt) {
        io.github.xhr666.wristchat.data.CodeBlockHeader.title(block.lang, block.isAsciiArt)
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .background(c.bg.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
            .border(1.dp, c.border, RoundedCornerShape(8.dp))
            .padding(horizontal = 7.dp, vertical = 5.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                headerTitle,
                color = c.hint,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                if (copied) "已复制" else "复制",
                color = if (copied) c.accent else c.text,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (copied) c.accent.copy(alpha = 0.18f) else c.surface)
                    .border(
                        1.dp,
                        if (copied) c.accent.copy(alpha = 0.55f) else c.border,
                        RoundedCornerShape(6.dp),
                    )
                    .clickable {
                        val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                            as? android.content.ClipboardManager
                        cm?.setPrimaryClip(android.content.ClipData.newPlainText("code", block.content))
                        copied = true
                        android.widget.Toast.makeText(ctx, "已复制代码", android.widget.Toast.LENGTH_SHORT).show()
                    }
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border.copy(alpha = 0.6f)))
        Spacer(Modifier.height(4.dp))
        val textMod = if (wrap) {
            Modifier.fillMaxWidth()
        } else {
            Modifier
                .fillMaxWidth()
                .horizontalPagerGate(scrollState)
                .horizontalScroll(scrollState)
        }
        Box(textMod) {
            Text(
                text = block.content,
                color = Color(color),
                fontSize = if (block.isAsciiArt) 11.sp else 12.sp,
                lineHeight = if (block.isAsciiArt) 14.sp else 16.sp,
                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                softWrap = wrap,
            )
        }
    }
}

@Composable
private fun MathBlock(body: String, color: Int) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val textPx = with(density) { 15.sp.toPx() }
    val cached = remember(body, color, textPx) { RichText.cachedImage(body, color, textPx) }
    var failed by remember(body, color, textPx) { mutableStateOf(false) }
    val bmp by produceState(initialValue = cached, key1 = body, key2 = color, key3 = textPx) {
        if (value == null) {
            val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                RichText.image(ctx, body, color, textPx)
            }
            if (res == null) failed = true else value = res
        }
    }
    val b = bmp
    if (b == null) {
        if (failed) {
            val fallback = FormulaText.fallback(body)
            if (fallback.isNotEmpty()) Text(fallback, color = Color(color), fontSize = 14.sp, lineHeight = 18.sp)
        }
        return
    }
    val scrollState = rememberScrollState()
    Box(
        Modifier
            .fillMaxWidth()
            .horizontalPagerGate(scrollState)
            .horizontalScroll(scrollState)
            .padding(vertical = 2.dp),
    ) {
        Image(
            bitmap = b.asImageBitmap(),
            contentDescription = "公式",
            modifier = Modifier.size(with(density) { b.width.toDp() }, with(density) { b.height.toDp() }),
        )
    }
}

private fun Color.toArgbCompat(): Int = android.graphics.Color.argb(
    (alpha * 255).toInt(), (red * 255).toInt(), (green * 255).toInt(), (blue * 255).toInt())

/**
 * 全屏输入页:使用 View 体系的原生 EditText(AndroidView)。
 * 相比 Compose TextField，原生 EditText 在部分手表系统输入法上的删除同步与候选词联动更稳定。
 * 同时支持:实时保存草稿、系统剪贴板粘贴、图片附件。
 */
@Composable
fun FullscreenInputOverlay(vm: ChatViewModel, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val c = LocalWrist.current
    var attachNames by remember { mutableStateOf<List<String>>(emptyList()) }
    var attachThumb by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var visionAsk by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var edit by remember { mutableStateOf<android.widget.EditText?>(null) }
    SideEffect { PagerLock.locked = true }
    DisposableEffect(Unit) { onDispose { PagerLock.locked = false } }

    fun body(): String = edit?.text?.toString() ?: vm.draft.value.orEmpty()
    fun closeWithSave() { vm.setDraft(body()); vm.saveDraftNow(); onClose() }

    // 图片:优先用内置相册(集成在软件里,不调用系统选择器)
    var galleryOpen by remember { mutableStateOf(false) }

    if (galleryOpen) {
        GalleryScreen(
            onPickMany = { picked ->
                galleryOpen = false
                scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    val sid = vm.currentSessionId() ?: "s"
                    val added = picked.mapNotNull { item ->
                        if (item.file != null) io.github.xhr666.wristchat.data.Attachments.importFromFile(ctx, item.file, sid)
                        else item.uri?.let { io.github.xhr666.wristchat.data.Attachments.importFromUri(ctx, it, sid) }
                    }
                    val thumb = added.firstOrNull()?.let { io.github.xhr666.wristchat.data.Attachments.loadThumb(ctx, it) }
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        if (added.isEmpty()) hint = "图片读取失败"
                        else { attachNames = attachNames + added; attachThumb = thumb }
                    }
                }
            },
            onBack = { galleryOpen = false },
        )
        return
    }

    fun launchGallery() {
        if (!vm.providerIsDeepSeek()) { hint = "图片仅 DeepSeek 支持(需 deepseek-flash)"; return }
        if (!vm.modelSupportsVision()) { visionAsk = true; return }
        hint = null
        galleryOpen = true
    }

    // 用独立 Dialog 窗口承载:键盘弹出不会把按钮挤出屏幕,也不受 Pager 影响(不会划出空白页)
    androidx.compose.ui.window.Dialog(
        onDismissRequest = { closeWithSave() },
        properties = androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
        ),
    ) {
    val dialogView = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(dialogView) {
        (dialogView.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.apply {
            setWindowAnimations(0)
            setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            setDimAmount(0.75f)
            addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT)
        }
        onDispose { }
    }
    Box(Modifier.fillMaxSize().background(c.bg)) {
    // 底层:吃掉落在空白处的触摸,避免手势穿透到下层页面(否则会闪出空白页的黑块)。
    // 必须放在内容"下面",否则会挡住工具栏按钮与输入框。
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { } },
    )
    // 圆屏:工具栏下移并按其垂直中心位置算出左右内缩,否则贴角的按钮会落在圆外(看不到)
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
    val w = maxWidth
    val h = maxHeight
    val topPad = 32.dp
    val barH = 46.dp
    val barInset = roundInset(w, h, topPad + barH / 2)
    // 第一行「在此输入」贴在工具栏下面,按这一行的高度算圆边,不要再叠一层 18dp。
    // 以前两层内边距把整段输入区往右推,第一字却还是被圆边切掉。
    val editorInset = roundInset(w, h, topPad + barH + 12.dp) + 14.dp
    val slack = io.github.xhr666.wristchat.ui.common.RoundInsets.bottomSlack(
        minOf(w.value, h.value), h.value - 6f,
    )
    Column(
        Modifier
            .fillMaxSize()
            .padding(top = topPad, bottom = 6.dp),
    ) {
        // 工具栏固定高度:键盘再高也先保证返回/发送/粘贴/图片这几个键在屏幕上
        Row(
            Modifier
                .fillMaxWidth()
                .height(barH)
                .padding(horizontal = barInset + 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SmallIconAction(Icons.Filled.KeyboardArrowLeft, "返回") { closeWithSave() }
            Spacer(Modifier.weight(1f))
            SmallPillAction("粘贴") {
                val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                val txt = cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
                if (txt.isBlank()) { hint = "剪贴板是空的" } else {
                    val e = edit
                    if (e != null) {
                        val s0 = e.selectionStart.coerceAtLeast(0)
                        e.text.replace(s0, e.selectionEnd.coerceAtLeast(s0), txt)
                        e.setSelection((s0 + txt.length).coerceAtMost(e.text.length))
                    }
                    hint = null
                }
            }
            SmallPillAction("图片", accent = attachNames.isNotEmpty()) { launchGallery() }
            SmallIconAction(Icons.Filled.Send, "发送", accentSolid = true) {
                val t = body()
                vm.setDraft(t)
                val accepted = vm.send(t, attachNames)
                if (accepted) vm.clearDraft()
                else vm.saveDraftNow()
                onClose()
            }
        }
        attachThumb?.let { bmp ->
            Row(Modifier.fillMaxWidth().height(34.dp).padding(horizontal = editorInset), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.Image(
                    bitmap = bmp.asImageBitmap(), contentDescription = null,
                    modifier = Modifier.size(32.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp)),
                )
                Text("已选 ${attachNames.size} 张图片", color = c.hint, fontSize = 11.sp,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 6.dp))
                SmallPillAction("OCR", accent = true) {
                    val t = vm.settings.promptOcr
                    vm.setDraft(t)
                    vm.send(t, attachNames, modelOverride = vm.settings.modelOcr)
                    vm.clearDraft()
                    onClose()
                }
                Spacer(Modifier.width(4.dp))
                SmallIconAction(Icons.Filled.Close, "移除图片") { attachNames = emptyList(); attachThumb = null }
            }
        }
        hint?.let { Text(it, color = c.danger, fontSize = 11.sp, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().padding(horizontal = editorInset)) }
        AndroidView(
            modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = editorInset),
            factory = { cx ->
                android.widget.EditText(cx).apply {
                    layoutParams = android.view.ViewGroup.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                    inputType = android.text.InputType.TYPE_CLASS_TEXT or
                        android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                        android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                    imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI or
                        android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN or
                        android.view.inputmethod.EditorInfo.IME_ACTION_NONE
                    setText(vm.draft.value.orEmpty())
                    setSelection(text.length)
                    textSize = 16f
                    setTextColor(c.text.toArgbCompat())
                    setHintTextColor(c.hint.toArgbCompat())
                    hint = "在此输入…"
                    gravity = android.view.Gravity.TOP or android.view.Gravity.START
                    background = null
                    val d = cx.resources.displayMetrics.density
                    val top = (14 * d).toInt()
                    val want = (slack * d).toInt().coerceAtLeast((28 * d).toInt())
                    val fit = {
                        val line = lineHeight.coerceAtLeast((22 * d).toInt())
                        val bottom = io.github.xhr666.wristchat.ui.common.RoundInsets.editorBottomPad(height, top, want, line)
                        if (paddingTop != top || paddingBottom != bottom) setPadding(0, top, 0, bottom)
                    }
                    fit()
                    addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fit() }
                    addTextChangedListener(object : android.text.TextWatcher {
                        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
                        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
                        override fun afterTextChanged(s: android.text.Editable?) { vm.setDraft(s?.toString().orEmpty()) }
                    })
                    edit = this
                    requestFocus()
                }
            },
        )
    }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(200)
        edit?.requestFocus()
        val imm = ctx.getSystemService(android.content.Context.INPUT_METHOD_SERVICE)
            as android.view.inputmethod.InputMethodManager
        imm.showSoftInput(edit, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
    }


    }
    if (visionAsk) {
        WConfirm("需要视觉模型", "图片需要 deepseek-flash(旧名 v4-flash / vision-exp 会自动路由)。\n切换当前对话模型?",
            okText = "切换", onOk = {
                vm.switchToVisionModel()
                visionAsk = false
                galleryOpen = true
            }, onCancel = { visionAsk = false })
    }
}
}
}
