package io.github.xhr666.wristchat.ui

/** 长公式保持字号，宽过气泡就横向滑动，不再缩成一行小字。 */
object FormulaLayout {
    fun placedWidth(intrinsicW: Int, viewportW: Int): Int {
        if (viewportW < 0) return 1
        return intrinsicW.coerceAtLeast(1).coerceAtMost(2400)
    }

    fun scale(intrinsicW: Int, viewportW: Int): Float {
        val full = intrinsicW.coerceAtLeast(1)
        return placedWidth(full, viewportW).toFloat() / full
    }

    fun placedHeight(intrinsicH: Int, scale: Float): Int =
        (intrinsicH.coerceAtLeast(1) * scale).toInt().coerceIn(1, 1800)

    fun scrolls(intrinsicW: Int, viewportW: Int): Boolean =
        viewportW > 0 && placedWidth(intrinsicW, viewportW) > viewportW

    /** 折线不要再卡在 220 像素。比气泡宽时由公式行自己滑动。 */
    fun plotWidth(viewportPx: Int): Int = maxOf(viewportPx, 400).coerceAtMost(640)
}
