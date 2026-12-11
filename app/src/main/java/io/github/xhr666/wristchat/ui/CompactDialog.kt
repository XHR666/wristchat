package io.github.xhr666.wristchat.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cc.star0.wear.lib.cnwearoverlay.runtime.CnWearOverlay
import kotlinx.coroutines.launch

val LocalDialogScroll = staticCompositionLocalOf<androidx.compose.foundation.ScrollState?> { null }

/**
 * 统一紧凑弹窗:宽度贴合内容,标题居中,按钮居中,内容超高自动滚动。
 * 修复:原生 AlertDialog 过宽/按钮位置怪/内容显示太少等问题。
 */
@Composable
fun CompactDialog(
    title: String,
    onDismiss: () -> Unit,
    confirmText: String? = null,
    confirmEnabled: Boolean = true,
    onConfirm: (() -> Unit)? = null,
    dismissText: String? = null,
    onDismissButton: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val c = LocalWrist.current
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
    // 圆屏安全尺寸:矩形中心在屏幕中心时,四角必须落在圆内。
    // 22dp 圆角会让"可见角"向内缩约 6.5dp,所以用 rc = r + 6.5 做补偿,可以在不被切的前提下把弹窗做大。
    val sw = cfg.screenWidthDp.toFloat()
    val sh = cfg.screenHeightDp.toFloat()
    val radius = minOf(sw, sh) / 2f
    // 允许四角略微越出圆(约 11dp),22dp 圆角会把这部分藏进不可见区,视觉上不会被切
    val rc = radius + 11f
    val maxW = minOf(sw * 0.82f, 190f)
    val halfW = maxW / 2f
    val maxHByCircle = 2f * kotlin.math.sqrt((rc * rc - halfW * halfW).coerceAtLeast(1f))
    val maxH = minOf(sh - 20f, 170f, maxHByCircle).dp
    // 改用系统 Dialog 窗口承载:自绘全屏覆盖层在部分手表上不显示/被页面布局影响;
    // 系统窗口天然置顶、自带遮罩(点击外部关闭),不再需要自绘 mask。
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val composeView = androidx.compose.ui.platform.LocalView.current
        DisposableEffect(composeView) {
            val window = (composeView.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
            val previous = window?.callback
            var lastStepAt = 0L
            if (window != null && previous != null) {
                window.callback = object : android.view.Window.Callback by previous {
                    override fun dispatchGenericMotionEvent(event: android.view.MotionEvent): Boolean {
                        val mapped = CnWearOverlay.rotaryEvent(event)
                        try {
                            if (mapped.action == android.view.MotionEvent.ACTION_SCROLL) {
                                val axis = mapped.getAxisValue(android.view.MotionEvent.AXIS_SCROLL)
                                val v = if (kotlin.math.abs(axis) > 0.001f) axis
                                else -mapped.getAxisValue(android.view.MotionEvent.AXIS_VSCROLL)
                                if (kotlin.math.abs(v) > 0.001f) {
                                    val now = android.os.SystemClock.uptimeMillis()
                                    val step = CrownStep.dialogScrollPx(v, now, lastStepAt)
                                    if (step != null) {
                                        lastStepAt = step.second
                                        val px = step.first.toFloat()
                                        scope.launch { scroll.scrollBy(px) }
                                    }
                                    return true
                                }
                            }
                            return previous.dispatchGenericMotionEvent(event)
                        } finally {
                            CnWearOverlay.recycleRotaryEvent(event, mapped)
                        }
                    }
                }
                window.setWindowAnimations(0)
                window.setLayout(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                )
            }
            onDispose {
                if (window != null && previous != null && window.callback !== previous) window.callback = previous
            }
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val hasActions = confirmText != null || dismissText != null
            val titleSlot = 44f
            val actionSlot = if (hasActions) 36f else 0f
            val padSlot = 20f
            val contentCap = DialogFit.contentMax(maxH.value, titleSlot, actionSlot, padSlot).dp
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = c.surface,
                shadowElevation = 0.dp,
                modifier = Modifier.widthIn(min = 150.dp, max = maxW.dp),
            ) {
                Box {
                Column(
                    Modifier
                        .heightIn(max = maxH)
                        .padding(start = 14.dp, end = 18.dp, top = 10.dp, bottom = 6.dp),
                ) {
                    Text(title, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(4.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .heightIn(max = contentCap),
                    ) {
                        CompositionLocalProvider(LocalDialogScroll provides scroll) { content() }
                    }
                    if (hasActions) {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 2.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (dismissText != null) {
                                Text(
                                    dismissText,
                                    color = c.hint,
                                    fontSize = 14.sp,
                                    modifier = Modifier
                                        .clickable { (onDismissButton ?: onDismiss).invoke() }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                )
                            }
                            if (confirmText != null) {
                                Text(
                                    confirmText,
                                    color = if (confirmEnabled) c.accent else c.hint,
                                    fontSize = 14.sp,
                                    modifier = Modifier
                                        .clickable(enabled = confirmEnabled) { onConfirm?.invoke() }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }
                if (scroll.maxValue > 0) {
                    Canvas(Modifier.matchParentSize()) {
                        val bar = 3.dp.toPx()
                        val inset = 2.dp.toPx()
                        val topPad = 10.dp.toPx()
                        val track = (size.height - topPad * 2).coerceAtLeast(1f)
                        val thumb = (track * 0.28f).coerceIn(16f, track)
                        val y = topPad + (scroll.value / scroll.maxValue.toFloat()) * (track - thumb)
                        drawRoundRect(
                            color = Color(0xFFD7DCE1),
                            topLeft = Offset(size.width - bar - inset, y),
                            size = Size(bar, thumb),
                            cornerRadius = CornerRadius(bar, bar),
                        )
                    }
                }
                }
            }
        }
    }
}

@Composable
fun CompactRows(items: List<String>, checked: Int? = null, onPick: (Int) -> Unit) {
    val c = LocalWrist.current
    val scroll = LocalDialogScroll.current ?: rememberScrollState()
    Column(Modifier.verticalScroll(scroll)) {
        items.forEachIndexed { i, s ->
            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
            Text(
                (if (checked != null && i == checked) "● " else if (checked != null) "○ " else "") + s,
                color = if (checked != null && i == checked) c.accent else c.text,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onPick(i) }
                    .padding(vertical = 7.dp),
            )
        }
    }
}
