package io.github.xhr666.wristchat.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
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

/**
 * 横向可滚动容器（长 LaTeX、宽表格）的翻页门控：
 * - 内容本身不可滚动（maxValue <= 0）时，不拦截外层 HorizontalPager 翻页；
 * - 触碰落点不在对应端点，或本次手势内已在容器内部滚动过，则吃掉残余横向滚动与惯性，禁止穿透触发左右翻页；
 * - 只有起手就已停在左端并继续向右拖、或起手已停在右端并继续向左拖时，才放行给外层翻页。
 */
object HorizontalScrollGate {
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
}

/** 必须挂在 Modifier.horizontalScroll(scrollState) 的外层，以拦截传向 HorizontalPager 的残余滑动。 */
@Composable
fun Modifier.horizontalPagerGate(scrollState: ScrollState): Modifier {
    val state = remember(scrollState) { GateState() }
    val connection = remember(scrollState) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (kotlin.math.abs(consumed.x) > 0.5f) {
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

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (kotlin.math.abs(consumed.x) > 1f) {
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
                    if (event.changes.any { it.changedToDownIgnoreConsumed() }) {
                        state.downAtLeft = scrollState.value <= 0
                        state.downAtRight = scrollState.value >= scrollState.maxValue
                        state.movedInside = false
                    }
                }
            }
        }
        .nestedScroll(connection)
}
