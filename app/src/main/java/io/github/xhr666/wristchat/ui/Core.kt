package io.github.xhr666.wristchat.ui

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.wear.compose.foundation.CurvedLayout
import androidx.wear.compose.material.curvedText
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.abs
import kotlin.math.sqrt

data class WristColors(
    val bg: Color,
    val surface: Color,
    val text: Color,
    val hint: Color,
    val accent: Color,
    val bubbleUser: Color,
    val bubbleAi: Color,
    val border: Color,
    val surfaceAlt: Color,
    val danger: Color,
    val warning: Color,
    val warningBg: Color,
    val success: Color,
)
val Light = WristColors(
    bg = Color(0xFFF4F6F9),
    surface = Color.White,
    text = Color(0xFF101418),
    hint = Color(0xFF5A636E),
    accent = Color(0xFF2563EB),
    bubbleUser = Color(0xFFD6E6FF),
    bubbleAi = Color.White,
    border = Color(0xFFDDE2E8),
    surfaceAlt = Color(0xFFE9EEF5),
    danger = Color(0xFFC62828),
    warning = Color(0xFF8A4B00),
    warningBg = Color(0xFFFFF4E0),
    success = Color(0xFF117A53),
)
val Dark = WristColors(
    bg = Color(0xFF0F1419),
    surface = Color(0xFF1A222A),
    text = Color(0xFFEAF0F6),
    hint = Color(0xFF8D99A6),
    accent = Color(0xFF58A6FF),
    bubbleUser = Color(0xFF1C3A5E),
    bubbleAi = Color(0xFF1A222A),
    border = Color(0xFF2B3540),
    surfaceAlt = Color(0xFF232E38),
    danger = Color(0xFFFF7B72),
    warning = Color(0xFFFFCA6C),
    warningBg = Color(0xFF332610),
    success = Color(0xFF3FD98E),
)
val Amoled = WristColors(
    bg = Color.Black,
    surface = Color(0xFF12181D),
    text = Color(0xFFEDF2F7),
    hint = Color(0xFF8B97A4),
    accent = Color(0xFF58A6FF),
    bubbleUser = Color(0xFF143254),
    bubbleAi = Color(0xFF12181D),
    border = Color(0xFF222B34),
    surfaceAlt = Color(0xFF1B232B),
    danger = Color(0xFFFF7B72),
    warning = Color(0xFFFFCA6C),
    warningBg = Color(0xFF2B1F0C),
    success = Color(0xFF3FD98E),
)
val LocalWrist = staticCompositionLocalOf { Amoled }

/** 全屏覆盖层(分类/同步/输入)或内部横向滚动容器激活时锁定横向翻页 */
object PagerLock {
    var locked by mutableStateOf(false)
    var horizontalLockCount by mutableIntStateOf(0)
        private set
    val isLocked: Boolean get() = locked || horizontalLockCount > 0

    fun acquireHorizontal() {
        horizontalLockCount++
    }

    fun releaseHorizontal() {
        if (horizontalLockCount > 0) horizontalLockCount--
    }
}

object RotaryBus {
    // 累积式:表冠快速旋转时事件非常密集,原实现用 SharedFlow 缓冲(16)溢出即丢事件,
    // 于是"转得快反而走得慢"。改为累加 + 每帧消费一次,快转不丢步。
    private val acc = java.util.concurrent.atomic.AtomicInteger(0)
    private const val LIMIT = 3000
    @Volatile private var lastEventAt = 0L
    fun emit(delta: Int) {
        val v = acc.addAndGet(delta)
        if (v > LIMIT) acc.set(LIMIT) else if (v < -LIMIT) acc.set(-LIMIT)
        lastEventAt = System.currentTimeMillis()
        signals.tryEmit(Unit)
    }
    fun drain(): Int = acc.getAndSet(0)

    /** 事件信号(conflated):有转动才唤醒列表,平时不出帧、不耗电 */
    val signals = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /**
     * 回到前台或窗口重新拿到焦点时加一。
     * 列表的收集协程如果在后台被取消、或卡在一次滚动里,不会自己重订。
     * 这个数变了,当前页的表冠监听会重新接上。
     */
    var generation by mutableStateOf(0)
        private set

    fun resume() { generation++ }
    /** 表冠是否已停手(用于触发惯性滑行) */
    fun idle(ms: Long = 110): Boolean = System.currentTimeMillis() - lastEventAt > ms
}

