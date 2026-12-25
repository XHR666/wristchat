package io.github.xhr666.wristchat.data

/**
 * 长会话分页窗口：冷启动与大历史会话只渲染最近若干条消息，
 * 向上滚动接近窗口顶部时按批增量展开，避免一次构建全部气泡造成冷启动卡顿。
 */
object MessageWindow {
    const val INITIAL = 30
    const val STEP = 30

    /** 取列表末尾最多 [limit] 条并按倒序（第 0 项为最新消息）返回，避免复制整份长列表。 */
    fun <T> sliceLatestReversed(items: List<T>?, limit: Int): List<T> {
        if (items.isNullOrEmpty() || limit <= 0) return emptyList()
        val count = minOf(items.size, limit)
        val out = ArrayList<T>(count)
        var i = items.size - 1
        repeat(count) {
            out += items[i]
            i--
        }
        return out
    }

    fun hiddenCount(total: Int, limit: Int): Int = (total - limit).coerceAtLeast(0)

    fun expand(current: Int, total: Int, step: Int = STEP): Int {
        if (total <= 0) return 0
        return (current + step.coerceAtLeast(1)).coerceAtMost(total)
    }
}
