package io.github.xhr666.wristchat.ui.screens

import android.widget.TextView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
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
    val currentPage = LocalCurrentPage.current
    val c = LocalWrist.current

    val frame by vm.frame.observeAsState(0)
    val streamingTs by vm.streamingTs.observeAsState(0L)
    val liveContent by vm.liveContent.observeAsState("")
    val liveReason by vm.liveReason.observeAsState("")
    val liveTool by vm.liveTool.observeAsState("")
    val thinkStart by vm.thinkStartMs.observeAsState(0L)
    val messages = remember(frame, session) { session?.messages?.toList() ?: emptyList() }
    // Markwon 全屏共享一份,避免每条消息各自初始化插件链(内存/耗时)
    val screenCtx = LocalContext.current
    val markwon = remember { Markwon.create(screenCtx) }
    // 列表倒序:第 0 项就是最后一条,打开时已经在底部,不会从顶上滚下来。
    val sessionId = session?.id
    val listState = remember(sessionId) { androidx.compose.foundation.lazy.LazyListState(0, 0) }
    var stickToEnd by remember(sessionId) { mutableStateOf(true) }
    // 跟底的那一下自己也会改滚动位置。这段时间不能当成用户往上翻。
    var following by remember(sessionId) { mutableStateOf(false) }
    fun atBottom() = listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset <= 8
    LaunchedEffect(sessionId, listState) {
        androidx.compose.runtime.snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset to listState.isScrollInProgress
        }.collect {
            if (following) return@collect
            // 还停在最后一条、但已经往上翻进这条消息里面时,下标仍是 0。
            // 只看下标的话,流式输出会继续把画面拽回底部。
            if (!atBottom()) stickToEnd = false
            else if (!listState.isScrollInProgress) stickToEnd = true
        }
    }
    LaunchedEffect(sessionId, currentPage) {
        if (currentPage != 1) return@LaunchedEffect
        kotlinx.coroutines.delay(3000)
        while (true) {
            vm.catchUpFromDisk()
            kotlinx.coroutines.delay(3000)
        }
    }
    val tailMark = messages.lastOrNull()?.let { it.content.length + it.reasoning.length } ?: 0
    LaunchedEffect(sessionId, tailMark, settings.autoScroll, stickToEnd) {
        if (!settings.autoScroll || !stickToEnd || messages.isEmpty() || !atBottom()) return@LaunchedEffect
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
            SmallAction("ⓘ") { showDetails = true }
            SmallAction("⌨") { quickPanel = !quickPanel }
            SmallAction("⟳") { newSessionAsk = true }
        },
    ) {
        Column(Modifier.fillMaxSize().padding(bottom = 10.dp)) {
            if (quickPanel) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(c.surface)
                        .border(1.dp, c.border)
                        // 限高 + 可滚动:快捷输入再多也不会占满屏幕
                        .heightIn(max = 150.dp)
                        .verticalScroll(androidx.compose.foundation.rememberScrollState())
                        .padding(vertical = 4.dp),
                ) {
                    quickInputs.forEachIndexed { i, q ->
                        if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
                        Text(q, color = c.text, fontSize = 13.sp, maxLines = 1,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { vm.useQuickInput(q); quickPanel = false }
                                .padding(horizontal = 14.dp, vertical = 9.dp))
                    }
                    if (quickInputs.isEmpty()) Text("暂无快捷输入(设置里添加)", color = c.hint, fontSize = 12.sp, modifier = Modifier.padding(14.dp))
                }
            }
            LazyColumn(
                state = listState,
                reverseLayout = true,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = LocalRoundBottom.current),
            ) {
                itemsIndexed(messages.asReversed(), key = { _, m -> "${m.role}-${m.ts}" }) { _, m ->
                    MessageItem(
                        m, markwon, settings, listState,
                        streaming = m.ts == streamingTs && streamingTs != 0L,
                        thinkStartMs = thinkStart,
                        liveContent = if (m.ts == streamingTs && streamingTs != 0L) liveContent else null,
                        liveReason = if (m.ts == streamingTs && streamingTs != 0L) liveReason else null,
                        liveTool = if (m.ts == streamingTs && streamingTs != 0L) liveTool else null,
                    )
                }
            }
            val sending by vm.sending.observeAsState(false)
            val tail = messages.lastOrNull()
            if (!sending && tail != null && tail.role == "assistant" && tail.incomplete) {
                Text("继续生成", color = c.accent, fontSize = 13.sp,
                    modifier = Modifier
                        .padding(start = 46.dp, bottom = 4.dp)
                        .clickable { vm.continueLast() })
            }
            val draft by vm.draft.observeAsState("")
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 46.dp, end = 46.dp, bottom = 8.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.surface)
                    .border(1.dp, c.border, RoundedCornerShape(12.dp))
                    .clickable { fullscreenInput = true }
                    .padding(horizontal = 12.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(draft.ifEmpty { "输入消息…" },
                    color = if (draft.isBlank()) c.hint else c.text,
                    fontSize = 14.sp, maxLines = 1, modifier = Modifier.weight(1f))
                Text("➤", color = c.accent, fontSize = 18.sp)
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
}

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
) {
    val c = LocalWrist.current
    val isUser = m.role == "user"
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        // 左右互换:开启后用户消息在左、智能体在右
        horizontalAlignment = if (isUser != settings.messageSwap) Alignment.End else Alignment.Start,
    ) {
        val reason = io.github.xhr666.wristchat.data.StreamText.show(m.reasoning, liveReason, streaming)
        val note = if (streaming && liveTool != null) liveTool else m.toolNote
        val body = io.github.xhr666.wristchat.data.StreamText.show(m.content, liveContent, streaming)
        if (!isUser && (reason.isNotBlank() || note.isNotBlank() || m.citations.isNotBlank())) {
            ThinkBlock(m.copy(reasoning = reason), streaming, thinkStartMs, listState, note, m.citations)
        }
        Box(
            Modifier
                .widthIn(max = if (isUser) 172.dp else 200.dp)
                .padding(top = 3.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (isUser) c.bubbleUser else c.bubbleAi)
                .padding(10.dp),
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
                    MsgContent(body, isUser, markwon, settings, streaming = streaming && !isUser)
                }
            }
        }
        if (!isUser) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (m.cost > 0 || (m.usage?.totalTokens ?: 0) > 0) {
                    Text("tokens:${m.usage?.totalTokens ?: 0} · ¥%.4f".format(m.cost), color = c.hint, fontSize = 9.sp)
                }
                val ctx = LocalContext.current
                Text("  复制", color = c.accent, fontSize = 10.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                                as android.content.ClipboardManager
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("reply", m.content))
                            android.widget.Toast.makeText(ctx, "已复制", android.widget.Toast.LENGTH_SHORT).show()
                        }
                        .padding(horizontal = 4.dp, vertical = 2.dp))
            }
        }
        if (settings.showMessageTime) {
            val stamp = MessageStamp.text(m.ts)
            if (stamp.isNotEmpty()) Text(stamp, color = c.hint, fontSize = 10.sp, fontFamily = chatFamily(settings.chatFont))
        }
    }
}

