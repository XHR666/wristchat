package io.github.xhr666.wristchat.data

/** Markdown 表格。Markwon 核心包不画表格，这里拆出来单独排。 */
object MdTables {
    class Table(val header: List<String>, val rows: List<List<String>>)

    sealed class Seg {
        class Prose(val text: String) : Seg()
        class Grid(val table: Table) : Seg()
    }

    fun parse(src: String): Table? {
        val parts = split(src.trim())
        val grid = parts.singleOrNull() as? Seg.Grid ?: return null
        return grid.table
    }

    fun split(src: String): List<Seg> {
        if (src.isBlank()) return emptyList()
        val lines = src.split('\n')
        val out = ArrayList<Seg>()
        val prose = StringBuilder()
        fun flush() {
            val text = prose.toString().trim('\n')
            if (text.isNotBlank()) out += Seg.Prose(text)
            prose.clear()
        }
        var i = 0
        var inFence = false
        while (i < lines.size) {
            val trimmed = lines[i].trimStart()
            if (trimmed.startsWith("```")) {
                inFence = !inFence
                prose.append(lines[i]).append('\n')
                i++
                continue
            }
            if (!inFence) {
                val header = lines[i]
                val sep = lines.getOrNull(i + 1)
                if (sep != null && isRow(header) && isSep(sep)) {
                    val head = cells(header)
                    val rows = ArrayList<List<String>>()
                    var j = i + 2
                    while (j < lines.size && isRow(lines[j])) {
                        rows += cells(lines[j])
                        j++
                    }
                    if (head.isNotEmpty()) {
                        flush()
                        out += Seg.Grid(Table(head, rows))
                        i = j
                        continue
                    }
                }
            }
            prose.append(lines[i]).append('\n')
            i++
        }
        flush()
        return out
    }

    private fun isRow(line: String): Boolean = line.trim().startsWith("|") && line.contains('|')

    private val sep = Regex("""^\s*\|?\s*:?-{3,}:?\s*(\|\s*:?-{3,}:?\s*)+\|?\s*$""")

    private fun isSep(line: String): Boolean = sep.matches(line.trim())

    /** 按单元格竖线切分，跳过行内公式 `$...$` / `\(...\)`、行内代码与转义 `\|` 内的竖线。 */
    private fun cells(line: String): List<String> {
        val raw = line.trim().let { s ->
            val a = if (s.startsWith("|")) s.substring(1) else s
            if (a.endsWith("|") && !a.endsWith("\\|")) a.dropLast(1) else a
        }
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var i = 0
        var inDollar = false
        var inParenMath = false
        var inCode = false
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '\\' && i + 1 < raw.length) {
                val nxt = raw[i + 1]
                if (!inCode && nxt == '(') inParenMath = true
                else if (!inCode && nxt == ')') inParenMath = false
                else if (!inCode && !inDollar && !inParenMath && nxt == '|') {
                    cur.append('|')
                    i += 2
                    continue
                }
                cur.append(ch).append(nxt)
                i += 2
                continue
            }
            if (ch == '`' && !inDollar && !inParenMath) {
                inCode = !inCode
                cur.append(ch)
                i++
                continue
            }
            if (ch == '$' && !inCode && !inParenMath) {
                if (raw.startsWith("$$", i)) {
                    inDollar = !inDollar
                    cur.append("$$")
                    i += 2
                    continue
                }
                inDollar = !inDollar
                cur.append(ch)
                i++
                continue
            }
            if (ch == '|' && !inDollar && !inParenMath && !inCode) {
                out += cur.toString().trim()
                cur.clear()
                i++
                continue
            }
            cur.append(ch)
            i++
        }
        out += cur.toString().trim()
        return out
    }
}
