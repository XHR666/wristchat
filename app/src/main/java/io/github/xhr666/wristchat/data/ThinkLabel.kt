package io.github.xhr666.wristchat.data

object ThinkLabel {
    fun streaming(seconds: Long): String = "思考中(用时${seconds.coerceAtLeast(0)}秒)"
    fun done(seconds: Long): String =
        if (seconds > 0) "已思考(用时${seconds}秒)" else "已思考"
}

/** 流式内容为空时仍显示已经落库的字，避免重连时气泡变空。 */
object StreamText {
    fun show(saved: String, live: String?, streaming: Boolean): String =
        if (streaming && !live.isNullOrEmpty()) live else saved

    fun elapsed(startedMs: Long, nowMs: Long, priorMs: Long): Long =
        priorMs + (nowMs - startedMs).coerceAtLeast(0L)

    /** 续写返回的是新增的思维链。若已经带上前缀，就不要再拼一次。 */
    fun mergeReason(prior: String, extra: String): String {
        if (extra.isBlank()) return prior
        if (prior.isBlank()) return extra
        if (extra.startsWith(prior)) return extra
        return prior + extra
    }
}