@Composable
fun RotaryScroll(scroll: androidx.compose.foundation.ScrollState, enabled: Boolean, sign: Int = 1) {
    val generation = RotaryBus.generation
    LaunchedEffect(enabled, sign, generation, scroll) {
        if (!enabled) return@LaunchedEffect
        suspend fun flushPending() {
            while (true) {
                val px = RotaryBus.drain().coerceIn(-1200, 1200) * sign
                if (px == 0) break
                runCatching { scroll.scroll { scrollBy(px.toFloat()) } }
            }
        }
        flushPending()
        RotaryBus.signals.collect { flushPending() }
    }
}

@Composable
fun RotaryList(listState: LazyListState, enabled: Boolean, sign: Int = 1) {
    val generation = RotaryBus.generation
    LaunchedEffect(enabled, sign, generation, listState) {
        if (!enabled) return@LaunchedEffect
        suspend fun flushPending() {
            while (true) {
                val px = RotaryBus.drain().coerceIn(-1200, 1200) * sign
                if (px == 0) break
                // 优先走串行 scroll { scrollBy } 保证尾步可靠滑到底且不被惯性吞步；失败回退 dispatchRawDelta。
                val moved = runCatching { listState.scroll { scrollBy(px.toFloat()) } }
                if (moved.isFailure) {
                    runCatching { listState.dispatchRawDelta(px.toFloat()) }
                }
            }
        }
        flushPending()
        RotaryBus.signals.collect { flushPending() }
    }
}

/** 列表卡片缩放/透明度更新阈值：仅纵坐标变化超过步进阈值时才回写状态，避免横向翻页每帧无效重组。 */
object CenterFocusMath {
    const val SCALE_EPS = 0.002f
    const val ALPHA_EPS = 0.004f
    const val POS_EPS = 1.5f

    fun movedVertically(prevY: Float, nextY: Float): Boolean =
        prevY.isNaN() || abs(nextY - prevY) > POS_EPS

    fun compute(
        centerY: Float,
        screenHeightPx: Float,
        maxShrink: Float = 0.14f,
        maxDim: Float = 0.45f,
    ): Pair<Float, Float> {
        val half = (screenHeightPx / 2f).coerceAtLeast(1f)
        val d = (abs(centerY - half) / half).coerceIn(0f, 1f)
        return (1f - maxShrink * d) to (1f - maxDim * d)
    }

    fun shouldUpdate(prevScale: Float, prevAlpha: Float, nextScale: Float, nextAlpha: Float): Boolean =
        abs(nextScale - prevScale) > SCALE_EPS || abs(nextAlpha - prevAlpha) > ALPHA_EPS
}

/** 右滑返回方向判定：仅明确向右拖且水平分量显著大于垂直分量时才接管手势，防止左滑或斜向竖滑被吞。 */
object SwipeBackMath {
    fun shouldStart(dx: Float, dy: Float, touchSlop: Float): Boolean =
        dx > touchSlop && dx > abs(dy) * 1.35f
}

@Composable
fun Modifier.centerFocus(maxShrink: Float = 0.14f, maxDim: Float = 0.45f): Modifier {
    val scale = remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
    val alpha = remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
    val lastCy = remember { floatArrayOf(Float.NaN) }
    val density = LocalDensity.current
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
    val screenHpx = with(density) { cfg.screenHeightDp.dp.toPx() }
    return this
        .onGloballyPositioned { c ->
            val cy = c.positionInRoot().y + c.size.height / 2f
            if (!CenterFocusMath.movedVertically(lastCy[0], cy)) return@onGloballyPositioned
            lastCy[0] = cy
            val (ns, na) = CenterFocusMath.compute(cy, screenHpx, maxShrink, maxDim)
            if (CenterFocusMath.shouldUpdate(scale.floatValue, alpha.floatValue, ns, na)) {
                scale.floatValue = ns
                alpha.floatValue = na
            }
        }
        .graphicsLayer {
            scaleX = scale.floatValue
            scaleY = scale.floatValue
            this.alpha = alpha.floatValue
        }
}

/** 圆形屏底部安全内边距:列表最后一项用它做 contentPadding.bottom,防止被圆边切掉 */
val LocalRoundBottom = staticCompositionLocalOf { 26.dp }

/**
 * 列表首/末项居中留白(官方 ScalingLazyColumn 的 autoCentering 语义):
 * 滚到顶部时第一项正好在屏幕中间,滚到底部时最后一项也能停在中间。
 */
val LocalListCenterPad = staticCompositionLocalOf { 0.dp }