@Composable
private fun ThinkBlock(
    m: io.github.xhr666.wristchat.data.ChatMessage,
    streaming: Boolean,
    thinkStartMs: Long,
    listState: androidx.compose.foundation.lazy.LazyListState,
    toolNote: String,
    citations: String,
) {
    val c = LocalWrist.current
    var open by remember(m.ts) { mutableStateOf(false) }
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
    val scope = rememberCoroutineScope()
    var headerY by remember { mutableFloatStateOf(Float.NaN) }
    val gate = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && scroll.value < scroll.maxValue - 8) follow = false
                // 思考框到顶或到底后,剩下的滑动交给整页。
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
    Column(Modifier.fillMaxWidth().padding(bottom = 2.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .onGloballyPositioned { headerY = it.positionInRoot().y }
                .clickable {
                    if (streaming) {
                        wide = !wide
                        if (wide) follow = true
                    } else {
                        val y0 = headerY
                        open = !open
                        scope.launch {
                            var moved = false
                            repeat(4) {
                                androidx.compose.runtime.withFrameNanos { }
                                val dy = ScrollAnchor.correction(ScrollAnchor.hold(y0, headerY), reverse = true)
                                if (dy == 0f) {
                                    if (moved) return@launch
                                } else {
                                    moved = true
                                    listState.scroll { scrollBy(dy) }
                                }
                            }
                        }
                    }
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (streaming) ThinkLabel.streaming(seconds) else ThinkLabel.done(seconds),
                color = c.hint, fontSize = 11.sp, modifier = Modifier.weight(1f, fill = false),
            )
            Text(
                if (streaming) "↕" else if (open) "▾" else "▸",
                color = c.accent, fontSize = 14.sp,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        if (streaming || open) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
            Box(
                Modifier
                    .fillMaxWidth()
                    .then(if (streaming) Modifier.height(if (wide) 200.dp else 72.dp) else Modifier.heightIn(max = 160.dp))
                    .nestedScroll(gate)
                    .verticalScroll(scroll),
            ) {
                val segs = io.github.xhr666.wristchat.data.ThinkText.pieces(m.reasoning, toolNote, citations)
                Column(Modifier.padding(vertical = 4.dp)) {
                    if (segs.isEmpty()) {
                        Text(m.reasoning, color = c.hint, fontSize = 12.sp, lineHeight = 16.sp)
                    } else {
                        segs.forEach { seg ->
                            Text(
                                seg.text,
                                color = if (seg.tool) c.accent else c.hint,
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                modifier = Modifier.padding(vertical = 1.dp),
                            )
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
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
fun MsgContent(text: String, isUser: Boolean, markwon: Markwon, settings: SettingsStore, streaming: Boolean = false) {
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
    if (!settings.latexEnabled) {
        MdPieces(shown, color, markwon, settings, text)
        return
    }
    DocumentBody(shown, color, markwon, settings, text)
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
private fun DocumentBody(text: String, color: Int, markwon: Markwon, settings: SettingsStore, raw: String, depth: Int = 0) {
    val parts = remember(text) { MdTables.split(text) }
    if (parts.isEmpty()) {
        LaidText(text, color, markwon, settings, raw, depth)
        return
    }
    Column(Modifier.fillMaxWidth()) {
        parts.forEach { seg ->
            when (seg) {
                is MdTables.Seg.Prose -> LaidText(seg.text, color, markwon, settings, raw, depth)
                is MdTables.Seg.Grid -> TableBlock(seg.table, settings, markwon, color, latex = true)
            }
        }
    }
}

@Composable
private fun LaidText(text: String, color: Int, markwon: Markwon, settings: SettingsStore, raw: String, depth: Int = 0) {
    val c = LocalWrist.current
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val doc = remember(text) { RichDoc.parse(text, streaming = false) }
    if (doc.nodes.isEmpty() && doc.pending.isEmpty()) {
        if (text.isNotBlank()) Text(text, color = c.text, fontSize = 14.sp, lineHeight = 18.sp, fontFamily = chatFamily(settings.chatFont))
        return
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val availPx = with(density) { maxWidth.toPx() }.toInt().coerceAtLeast(1)
        val inlineMaxPx = (availPx * 92 / 100).coerceAtLeast(1)
        val inlineTextPx = with(density) { 14.sp.toPx() }
        val blocks = remember(doc, color, inlineTextPx, inlineMaxPx) {
            RichDoc.layoutForWidth(doc.nodes, inlineMaxPx) { body ->
                RichText.image(ctx, body, color, inlineTextPx)?.width
            }
        }
        Column(Modifier.fillMaxWidth()) {
            blocks.forEach { block ->
                when (block) {
                    is RichDoc.RenderBlock.Paragraph -> RichParagraphBlock(block, color, markwon, settings, raw, inlineTextPx)
                    is RichDoc.RenderBlock.WideMath -> MathBlock(block.body, color)
                    is RichDoc.RenderBlock.Box -> RichBoxBlock(block.title, block.content, color, markwon, settings, depth)
                }
            }
            if (doc.pending.isNotEmpty()) {
                Text(doc.pending, color = c.text, fontSize = 14.sp, lineHeight = 18.sp, fontFamily = chatFamily(settings.chatFont))
            }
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
    depth: Int,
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
            DocumentBody(content, color, markwon, settings, content, depth = depth + 1)
        } else {
            MdBlock(content, color, markwon, settings, content)
        }
    }
}

@Composable
private fun MdPieces(text: String, color: Int, markwon: Markwon, settings: SettingsStore, raw: String) {
    val parts = remember(text) { MdTables.split(text) }
    if (parts.isEmpty()) {
        MdBlock(text, color, markwon, settings, raw)
        return
    }
    parts.forEach { seg ->
        when (seg) {
            is MdTables.Seg.Prose -> MdBlock(seg.text, color, markwon, settings, raw)
            is MdTables.Seg.Grid -> TableBlock(seg.table, settings, markwon, color)
        }
    }
}

@Composable
private fun TableBlock(table: MdTables.Table, settings: SettingsStore, markwon: Markwon, color: Int, latex: Boolean = false) {
    val c = LocalWrist.current
    val cols = table.header.size
    val widths = (0 until cols).map { col ->
        val texts = listOf(table.header.getOrElse(col) { "" }) + table.rows.map { it.getOrElse(col) { "" } }
        (texts.maxOf { it.length }.coerceAtLeast(1) * 11).coerceIn(48, 220).dp
    }
    val scrollState = rememberScrollState()
    Column(
        Modifier
            .fillMaxWidth()
            .horizontalPagerGate(scrollState)
            .horizontalScroll(scrollState)
            .padding(vertical = 4.dp),
    ) {
        TableRow(table.header, widths, c.border, markwon, settings, color, latex)
        table.rows.forEach { row ->
            TableRow(row, widths, c.border, markwon, settings, color, latex)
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
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        cells.forEachIndexed { i, cell ->
            Box(
                Modifier
                    .width(widths.getOrElse(i) { 64.dp })
                    .border(1.dp, border)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            ) {
                if (latex) LaidText(cell, color, markwon, settings, cell)
                else MdBlock(cell, color, markwon, settings, cell)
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
) {
    val ctx = LocalContext.current
    val spanned = remember(paragraph, color, textPx, markwon) {
        RichText.renderParagraph(ctx, markwon, paragraph, color, textPx)
    }
    SpannedTextBlock(spanned, color, settings, raw)
}

@Composable
private fun MdBlock(text: String, color: Int, markwon: Markwon, settings: SettingsStore, raw: String) {
    val spanned = remember(text, markwon) { markwon.toMarkdown(text) }
    SpannedTextBlock(spanned, color, settings, raw)
}

@Composable
private fun SpannedTextBlock(spanned: CharSequence, color: Int, settings: SettingsStore, raw: String) {
    AndroidView(
        modifier = Modifier.fillMaxWidth(),
        factory = { ctx2 ->
            TextView(ctx2).apply {
                setTextColor(color)
                textSize = 14f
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
        update = { tv ->
            tv.setHorizontallyScrolling(!settings.codeWrap)
            tv.setTextColor(color)
            tv.typeface = chatTypeface(settings.chatFont)
            tv.textAlignment = when (settings.textAlignMode) {
                "center" -> android.view.View.TEXT_ALIGNMENT_CENTER
                "right" -> android.view.View.TEXT_ALIGNMENT_VIEW_END
                else -> android.view.View.TEXT_ALIGNMENT_VIEW_START
            }
            if (tv.tag !== spanned) {
                tv.tag = spanned
                tv.text = spanned
            }
        },
    )
}

@Composable
private fun MathBlock(body: String, color: Int) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val textPx = with(density) { 15.sp.toPx() }
    val bmp = remember(body, color, textPx) { RichText.image(ctx, body, color, textPx) }
    if (bmp == null) {
        val fallback = FormulaText.fallback(body)
        if (fallback.isNotEmpty()) Text(fallback, color = Color(color), fontSize = 14.sp, lineHeight = 18.sp)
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
            bitmap = bmp.asImageBitmap(),
            contentDescription = "公式",
            modifier = Modifier.size(with(density) { bmp.width.toDp() }, with(density) { bmp.height.toDp() }),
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
        ) {
            SmallAction("‹") { closeWithSave() }
            Text(if (attachNames.isNotEmpty()) "发送图片" else "输入消息", color = c.text, fontSize = 14.sp,
                modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            SmallAction("📋") {
                // 粘贴:读系统剪贴板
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
            SmallAction("🖼") { launchGallery() }
            SmallAction("➤") {
                val t = body()
                vm.setDraft(t)
                // send() 成功时内部会清草稿;失败(空内容/上一条还在发)时保留草稿,不能丢字
                val accepted = vm.send(t, attachNames)
                if (accepted) vm.clearDraft()
                else vm.saveDraftNow()
                onClose()
            }
        }
        attachThumb?.let { bmp ->
            Row(Modifier.fillMaxWidth().height(30.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.Image(
                    bitmap = bmp.asImageBitmap(), contentDescription = null,
                    modifier = Modifier.size(38.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp)),
                )
                // 多张只显示数量,不堆叠
                Text("已选 ${attachNames.size} 张图片", color = c.hint, fontSize = 11.sp,
                    modifier = Modifier.weight(1f).padding(horizontal = 6.dp))
                Text("OCR", color = c.accent, fontSize = 12.sp,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable {
                        val t = vm.settings.promptOcr
                        vm.setDraft(t)
                        vm.send(t, attachNames, modelOverride = vm.settings.modelOcr)
                        vm.clearDraft()
                        onClose()
                    }.padding(horizontal = 6.dp, vertical = 2.dp))
                SmallAction("✕") { attachNames = emptyList(); attachThumb = null }
            }
        }
        hint?.let { Text(it, color = Color(0xFFFFB4A9), fontSize = 11.sp, maxLines = 1) }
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
