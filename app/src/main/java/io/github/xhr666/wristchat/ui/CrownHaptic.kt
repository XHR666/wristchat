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
 * 表冠刻度震动。
 * getScrollTick() 在这块表上是 12，也就是手势开始。交给 View.performHapticFeedback 之后，
 * 系统把随后的表冠事件当成手势接走，列表就只剩震动、不再滚动。
 * Wear 的滚动刻度是 CLOCK_TICK。旧版 OPPO 波形 302、强度 2，连着打会变成持续的强震。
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
