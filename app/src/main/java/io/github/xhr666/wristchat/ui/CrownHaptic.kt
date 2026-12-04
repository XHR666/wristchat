package io.github.xhr666.wristchat.ui

import android.view.HapticFeedbackConstants
import android.view.View
import cc.star0.wear.lib.cnwearoverlay.runtime.CnWearOverlay

/**
 * 表冠刻度震动。
 * getScrollTick() 在这块表上是 12，也就是手势开始。交给 View.performHapticFeedback 之后，
 * 系统把随后的表冠事件当成手势接走，列表就只剩震动、不再滚动。
 * 这里走马达波形；不行再用按键嘀嗒，两种都不是手势开始。
 */
object CrownHaptic {
    const val GESTURE_START = 12

    fun viewConstant(): Int = HapticFeedbackConstants.CLOCK_TICK

    fun buzz(view: View) {
        if (CnWearOverlay.performOppoLegacyScrollFeedback(view, 0)) return
        val constant = viewConstant()
        if (constant == GESTURE_START) return
        view.performHapticFeedback(constant)
    }
}