/** 列表末项居中留白:让最后一项也能停在屏幕中间(配合 LocalListCenterPad 使用) */
val LocalListBottomPad = staticCompositionLocalOf { 0.dp }

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ScreenScaffold(
    title: String,
    showTimeAlways: Boolean = false,
    showTimeAtTop: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    onHeaderSwipeBack: (() -> Unit)? = null,
    scrollIndicator: LazyListState? = null,
    scrollFromEnd: Boolean = false,
    content: @Composable () -> Unit,
) {
    val c = LocalWrist.current
    BoxWithConstraints(Modifier.fillMaxSize().background(c.bg)) {
        val w = maxWidth; val h = maxHeight
        val diameter = minOf(w.value, h.value)
        val bottomSafe = (h * 0.14f).coerceIn(28.dp, 38.dp)
        val showClock = showTimeAlways || showTimeAtTop
        val topPad = if (showClock) 28.dp else 18.dp
        val headerH = 36.dp
        val itemHalf = 36.dp
        val listTop = topPad + headerH
        val listCenterPad = ((h / 2) - listTop - itemHalf).coerceAtLeast(0.dp)
        // 末项（含多行卡片）要能完整滚入圆屏中段宽处，避免底部被圆弧挡住或差一点滑不到底
        val listBottomPad = (h * 0.48f).coerceAtLeast(96.dp)
        CompositionLocalProvider(
            LocalRoundBottom provides bottomSafe,
            LocalListCenterPad provides listCenterPad,
            LocalListBottomPad provides listBottomPad,
        ) {
        Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(top = topPad)) {
            val inset = io.github.xhr666.wristchat.ui.common.RoundInsets.headerInset(diameter, topPad.value, headerH.value).dp
            var swipeAcc by remember { mutableStateOf(0f) }
            var rowMod = Modifier.fillMaxWidth().height(headerH).padding(start = inset + 2.dp, end = inset + 2.dp)
            if (onHeaderSwipeBack != null) {
                // key 固定 Unit + rememberUpdatedState:onBack 换新实例不再重启手势检测
                val currentBack by rememberUpdatedState(onHeaderSwipeBack)
                rowMod = rowMod.pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { swipeAcc = 0f },
                        onHorizontalDrag = { _, amount -> swipeAcc += amount },
                        onDragEnd = { if (swipeAcc > 80f) currentBack(); swipeAcc = 0f }, // 右滑=返回
                        onDragCancel = { swipeAcc = 0f },
                    )
                }
            }
            Row(rowMod, verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
                actions()
            }
            content()
        }
        // 顶部弧形时间(官方 CurvedText:文字沿圆表上沿弧线排布)
        if (showClock) CurvedClock()
        // 右侧短弧,贴着表圈。几何在 SmallScrollIndicator。
        scrollIndicator?.let { st -> SmallScrollIndicator(st, scrollFromEnd) }
        }
        }
    }
}

/** 全局共享分钟对齐时钟：全应用仅保留一个定时协程，避免多页并行 5 秒轮询耗电。 */
object ClockTicker {
    var time by mutableStateOf(TextTime.now())
        private set

    fun msUntilNextMinute(nowMs: Long): Long {
        val rem = nowMs % 60_000L
        return if (rem == 0L) 60_000L else 60_000L - rem
    }

    fun refresh() {
        time = TextTime.now()
    }
}

