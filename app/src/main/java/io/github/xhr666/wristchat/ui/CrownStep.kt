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

    /** 选项很少的弹窗。一格比列表更短、更疏，避免一下滑到头。 */
    fun dialogPixels(axis: Float, nowMs: Long, lastMs: Long): Pair<Int, Long>? =
        pixels(axis, nowMs, lastMs, intervalMs = 180L, stepPx = 6)
}
