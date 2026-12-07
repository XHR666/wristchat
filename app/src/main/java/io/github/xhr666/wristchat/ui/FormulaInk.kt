package io.github.xhr666.wristchat.ui

/** 公式按调用方给出的字号画。四周只留一圈细边，避免分数线贴边被裁掉。 */
object FormulaInk {
    const val PAD = 2

    fun paintPx(requested: Float): Float = requested.coerceAtLeast(1f)
}
