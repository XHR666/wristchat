package io.github.xhr666.wristchat.ui

/**
 * 表冠一次只能交给最上面的列表。
 * 盖住的那一层如果也在听，会把滚动量取走，当前页就不动。
 */
object RotaryGate {
    fun listen(onThisPage: Boolean, covered: Boolean): Boolean = onThisPage && !covered
}