/** 顶部弧形时间:官方 wear CurvedLayout + CurvedText,沿圆表上沿排布 */
@OptIn(androidx.wear.compose.foundation.ExperimentalWearFoundationApi::class)
@Composable
private fun CurvedClock() {
    val c = LocalWrist.current
    val now = ClockTicker.time
    CurvedLayout(
        anchor = 270f,
        modifier = Modifier.fillMaxSize(),
    ) {
        curvedText(
            text = now,
            color = c.hint,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

/**
 * 右侧贴圆边短弧滚动条：圆头、轨道 44°。
 * 长度和位置按像素估算，单条超屏消息也能画出滑块。
 */
@Composable
private fun SmallScrollIndicator(state: LazyListState, fromEnd: Boolean) {
    val info = state.layoutInfo
    val can = state.canScrollForward || state.canScrollBackward
    // 滚到一半 canScroll 会抖一帧。已经显示过就保持，直到内容确实装得下。
    var show by remember(state) { mutableStateOf(false) }
    if (can) show = true
    else if (info.totalItemsCount <= info.visibleItemsInfo.size && state.firstVisibleItemScrollOffset == 0) show = false
    if (!show) return

    // 按条目稳定 key 缓存已测量高度，避免跨短/长消息边界及 contentPadding 重叠期发生滚动条跳动
    val sizeByKey = remember(state) { HashMap<Any, Int>() }
    val indexToKey = remember(state) { HashMap<Int, Any>() }
    var lastTotal by remember(state) { mutableIntStateOf(info.totalItemsCount) }
    var lastArc by remember(state) { mutableStateOf<Pair<Float, Float>?>(null) }

    if (info.totalItemsCount != lastTotal) {
        indexToKey.clear()
        lastTotal = info.totalItemsCount
    }
    val visible = info.visibleItemsInfo
    if (visible.isEmpty()) return
    for (vi in visible) {
        if (vi.size > 0) {
            sizeByKey[vi.key] = vi.size
            indexToKey[vi.index] = vi.key
        }
    }
    val knownSizes = HashMap<Int, Int>(indexToKey.size)
    for ((idx, key) in indexToKey) {
        sizeByKey[key]?.let { knownSizes[idx] = it }
    }

    val viewport = (info.viewportEndOffset - info.viewportStartOffset).coerceAtLeast(1)
    val rawArc = RimScroll.fromKnownSizes(
        firstIndex = state.firstVisibleItemIndex,
        firstOffset = state.firstVisibleItemScrollOffset,
        total = info.totalItemsCount,
        viewport = viewport,
        spacing = info.mainAxisItemSpacing,
        beforePad = info.beforeContentPadding,
        afterPad = info.afterContentPadding,
        knownSizes = knownSizes,
        fromEnd = fromEnd,
        canScrollBackward = state.canScrollBackward,
        canScrollForward = state.canScrollForward,
    ) ?: return
    val atEndpoint = !state.canScrollForward || !state.canScrollBackward
    val stableArc = if (atEndpoint) rawArc else RimScroll.holdArc(lastArc, rawArc, slop = 0.8f)
    lastArc = stableArc
    RimArc(stableArc.first, stableArc.second)
}

/** 贴圆边的 44° 短弧。列表和弹窗用同一条，随亮/暗主题配色并让滑块略宽于底轨消除边缘缝隙与锯齿。 */
@Composable
fun RimArc(start: Float, sweep: Float) {
    val c = LocalWrist.current
    val colors = RimScroll.palette(c.bg.luminance() > 0.5f)
    val density = LocalDensity.current
    val strokePx = with(density) { 4.dp.toPx() }
    val trackStrokePx = (strokePx - with(density) { 0.6.dp.toPx() }).coerceAtLeast(2f)
    val edgePx = with(density) { 10.dp.toPx() }
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
        val r = size.minDimension / 2f - edgePx
        if (r <= 0f) return@Canvas
        val left = size.width / 2f - r
        val top = size.height / 2f - r
        val arcSize = androidx.compose.ui.geometry.Size(r * 2, r * 2)
        val origin = androidx.compose.ui.geometry.Offset(left, top)
        val trackStroke = androidx.compose.ui.graphics.drawscope.Stroke(
            width = trackStrokePx, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        val thumbStroke = androidx.compose.ui.graphics.drawscope.Stroke(
            width = strokePx, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        drawArc(
            color = Color(colors.track),
            startAngle = RimScroll.TRACK_START,
            sweepAngle = RimScroll.TRACK_SWEEP,
            useCenter = false,
            topLeft = origin,
            size = arcSize,
            style = trackStroke,
        )
        drawArc(
            color = Color(colors.thumb),
            startAngle = start,
            sweepAngle = sweep,
            useCenter = false,
            topLeft = origin,
            size = arcSize,
            style = thumbStroke,
        )
    }
}

/**
 * 跟手可打断的右滑返回容器:仅明确右滑时才接管手势并实时跟手位移，
 * 避免左滑或斜向竖滑被误抢导致列表卡住滑不到底。
 */
@Composable
fun SwipeBackContainer(onBack: () -> Unit, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val currentBack by rememberUpdatedState(onBack)
    val offset = remember { mutableFloatStateOf(0f) }
    var widthPx by remember { mutableFloatStateOf(1f) }
    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) {
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var locked = false
                    var released = false
                    val startX = down.position.x
                    val startY = down.position.y
                    var lastX = startX
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                released = true
                                if (locked) {
                                    val w = widthPx
                                    val start = offset.floatValue
                                    scope.launch {
                                        val anim = androidx.compose.animation.core.Animatable(start)
                                        if (start > w * 0.26f) {
                                            anim.animateTo(w, androidx.compose.animation.core.tween(150)) {
                                                offset.floatValue = value
                                            }
                                            offset.floatValue = 0f
                                            currentBack()
                                        } else {
                                            anim.animateTo(0f, androidx.compose.animation.core.spring(
                                                stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow)) {
                                                offset.floatValue = value
                                            }
                                        }
                                    }
                                }
                                break
                            }
                            if (!locked) {
                                if (change.isConsumed) break
                                val dx = change.position.x - startX
                                val dy = change.position.y - startY
                                if (SwipeBackMath.shouldStart(dx, dy, slop)) {
                                    locked = true
                                    lastX = change.position.x
                                    offset.floatValue = dx.coerceIn(0f, widthPx)
                                    change.consume()
                                } else if (abs(dy) > slop || dx < -slop) {
                                    break
                                }
                            } else {
                                val delta = change.position.x - lastX
                                lastX = change.position.x
                                offset.floatValue = (offset.floatValue + delta).coerceIn(0f, widthPx)
                                change.consume()
                            }
                        }
                    } finally {
                        if (locked && !released && offset.floatValue > 0f) {
                            val start = offset.floatValue
                            scope.launch {
                                androidx.compose.animation.core.Animatable(start).animateTo(0f,
                                    androidx.compose.animation.core.spring(
                                        stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow)) {
                                    offset.floatValue = value
                                }
                            }
                        }
                    }
                }
            },
    ) {
        Box(Modifier.fillMaxSize().graphicsLayer {
            translationX = offset.floatValue
            shape = androidx.compose.foundation.shape.CircleShape
            clip = true
        }) { content() }
    }
}

