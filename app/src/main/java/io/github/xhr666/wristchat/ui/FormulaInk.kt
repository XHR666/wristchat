package io.github.xhr666.wristchat.ui

import kotlin.math.roundToInt

/**
 * 公式渲染尺寸、超采样倍率与行内基线对齐数学规则。
 * - 保持 PAD / paintPx 兼容既有调用；
 * - 行内公式采用 TeX STYLE_TEXT(2) 与真实基线换算，避免压低同行中英文基线；
 * - 普通与中等尺寸公式采用 2x 超采样抗锯齿并留足上下安全边距，避免薄横钩与分数线在低像素下丢线或切顶。
 */
object FormulaInk {
    const val PAD = 2
    const val SUPERSAMPLE = 2
    const val VERTICAL_PAD = 3
    const val HORIZONTAL_PAD = 2
    const val MAX_SUPERSAMPLE_DIM = 3200
    const val STYLE_DISPLAY = 0
    const val STYLE_TEXT = 2

    data class InlineMetrics(
        val ascent: Int,
        val descent: Int,
        val top: Int,
        val bottom: Int,
        val drawOffsetY: Int,
    )

    fun paintPx(requested: Float): Float = requested.coerceAtLeast(1f)

    fun texStyle(inline: Boolean): Int = if (inline) STYLE_TEXT else STYLE_DISPLAY

    fun supersampleScale(paintPx: Float, estWidthPx: Int, estHeightPx: Int): Int {
        if (paintPx <= 0f) return 1
        val w = estWidthPx.coerceAtLeast(1)
        val h = estHeightPx.coerceAtLeast(1)
        return if (w * SUPERSAMPLE <= MAX_SUPERSAMPLE_DIM && h * SUPERSAMPLE <= MAX_SUPERSAMPLE_DIM) {
            SUPERSAMPLE
        } else {
            1
        }
    }

    fun renderSizePx(requested: Float, scale: Int = SUPERSAMPLE): Float =
        paintPx(requested) * scale.coerceIn(1, 3)

    fun downsampledDim(hiPx: Int, scale: Int): Int {
        val s = scale.coerceAtLeast(1)
        return ((hiPx + s - 1) / s).coerceAtLeast(1)
    }

    /** 将超采样位图内数学基线纵坐标换算为最终 1x 位图内距离顶部的像素值。 */
    fun baselinePx(
        boxHeight: Float,
        iconSize: Float,
        topPadHi: Int,
        hiHeight: Int,
        targetHeight: Int,
    ): Int {
        val h = targetHeight.coerceAtLeast(1)
        val hi = hiHeight.coerceAtLeast(1)
        val baselineHi = topPadHi.coerceAtLeast(0) + boxHeight.coerceAtLeast(0f) * iconSize.coerceAtLeast(1f)
        return (baselineHi * h / hi).roundToInt().coerceIn(1, h)
    }

    /** 按公式数学基线与当前字体 FontMetrics 计算 ReplacementSpan 上下边界与绘制偏移，不压低同行文字基线。 */
    fun alignInlineMetrics(
        bitmapHeight: Int,
        baselinePx: Int,
        fontAscent: Int,
        fontDescent: Int,
        fontTop: Int,
        fontBottom: Int,
    ): InlineMetrics {
        val h = bitmapHeight.coerceAtLeast(1)
        val above = baselinePx.coerceIn(1, h)
        val below = (h - above).coerceAtLeast(0)
        val ascent = minOf(fontAscent, -above)
        val descent = maxOf(fontDescent, below)
        val top = minOf(fontTop, ascent)
        val bottom = maxOf(fontBottom, descent)
        return InlineMetrics(
            ascent = ascent,
            descent = descent,
            top = top,
            bottom = bottom,
            drawOffsetY = -above,
        )
    }

    fun inlineDrawOffsetY(bitmapHeight: Int, baselinePx: Int): Int =
        -baselinePx.coerceIn(1, bitmapHeight.coerceAtLeast(1))

    /** 2x 超采样下采样后的 Alpha 锐化查找表：保留透明背景与低端抗锯齿，恢复主干及薄横钩全亮对比度。 */
    private val ALPHA_LUT: IntArray = IntArray(256) { a ->
        when {
            a <= 0 -> 0
            a <= 12 -> a
            a >= 185 -> 255
            else -> {
                val t = (a - 12.0) / (185.0 - 12.0)
                (12.0 + Math.pow(t, 0.66) * (255.0 - 12.0)).roundToInt().coerceIn(a, 255)
            }
        }
    }

    fun boostAlpha(alpha: Int): Int = ALPHA_LUT[alpha.coerceIn(0, 255)]

    /** 仅对位图 Alpha 通道应用锐化查找表，完整保留原始 RGB（同时兼容黑白与彩色公式）。 */
    fun applyAlphaSharpen(pixels: IntArray) {
        for (i in pixels.indices) {
            val px = pixels[i]
            val a = (px ushr 24) and 0xFF
            if (a in 1..254) {
                pixels[i] = (ALPHA_LUT[a] shl 24) or (px and 0x00FFFFFF)
            }
        }
    }
}
