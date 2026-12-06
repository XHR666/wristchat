package io.github.xhr666.wristchat.ui.lock

/** 四行密码键必须落在圆内。直径按屏宽的 dp。 */
object LockPad {
    fun keyDp(diameter: Float): Float = (diameter * 0.128f).coerceIn(26f, 32f)

    fun fits(diameter: Float): Boolean {
        val key = keyDp(diameter)
        val pad = diameter * 0.04f
        val blockH = pad * 2f + 18f + 4f + 16f + 2f + 12f + 6f + key * 4f
        val r = diameter / 2f
        val halfH = blockH / 2f
        if (halfH >= r - 1f) return false
        val halfChord = kotlin.math.sqrt(r * r - halfH * halfH)
        return key * 3f / 2f < halfChord - 2f
    }
}
