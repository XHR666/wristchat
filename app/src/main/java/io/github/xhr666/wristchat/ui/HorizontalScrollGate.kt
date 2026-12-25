package io.github.xhr666.wristchat.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Velocity
import kotlin.math.abs

/**
 * 横向可滚动容器（长 LaTeX、宽表格、ASCII 字符画、宽图表）的翻页门控：
 * - 内容本身不可滚动（maxValue <= 0）时，不锁定也不拦截外层 HorizontalPager 翻页；
 * - 触碰落点不在两端时按下即锁外层翻页，防止宽表格/长图拖动未到边缘就被外层抢走手势；
 * - 触碰落点在最左/最右端时，只有继续向外拉才放行外层翻页，向内拖动立即锁定外层翻页；
 * - 同一次手势内只要在容器内滚动过，残余滚动与惯性一律吃掉，直到抬手后在边缘重新起手。
 */
object HorizontalScrollGate {
    fun shouldLockOnDown(currentValue: Int, maxValue: Int): Boolean =
        maxValue > 0 && currentValue > 0 && currentValue < maxValue

    fun shouldLockOnDrag(
        currentValue: Int,
        maxValue: Int,
        downAtLeft: Boolean,
        downAtRight: Boolean,
        dx: Float,
    ): Boolean {
        if (maxValue <= 0) return false
        if (currentValue in 1 until maxValue) return true
        if (dx == 0f) return false
        return if (dx > 0f) {
            !(downAtLeft && currentValue <= 0)
        } else {
            !(downAtRight && currentValue >= maxValue)
        }
    }

    fun shouldAllowPager(
        currentValue: Int,
        maxValue: Int,
        downAtLeft: Boolean,
        downAtRight: Boolean,
        movedInside: Boolean,
        deltaX: Float,
    ): Boolean {
        if (maxValue <= 0) return true
        if (deltaX == 0f) return true
        if (movedInside) return false
        return if (deltaX > 0f) {
            downAtLeft && currentValue <= 0
        } else {
            downAtRight && currentValue >= maxValue
        }
    }

    fun consumePostScroll(
        currentValue: Int,
        maxValue: Int,
        downAtLeft: Boolean,
        downAtRight: Boolean,
        movedInside: Boolean,
        availableX: Float,
    ): Float {
        if (availableX == 0f) return 0f
        return if (shouldAllowPager(currentValue, maxValue, downAtLeft, downAtRight, movedInside, availableX)) {
            0f
        } else {
            availableX
        }
    }

    /**
     * preFling 仅在容器已抵住该方向边缘且不允许穿透翻页时吃掉横向初速度；
     * 容器尚可在内部惯性滑行时返回 0，保证宽表格与长图内部滑行顺滑，剩余速度由 postFling 兜底吃掉。
     */
    fun consumePreFling(
        currentValue: Int,
        maxValue: Int,
        downAtLeft: Boolean,
        downAtRight: Boolean,
        movedInside: Boolean,
        availableVx: Float,
    ): Float {
        if (maxValue <= 0 || availableVx == 0f) return 0f
        val hittingLeftEdge = availableVx > 0f && currentValue <= 0
        val hittingRightEdge = availableVx < 0f && currentValue >= maxValue
        if (!hittingLeftEdge && !hittingRightEdge) return 0f
        return if (shouldAllowPager(currentValue, maxValue, downAtLeft, downAtRight, movedInside, availableVx)) {
            0f
        } else {
            availableVx
        }
    }

    fun consumePostFling(
        currentValue: Int,
        maxValue: Int,
        downAtLeft: Boolean,
        downAtRight: Boolean,
        movedInside: Boolean,
        availableVx: Float,
    ): Float {
        if (availableVx == 0f) return 0f
        return if (shouldAllowPager(currentValue, maxValue, downAtLeft, downAtRight, movedInside, availableVx)) {
            0f
        } else {
            availableVx
        }
    }
}

private class GateState {
    var downAtLeft: Boolean = true
    var downAtRight: Boolean = true
    var movedInside: Boolean = false
    var downX: Float = 0f
    var downY: Float = 0f
    var pagerLocked: Boolean = false

    fun acquireLock() {
        if (!pagerLocked) {
            pagerLocked = true
            PagerLock.acquireHorizontal()
        }
    }

    fun releaseLock() {
        if (pagerLocked) {
            pagerLocked = false
            PagerLock.releaseHorizontal()
        }
    }
}

/** 必须挂在 Modifier.horizontalScroll(scrollState) 的外层，以锁定外层翻页并拦截残余滑动。 */
@Composable
fun Modifier.horizontalPagerGate(scrollState: ScrollState): Modifier {
    val state = remember(scrollState) { GateState() }
    DisposableEffect(scrollState) {
        onDispose { state.releaseLock() }
    }
    val connection = remember(scrollState) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (abs(consumed.x) > 0.5f) {
                    state.movedInside = true
                }
                val eatX = HorizontalScrollGate.consumePostScroll(
                    currentValue = scrollState.value,
                    maxValue = scrollState.maxValue,
                    downAtLeft = state.downAtLeft,
                    downAtRight = state.downAtRight,
                    movedInside = state.movedInside,
                    availableX = available.x,
                )
                return if (eatX == 0f) Offset.Zero else Offset(eatX, 0f)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                val eatVx = HorizontalScrollGate.consumePreFling(
                    currentValue = scrollState.value,
                    maxValue = scrollState.maxValue,
                    downAtLeft = state.downAtLeft,
                    downAtRight = state.downAtRight,
                    movedInside = state.movedInside,
                    availableVx = available.x,
                )
                return if (eatVx == 0f) Velocity.Zero else Velocity(eatVx, 0f)
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (abs(consumed.x) > 1f) {
                    state.movedInside = true
                }
                val eatVx = HorizontalScrollGate.consumePostFling(
                    currentValue = scrollState.value,
                    maxValue = scrollState.maxValue,
                    downAtLeft = state.downAtLeft,
                    downAtRight = state.downAtRight,
                    movedInside = state.movedInside,
                    availableVx = available.x,
                )
                return if (eatVx == 0f) Velocity.Zero else Velocity(eatVx, 0f)
            }
        }
    }
    return this
        .pointerInput(scrollState) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val firstDown = event.changes.firstOrNull { it.changedToDownIgnoreConsumed() }
                    if (firstDown != null) {
                        val v = scrollState.value
                        val max = scrollState.maxValue
                        state.downAtLeft = v <= 0
                        state.downAtRight = v >= max
                        state.movedInside = false
                        state.downX = firstDown.position.x
                        state.downY = firstDown.position.y
                        if (HorizontalScrollGate.shouldLockOnDown(v, max)) {
                            state.acquireLock()
                        } else {
                            state.releaseLock()
                        }
                    } else if (event.changes.none { it.pressed }) {
                        state.releaseLock()
                    } else if (!state.pagerLocked && scrollState.maxValue > 0) {
                        val cur = event.changes.firstOrNull { it.pressed }
                        if (cur != null) {
                            val dx = cur.position.x - state.downX
                            val dy = cur.position.y - state.downY
                            if (abs(dx) > 2f && abs(dx) >= abs(dy) * 0.5f) {
                                if (HorizontalScrollGate.shouldLockOnDrag(
                                        currentValue = scrollState.value,
                                        maxValue = scrollState.maxValue,
                                        downAtLeft = state.downAtLeft,
                                        downAtRight = state.downAtRight,
                                        dx = dx,
                                    )
                                ) {
                                    state.acquireLock()
                                }
                            }
                        }
                    }
                }
            }
        }
        .nestedScroll(connection)
}
