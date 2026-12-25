package io.github.xhr666.wristchat.ui

import android.view.HapticFeedbackConstants
import android.view.View

/** 表冠刻度震动。高分辨率表冠会连着送出很多小位移，按滑过的距离打一下，而不是每个事件都震。 */
object CrownTick {
    fun take(
        accumulatedPx: Float,
        deltaPx: Float,
        nowMs: Long,
        lastMs: Long,
        thresholdPx: Float,
        minGapMs: Long,
    ): Triple<Float, Long, Boolean> {
        if (thresholdPx <= 0f) return Triple(0f, lastMs, false)
        var sum = accumulatedPx + deltaPx
        val due = kotlin.math.abs(sum) >= thresholdPx && nowMs - lastMs >= minGapMs
        if (!due) {
            val cap = thresholdPx * kotlin.math.sign(sum)
            if (kotlin.math.abs(sum) > thresholdPx) sum = cap
            return Triple(sum, lastMs, false)
        }
        val remain = sum - thresholdPx * kotlin.math.sign(sum)
        return Triple(remain, nowMs, true)
    }
}

/**
 * 表冠刻度震动：
 * 部分手表系统上 GESTURE_START(12) 传入 performHapticFeedback 会触发手势拦截导致列表停止滚动，
 * 且高频强震动波形会影响手感，因此统一使用轻快的 CLOCK_TICK。
 */
object CrownHaptic {
    const val GESTURE_START = 12

    fun viewConstant(): Int = HapticFeedbackConstants.CLOCK_TICK

    fun buzz(view: View) {
        val constant = viewConstant()
        if (constant == GESTURE_START) return
        view.performHapticFeedback(constant)
    }
}
