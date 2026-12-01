package io.github.xhr666.wristchat.data

/**
 * 工具调用插在思考过程中间,而不是整段思考结束之后另起一块。
 * toolNote 每行是「字符偏移\\t短句」。没有偏移的旧记录接在思考末尾。
 * 思考原文仍单独保存,发给接口的 reasoning_content 不带这些短句。
 */
object ThinkText {
    class Seg(val tool: Boolean, val text: String)

    fun pieces(reasoning: String, toolNote: String, citations: String = ""): List<Seg> {
        if (toolNote.isBlank()) {
            return if (reasoning.isBlank()) emptyList() else listOf(Seg(false, reasoning))
        }
        val marks = mutableListOf<Pair<Int, String>>()
        val tail = mutableListOf<String>()
        for (line in toolNote.lineSequence()) {
            if (line.isBlank()) continue
            val tab = line.indexOf('\t')
            val off = if (tab > 0) line.substring(0, tab).toIntOrNull() else null
            if (off != null && tab < line.lastIndex) marks.add(off to line.substring(tab + 1))
            else tail.add(line)
        }
        val out = mutableListOf<Seg>()
        var cursor = 0
        for ((off, text) in marks.sortedBy { it.first }) {
            val at = off.coerceIn(cursor, reasoning.length)
            val chunk = reasoning.substring(cursor, at).trim('\n')
            if (chunk.isNotBlank()) out.add(Seg(false, chunk))
            if (text.isNotBlank()) out.add(Seg(true, text))
            cursor = at
        }
        val rest = reasoning.substring(cursor.coerceAtMost(reasoning.length)).trim('\n')
        if (rest.isNotBlank()) out.add(Seg(false, rest))
        for (t in tail) if (t.isNotBlank()) out.add(Seg(true, t))
        // 引用只留在思考里。挂到气泡下面会变成「搜索结果出现在当前消息最底下」。
        for (line in citations.lineSequence()) {
            if (line.isBlank()) continue
            if (toolNote.contains(line)) continue
            if (out.any { it.text == line }) continue
            out.add(Seg(true, line))
        }
        return out
    }
}
