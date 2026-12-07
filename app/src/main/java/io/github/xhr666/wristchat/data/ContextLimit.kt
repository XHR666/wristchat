package io.github.xhr666.wristchat.data

/** 发给模型的历史条数。0 表示不截断。 */
object ContextLimit {
    fun tail(messages: List<ChatMessage>, limit: Int): List<ChatMessage> {
        if (limit <= 0 || messages.size <= limit) return messages
        return messages.takeLast(limit)
    }
}