object TextTime {
    private val fmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
    fun now(): String = fmt.format(java.util.Date())
}

/** 水平左滑返回容器:透明覆盖层在内容之上抓横向拖拽(点击仍透传,竖向滚动透传给列表) */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SwipeBack(onBack: () -> Unit, content: @Composable () -> Unit) {
    var acc by remember { mutableStateOf(0f) }
    Box(Modifier.fillMaxSize()) {
        content()
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(onBack) {
                    detectHorizontalDragGestures(
                        onDragStart = { acc = 0f },
                        onHorizontalDrag = { _, amount -> acc += amount },
                        onDragEnd = { if (acc < -80f) onBack(); acc = 0f },
                        onDragCancel = { acc = 0f },
                    )
                },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WCard(
    title: String,
    value: String = "",
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    badge: String = "",
    danger: Boolean = false,
    showChevron: Boolean = false,
    leadingIcon: ImageVector? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val c = LocalWrist.current
    val shape = RoundedCornerShape(16.dp)
    val iconTint = when {
        danger -> c.danger
        selected -> c.accent
        else -> c.accent
    }
    val cardBg = when {
        danger -> c.danger.copy(alpha = 0.08f)
        selected -> c.accent.copy(alpha = 0.11f)
        else -> c.surface
    }
    val cardBorder = when {
        danger -> c.danger.copy(alpha = 0.42f)
        selected -> c.accent.copy(alpha = 0.58f)
        else -> c.border
    }
    var m = modifier
        .centerFocus()
        .fillMaxWidth()
        .padding(vertical = 3.5.dp)
        .clip(shape)
        .background(cardBg)
        .border(if (selected) 1.2.dp else 1.dp, cardBorder, shape)
    m = if (onLongClick != null) m.combinedClickable(onClick = onClick ?: {}, onLongClick = onLongClick)
    else if (onClick != null) m.clickable { onClick() } else m
    Row(
        m.padding(horizontal = 11.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(iconTint.copy(alpha = if (selected) 0.22f else 0.13f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                leadingIcon ?: SettingGlyph.of(title),
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(15.dp),
            )
        }
        Column(Modifier.padding(start = 9.dp).weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    color = if (danger) c.danger else c.text,
                    fontSize = 14.5.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (badge.isNotEmpty()) {
                    Spacer(Modifier.width(5.dp))
                    Text(
                        badge,
                        color = c.accent,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(c.accent.copy(alpha = 0.16f))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }
            if (value.isNotEmpty()) {
                Text(
                    value,
                    color = c.hint,
                    fontSize = 12.sp,
                    lineHeight = 15.5.sp,
                    modifier = Modifier.padding(top = 2.5.dp),
                )
            }
        }
        if (showChevron && onClick != null) {
            Icon(
                Icons.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = c.hint.copy(alpha = 0.65f),
                modifier = Modifier.padding(start = 4.dp).size(15.dp),
            )
        }
    }
}

/**
 * 原生 EditText 输入框(AndroidView)。
 * 针对手表系统输入法适配:
 *  - IME_FLAG_NO_EXTRACT_UI + IME_FLAG_NO_FULLSCREEN:禁止全屏提取模式，键盘内联贴在下方
 *  - 单行/多行、密码类型分别设置 inputType
 *  - 相比 Compose TextField，原生 EditText 在系统输入法上的删除与候选词预览同步更稳定
 */
@Composable
fun NativeInput(
    initial: String,
    password: Boolean = false,
    multiline: Boolean = false,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    maxHeight: Dp = 150.dp,
    requestFocusOnStart: Boolean = false,
    digitLimit: Int = 0,
) {
    val c = LocalWrist.current
    val ctx = LocalContext.current
    var edit by remember { mutableStateOf<android.widget.EditText?>(null) }
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .clip(RoundedCornerShape(10.dp))
            .background(c.surface)
            .border(1.dp, c.border, RoundedCornerShape(10.dp))
            .padding(2.dp),
    ) {
        androidx.compose.ui.viewinterop.AndroidView(
            modifier = Modifier.fillMaxWidth(),
            factory = { cx ->
                android.widget.EditText(cx).apply {
                    layoutParams = android.view.ViewGroup.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
                    inputType = if (digitLimit > 0) {
                        android.text.InputType.TYPE_CLASS_NUMBER
                    } else if (password) {
                        android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                    } else if (multiline) {
                        android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    } else {
                        android.text.InputType.TYPE_CLASS_TEXT
                    }
                    imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI or
                        android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN or
                        android.view.inputmethod.EditorInfo.IME_ACTION_NONE
                    setSingleLine(!multiline)
                    setText(if (digitLimit > 0) io.github.xhr666.wristchat.ui.common.PinInput.clamp(initial, digitLimit) else initial)
                    setSelection(text.length)
                    if (digitLimit > 0) {
                        filters = arrayOf(android.text.InputFilter.LengthFilter(digitLimit))
                    }
                    textSize = 15f
                    setTextColor(c.text.toArgb())
                    setHintTextColor(c.hint.toArgb())
                    background = null
                    setPadding(6, 6, 6, 6)
                    addTextChangedListener(object : android.text.TextWatcher {
                        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
                        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
                        override fun afterTextChanged(s: android.text.Editable?) {
                            val raw = s?.toString().orEmpty()
                            if (digitLimit > 0) {
                                val clamped = io.github.xhr666.wristchat.ui.common.PinInput.clamp(raw, digitLimit)
                                if (clamped != raw) {
                                    setText(clamped)
                                    setSelection(clamped.length)
                                    return
                                }
                            }
                            onValueChange(raw)
                        }
                    })
                    edit = this
                    if (requestFocusOnStart) requestFocus()
                }
            },
        )
    }
    LaunchedEffect(Unit) {
        if (requestFocusOnStart) {
            kotlinx.coroutines.delay(150)
            edit?.requestFocus()
            val imm = ctx.getSystemService(android.content.Context.INPUT_METHOD_SERVICE)
                as android.view.inputmethod.InputMethodManager
            imm.showSoftInput(edit, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
        }
    }
}

@Composable
fun WToggle(title: String, checked: Boolean, modifier: Modifier = Modifier, subtitle: String = "", onChange: (Boolean) -> Unit) {
    val c = LocalWrist.current
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier
            .centerFocus()
            .fillMaxWidth()
            .padding(vertical = 3.5.dp)
            .clip(shape)
            .background(c.surface)
            .border(1.dp, c.border, shape)
            .clickable { onChange(!checked) }
            .padding(horizontal = 11.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(c.accent.copy(alpha = if (checked) 0.18f else 0.11f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(SettingGlyph.of(title), contentDescription = null, tint = c.accent, modifier = Modifier.size(15.dp))
        }
        Column(Modifier.weight(1f).padding(start = 9.dp, end = 6.dp)) {
            Text(title, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            if (subtitle.isNotEmpty()) Text(subtitle, color = c.hint, fontSize = 11.sp, lineHeight = 14.sp,
                modifier = Modifier.padding(top = 2.dp))
        }
        SmallToggle(checked)
    }
}

/** 小号胶囊开关。点击由外层整行接收，避免只有中间一小块变色。 */
@Composable
fun SmallToggle(checked: Boolean) {
    val c = LocalWrist.current
    Box(
        Modifier
            .width(28.dp).height(16.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (checked) c.accent else c.hint.copy(alpha = 0.35f))
            .padding(2.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(Modifier.size(12.dp).clip(RoundedCornerShape(6.dp)).background(Color.White))
    }
}

@Composable
fun SmallAction(label: String, onClick: () -> Unit) {
    val c = LocalWrist.current
    Text(label, color = c.text, fontSize = 15.sp,
        modifier = Modifier.clip(RoundedCornerShape(50)).clickable { onClick() }.padding(horizontal = 7.dp, vertical = 4.dp))
}

/** 统一圆形矢量图标按钮：替代风格不一的 Unicode 符号，触控区域一致且支持高亮/主色实心样式。 */
@Composable
fun SmallIconAction(
    icon: ImageVector,
    contentDescription: String,
    tint: Color = LocalWrist.current.text,
    highlighted: Boolean = false,
    accentSolid: Boolean = false,
    onClick: () -> Unit,
) {
    val c = LocalWrist.current
    val bg = when {
        accentSolid -> c.accent
        highlighted -> c.accent.copy(alpha = 0.18f)
        else -> c.surfaceAlt.copy(alpha = 0.82f)
    }
    val fg = when {
        accentSolid -> Color.White
        highlighted -> c.accent
        else -> tint
    }
    Box(
        Modifier
            .padding(horizontal = 2.dp)
            .size(27.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(bg)
            .border(
                width = if (highlighted) 1.dp else 0.5.dp,
                color = if (accentSolid) c.accent else if (highlighted) c.accent.copy(alpha = 0.55f) else c.border,
                shape = androidx.compose.foundation.shape.CircleShape,
            )
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = fg, modifier = Modifier.size(15.dp))
    }
}

/** 紧凑胶囊文字按钮：用于粘贴、选图、切换 IP、停止等需要明确语义的操作。 */
@Composable
fun SmallPillAction(
    label: String,
    accent: Boolean = false,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val c = LocalWrist.current
    val fg = when {
        danger -> c.danger
        accent -> c.accent
        else -> c.text
    }
    val bg = when {
        danger -> c.danger.copy(alpha = 0.14f)
        accent -> c.accent.copy(alpha = 0.16f)
        else -> c.surfaceAlt
    }
    val bd = when {
        danger -> c.danger.copy(alpha = 0.45f)
        accent -> c.accent.copy(alpha = 0.50f)
        else -> c.border
    }
    Text(
        label,
        color = fg,
        fontSize = 11.5.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .border(1.dp, bd, RoundedCornerShape(50))
            .clickable { onClick() }
            .padding(horizontal = 9.dp, vertical = 4.dp),
    )
}

@Composable
fun WToast(msg: String?) {
    val ctx = LocalContext.current
    LaunchedEffect(msg) { msg?.let { Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show() } }
}

@Composable
fun WConfirm(
    title: String,
    message: String,
    okText: String = "确定",
    cancelText: String = "取消",
    countdown: Int = 0,
    danger: Boolean = UiActions.isDangerConfirm(title, okText),
    onOk: () -> Unit,
    onCancel: () -> Unit = {},
) {
    var remain by remember(countdown) { mutableStateOf(countdown) }
    LaunchedEffect(countdown) { if (countdown > 0) while (remain > 0) { kotlinx.coroutines.delay(1000); remain-- } }
    val c = LocalWrist.current
    CompactDialog(
        title = title,
        onDismiss = onCancel,
        confirmText = okText,
        confirmEnabled = remain <= 0,
        confirmDanger = danger,
        onConfirm = onOk,
        dismissText = cancelText.takeIf { it.isNotEmpty() },
    ) {
        Text(
            if (remain > 0) "$message\n(确定在 ${remain}s 后可用)" else message,
            color = c.text,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            modifier = Modifier
                .verticalScroll(LocalDialogScroll.current ?: androidx.compose.foundation.rememberScrollState())
                .padding(top = 4.dp, bottom = 20.dp),
        )
    }
}

@Composable
fun WActionSheet(
    title: String,
    items: List<ActionItem>,
    onPick: (Int) -> Unit,
    onCancel: () -> Unit = {},
) {
    CompactDialog(title = title, onDismiss = onCancel, dismissText = "取消") {
        ActionRows(items, onPick)
    }
}

@Composable
fun WChoice(title: String, items: List<String>, checked: Int, onPick: (Int) -> Unit, onCancel: () -> Unit = {}) {
    CompactDialog(title = title, onDismiss = onCancel, dismissText = "取消") {
        CompactRows(items, checked, onPick)
    }
}

@Composable
fun WInput(title: String, initial: String, password: Boolean = false, multiline: Boolean = false,
           okText: String = "保存", onOk: (String) -> Unit, onCancel: () -> Unit = {}) {
    var v by remember(initial, title) { mutableStateOf(initial) }
    CompactDialog(title = title, onDismiss = onCancel,
        confirmText = okText, onConfirm = { onOk(v) }, dismissText = "取消") {
        NativeInput(initial = initial, password = password, multiline = multiline,
            onValueChange = { v = it }, requestFocusOnStart = true)
    }
}

fun roundInset(containerW: Dp, containerH: Dp, yCenterFromTop: Dp): Dp {
    val w = containerW.value; val h = containerH.value
    val r = minOf(w, h) / 2f
    val dy = abs(yCenterFromTop.value - r)
    if (dy >= r) return Dp(r)
    val halfW = sqrt(r * r - dy * dy)
    return Dp((r - halfW).coerceAtLeast(0f))
}

/** 列表滚动进度条 */
fun Modifier.scrollBar(state: LazyListState): Modifier = this.then(
    Modifier.drawWithContent {
        drawContent()
        val info = state.layoutInfo
        if (info.totalItemsCount > 0) {
            val first = info.visibleItemsInfo.firstOrNull()
            val perItem = (first?.size ?: 0).toFloat()
            if (perItem <= 0f) return@drawWithContent
            val viewport = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
            val contentH = info.totalItemsCount * perItem
            if (contentH <= viewport) return@drawWithContent
            val scrolled = state.firstVisibleItemIndex * perItem + info.viewportStartOffset
            val progress = (scrolled / (contentH - viewport)).coerceIn(0f, 1f)
            val barH = size.height * (viewport / contentH)
            val top = (size.height - barH) * progress
            drawRoundRect(
                color = Color.White.copy(alpha = 0.5f),
                topLeft = androidx.compose.ui.geometry.Offset(size.width - 6.dp.toPx(), top),
                size = androidx.compose.ui.geometry.Size(3.dp.toPx(), barH),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.5.dp.toPx()),
            )
        }
    }
)

/** 弧形滚动进度:贴屏幕圆边(全屏中心),进度线性 */
@Composable
fun Modifier.scrollArc(state: androidx.compose.foundation.lazy.LazyListState): Modifier {
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
    val den = androidx.compose.ui.platform.LocalDensity.current
    val wPx = with(den) { cfg.screenWidthDp.dp.toPx() }
    val hPx = with(den) { cfg.screenHeightDp.dp.toPx() }
    val dot = with(den) { 1.dp.toPx() }
    return this.then(Modifier.drawWithContent {
        drawContent()
        val info = state.layoutInfo
        if (info.totalItemsCount == 0) return@drawWithContent
        val first = info.visibleItemsInfo.firstOrNull()
        val perItem = (first?.size ?: 0).toFloat()
        if (perItem <= 0f) return@drawWithContent
        val viewport = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
        val contentH = info.totalItemsCount * perItem
        if (contentH <= viewport) return@drawWithContent
        val scrolled = state.firstVisibleItemIndex * perItem + info.viewportStartOffset
        val progress = (scrolled / (contentH - viewport)).coerceIn(0f, 1f)
        val radius = minOf(wPx, hPx) / 2f - 10f * den.density
        val cx = wPx / 2f
        val cy = hPx / 2f
        val sweepTotal = 140f
        val start = -70f  // 右上起,顺时针扫向右侧
        drawArc(
            color = Color.White.copy(alpha = 0.10f),
            startAngle = start, sweepAngle = sweepTotal, useCenter = false,
            topLeft = androidx.compose.ui.geometry.Offset(cx - radius, cy - radius),
            size = androidx.compose.ui.geometry.Size(radius * 2, radius * 2),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3f * den.density, cap = androidx.compose.ui.graphics.StrokeCap.Round),
        )
        drawArc(
            color = Color.White.copy(alpha = 0.7f),
            startAngle = start, sweepAngle = sweepTotal * progress, useCenter = false,
            topLeft = androidx.compose.ui.geometry.Offset(cx - radius, cy - radius),
            size = androidx.compose.ui.geometry.Size(radius * 2, radius * 2),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3f * den.density, cap = androidx.compose.ui.graphics.StrokeCap.Round),
        )
        // 进度从顶部到右:起点跟随进度更直观
        drawCircle(
            color = Color.White,
            radius = 3.5f * den.density,
            center = androidx.compose.ui.geometry.Offset(
                cx + radius * kotlin.math.cos(Math.toRadians((start + sweepTotal * progress).toDouble())).toFloat(),
                cy + radius * kotlin.math.sin(Math.toRadians((start + sweepTotal * progress).toDouble())).toFloat(),
            ),
        )
    })
}
