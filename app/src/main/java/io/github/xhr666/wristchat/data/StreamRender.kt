package io.github.xhr666.wristchat.data

/**
 * 流式输出时,未闭合的 Markdown / LaTeX 分隔符先原样显示,闭合后再交给渲染器。
 * 已闭合的前缀可以排版;从第一个未闭合符号起到末尾都留在 pending。
 */
object StreamRender {
    data class Parts(val ready: String, val pending: String)

    fun split(text: String): Parts {
        val cut = holdFrom(text)
        if (cut >= text.length) return Parts(text, "")
        return Parts(text.substring(0, cut), text.substring(cut))
    }

    private fun holdFrom(text: String): Int {
        var i = 0
        val n = text.length
        while (i < n) {
            if (text[i] == '\\' && i + 1 < n && text[i + 1] == '$') {
                i += 2
                continue
            }
            if (text.startsWith("```", i)) {
                val close = text.indexOf("```", i + 3)
                if (close < 0) return i
                i = close + 3
                continue
            }
            if (text.startsWith("$$", i)) {
                val close = text.indexOf("$$", i + 2)
                if (close < 0) return i
                i = close + 2
                continue
            }
            if (text.startsWith("\\[", i)) {
                val close = text.indexOf("\\]", i + 2)
                if (close < 0) return i
                i = close + 2
                continue
            }
            if (text.startsWith("\\(", i)) {
                val close = text.indexOf("\\)", i + 2)
                if (close < 0) return i
                i = close + 2
                continue
            }
            if (text[i] == '$') {
                // 美元符后紧跟空白不是行内公式起手
                if (i + 1 < n && text[i + 1].isWhitespace()) {
                    i++
                    continue
                }
                val close = findClosingDollar(text, i + 1)
                if (close < 0) return i
                i = close + 1
                continue
            }
            if (text.startsWith("***", i) && isHorizontalRule(text, i)) {
                var end = i
                while (end < n && text[end] != '\n') end++
                i = end
                continue
            }
            if (text.startsWith("**", i)) {
                val close = text.indexOf("**", i + 2)
                if (close < 0) return i
                i = close + 2
                continue
            }
            if (text[i] == '`') {
                val close = text.indexOf('`', i + 1)
                if (close < 0) return i
                i = close + 1
                continue
            }
            i++
        }
        return n
    }

    private fun findClosingDollar(text: String, from: Int): Int {
        var j = from
        while (j < text.length) {
            if (text[j] == '\\' && j + 1 < text.length) {
                j += 2
                continue
            }
            if (text[j] == '$') return j
            j++
        }
        return -1
    }

    private fun isHorizontalRule(text: String, starPos: Int): Boolean {
        var lineStart = starPos
        while (lineStart > 0 && text[lineStart - 1] != '\n') lineStart--
        for (k in lineStart until starPos) {
            if (text[k] != ' ' && text[k] != '\t') return false
        }
        var stars = 0
        var k = starPos
        while (k < text.length && text[k] != '\n') {
            val ch = text[k]
            if (ch == '*') stars++
            else if (ch != ' ' && ch != '\t' && ch != '\r') return false
            k++
        }
        return stars >= 3
    }
}
