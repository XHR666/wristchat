package io.github.xhr666.wristchat.ui

/** 公式位图四周留白，字号不要低于能画出分数线的尺寸。 */
object FormulaInk {
    const val PAD = 8

    fun paintPx(requested: Float): Float = requested.coerceAtLeast(52f)
}
