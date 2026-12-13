package io.github.xhr666.wristchat.data

/** 流式回调不要每行都把整段复制一遍。间隔到了才复制。 */
object PartialPace {
    fun due(lastMs: Long, nowMs: Long, gapMs: Long = 80L): Boolean =
        gapMs <= 0L || nowMs - lastMs >= gapMs
}

/** 连接失败后要不要再请求一次。4xx(除了 429)不重试。已经收到正文就不再重试，否则会把同一段再拼一遍。 */
object NetRetry {
    fun again(code: Int, attempt: Int, maxExtra: Int, delivered: Boolean = false): Boolean {
        if (delivered) return false
        if (attempt >= maxExtra) return false
        if (code in 200..299) return false
        if (code in 400..499 && code != 429) return false
        return true
    }

    /** 已经写出正文或思考，才算这次请求开始了。空的 data 行还要重试。 */
    fun sawTokens(line: String): Boolean {
        val ev = SseEvents.parseLine(line) ?: return false
        return ev.content.isNotEmpty() || ev.reasoning.isNotEmpty()
    }
}
