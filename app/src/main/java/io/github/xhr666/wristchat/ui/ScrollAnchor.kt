package io.github.xhr666.wristchat.ui

/** 收起思考后，把标题拉回原来的屏幕位置，而不是跳到消息末尾。 */
object ScrollAnchor {
    fun hold(yBefore: Float, yAfter: Float): Float {
        if (yBefore.isNaN() || yAfter.isNaN()) return 0f
        val dy = yAfter - yBefore
        return if (kotlin.math.abs(dy) < 1f) 0f else dy
    }

    /**
     * 屏幕上的位移换成列表 scrollBy。
     * 倒序列表里正的 scrollBy 会让内容往下走(屏幕 Y 变大)。
     * 标题如果已经往下掉了,要往反方向拉,不然会掉到这条消息底下,或再掉到上一条。
     */
    fun correction(screenDy: Float, reverse: Boolean): Float =
        if (kotlin.math.abs(screenDy) < 1f) 0f else if (reverse) -screenDy else screenDy
}
