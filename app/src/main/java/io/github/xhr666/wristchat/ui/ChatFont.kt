package io.github.xhr666.wristchat.ui

/** 聊天气泡字体。不认识的值按默认。 */
object ChatFont {
    val ids = listOf("default", "serif", "mono")

    fun normalize(id: String): String = if (id in ids) id else "default"

    fun label(id: String): String = when (normalize(id)) {
        "serif" -> "衬线体"
        "mono" -> "等宽字体"
        else -> "默认"
    }
}
