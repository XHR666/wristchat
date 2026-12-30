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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cc.star0.wear.lib.cnwearoverlay.runtime.CnWearOverlay
import io.github.xhr666.wristchat.ui.common.RoundInsets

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
    confirmDanger: Boolean = false,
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
                    val confirmTint = if (confirmDanger) c.danger else c.accent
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
                                color = if (confirmEnabled) confirmTint else c.hint,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (confirmEnabled) confirmTint.copy(alpha = 0.16f) else c.surface)
                                    .border(1.dp, if (confirmEnabled) confirmTint.copy(alpha = 0.55f) else c.border, RoundedCornerShape(50))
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

/** 单选列表行：选中项用矢量勾选徽章 + 高亮底色，未选项用细环指示；非单选模式不显示单选符号。 */
@Composable
fun CompactRows(items: List<String>, checked: Int? = null, onPick: (Int) -> Unit) {
    val c = LocalWrist.current
    val scroll = LocalDialogScroll.current ?: rememberScrollState()
    val radioMode = checked != null && checked >= 0
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(scroll)
            .padding(top = 4.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items.forEachIndexed { i, s ->
            val selected = radioMode && i == checked
            val shape = RoundedCornerShape(12.dp)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(if (selected) c.accent.copy(alpha = 0.15f) else c.surface)
                    .border(1.dp, if (selected) c.accent.copy(alpha = 0.55f) else c.border, shape)
                    .clickable { onPick(i) }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (radioMode) {
                    if (selected) {
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = c.accent,
                            modifier = Modifier.size(16.dp),
                        )
                    } else {
                        Box(
                            Modifier
                                .size(14.dp)
                                .border(1.5.dp, c.hint.copy(alpha = 0.55f), CircleShape),
                        )
                    }
                    Spacer(Modifier.width(9.dp))
                }
                Text(
                    s,
                    color = if (selected) c.accent else c.text,
                    fontSize = 13.5.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    textAlign = if (radioMode) TextAlign.Start else TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** 语义动作菜单行：每项带明确矢量图标徽章，危险操作以语义危险色突出。 */
@Composable
fun ActionRows(items: List<ActionItem>, onPick: (Int) -> Unit) {
    val c = LocalWrist.current
    val scroll = LocalDialogScroll.current ?: rememberScrollState()
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(scroll)
            .padding(top = 4.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        items.forEachIndexed { i, item ->
            val tint = if (item.danger) c.danger else c.accent
            val shape = RoundedCornerShape(13.dp)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(if (item.danger) c.danger.copy(alpha = 0.10f) else c.surface)
                    .border(1.dp, if (item.danger) c.danger.copy(alpha = 0.45f) else c.border, shape)
                    .clickable { onPick(i) }
                    .padding(horizontal = 11.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(26.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(tint.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        SettingGlyph.actionIcon(item.glyph),
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(15.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    item.label,
                    color = if (item.danger) c.danger else c.text,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
