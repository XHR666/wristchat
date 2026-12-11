package io.github.xhr666.wristchat.ui

/** 弹窗里的表冠：一格固定像素，并且短时间里的重复事件只算一格。 */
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

    /** 选项很少的弹窗。一格 6 像素，180 毫秒内的连发不算。 */
    fun dialogPixels(axis: Float, nowMs: Long, lastMs: Long): Pair<Int, Long>? =
        pixels(axis, nowMs, lastMs, intervalMs = 180L, stepPx = 6)

    /** 正轴和设置列表一致：内容往下走，所以滚动值是负的。 */
    fun dialogScrollPx(axis: Float, nowMs: Long, lastMs: Long): Pair<Int, Long>? {
        val step = dialogPixels(axis, nowMs, lastMs) ?: return null
        return -step.first to step.second
    }
}
