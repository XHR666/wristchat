package io.github.xhr666.wristchat.ui

/** 弹窗里的表冠：和设置列表同一套换算，每个事件都算，不再按时间丢掉中间的格。 */
object CrownStep {
    fun pixels(
        axis: Float,
        nowMs: Long,
        lastMs: Long,
        intervalMs: Long = 80L,
        stepPx: Int = 12,
    ): Pair<Int, Long>? {
        if (kotlin.math.abs(axis) <= 0.001f) return null
        if (nowMs - lastMs < intervalMs) return null
        val sign = if (axis > 0f) 1 else -1
        return sign * stepPx to nowMs
    }

    /**
     * 正轴和设置列表一致，内容往下走，所以是负的。
     * 列表用完整的滚轮系数。弹窗选项少，用一半，避免一下滑过，但仍然线性跟手。
     */
    fun dialogDelta(axis: Float, listFactorPx: Float): Float {
        if (kotlin.math.abs(axis) <= 0.001f || listFactorPx <= 0f) return 0f
        return -axis * listFactorPx * 0.5f
    }
}
