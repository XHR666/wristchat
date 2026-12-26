package io.github.xhr666.wristchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cc.star0.wear.lib.cnwearoverlay.runtime.CnWearOverlay
import io.github.xhr666.wristchat.ui.common.RoundInsets
import kotlinx.coroutines.launch

val LocalDialogScroll = staticCompositionLocalOf<androidx.compose.foundation.ScrollState?> { null }

/**
 * 全圆屏原生弹窗：铺满圆形表盘，标题贴合上圆弧、正文充分利用中段弦宽、操作按钮贴合下圆弧，
 * 滚动时复用表圈弧形指示器（RimArc），并支持表冠旋转滚动。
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
    val scroll = rememberScrollState()
    val crownAcc = remember { java.util.concurrent.atomic.AtomicInteger(0) }
    val crownSignals = remember {
        kotlinx.coroutines.flow.MutableSharedFlow<Unit>(
            extraBufferCapacity = 1,
            onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST,
        )
    }
    LaunchedEffect(scroll) {
        crownSignals.collect {
            while (true) {
                val px = crownAcc.getAndSet(0).coerceIn(-1200, 1200)
                if (px == 0) break
                runCatching { scroll.scroll { scrollBy(px.toFloat()) } }
            }
        }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val composeView = androidx.compose.ui.platform.LocalView.current
        DisposableEffect(composeView) {
            val window = (composeView.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
            val previous = window?.callback
            if (window != null && previous != null) {
                window.callback = object : android.view.Window.Callback by previous {
                    override fun dispatchGenericMotionEvent(event: android.view.MotionEvent): Boolean {
                        val mapped = CnWearOverlay.rotaryEvent(event)
                        try {
                            if (mapped.action == android.view.MotionEvent.ACTION_SCROLL) {
                                val axis = mapped.getAxisValue(android.view.MotionEvent.AXIS_SCROLL)
                                val v = if (kotlin.math.abs(axis) > 0.001f) axis
                                else -mapped.getAxisValue(android.view.MotionEvent.AXIS_VSCROLL)
                                val factor = android.view.ViewConfiguration.get(composeView.context).scaledVerticalScrollFactor
                                if (kotlin.math.abs(v) > 0.001f) {
                                    val px = CrownStep.dialogDelta(v, factor).toInt()
                                    if (px != 0) {
                                        crownAcc.addAndGet(px)
                                        crownSignals.tryEmit(Unit)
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
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(c.bg),
        ) {
            val diameter = minOf(maxWidth.value, maxHeight.value)
            val dlg = RoundInsets.roundDialogLayout(diameter)
            val hasActions = confirmText != null || dismissText != null

            Column(
                Modifier
                    .fillMaxSize()
                    .padding(top = dlg.topPad.dp, bottom = dlg.bottomPad.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    title,
                    color = c.text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = dlg.titleInset.dp),
                )
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = dlg.bodyInset.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CompositionLocalProvider(LocalDialogScroll provides scroll) { content() }
                }
                if (hasActions) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = dlg.actionInset.dp, end = dlg.actionInset.dp, top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (dismissText != null) {
                            Text(
                                dismissText,
                                color = c.hint,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(c.surface)
                                    .border(1.dp, c.border, RoundedCornerShape(50))
                                    .clickable { (onDismissButton ?: onDismiss).invoke() }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                            )
                        }
                        if (confirmText != null) {
                            Text(
                                confirmText,
                                color = if (confirmEnabled) c.accent else c.hint,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (confirmEnabled) c.accent.copy(alpha = 0.16f) else c.surface)
                                    .border(1.dp, if (confirmEnabled) c.accent.copy(alpha = 0.55f) else c.border, RoundedCornerShape(50))
                                    .clickable(enabled = confirmEnabled) { onConfirm?.invoke() }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
            }

            if (scroll.maxValue > 0) {
                val viewport = scroll.viewportSize.toFloat().coerceAtLeast(1f)
                val arc = RimScroll.fromScroll(
                    offset = scroll.value.toFloat(),
                    extent = viewport,
                    range = scroll.maxValue.toFloat() + viewport,
                )
                if (arc != null) RimArc(arc.first, arc.second)
            }
        }
    }
}

@Composable
fun CompactRows(items: List<String>, checked: Int? = null, onPick: (Int) -> Unit) {
    val c = LocalWrist.current
    val scroll = LocalDialogScroll.current ?: rememberScrollState()
    Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(top = 4.dp, bottom = 20.dp)) {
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
                    .padding(vertical = 8.dp),
            )
        }
    }
}
