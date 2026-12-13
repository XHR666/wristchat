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
        while (i < lines.size) {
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
            prose.append(lines[i]).append('\n')
            i++
        }
        flush()
        return out
    }

    private fun isRow(line: String): Boolean = line.trim().startsWith("|") && line.contains('|')

    private val sep = Regex("""^\s*\|?\s*:?-{3,}:?\s*(\|\s*:?-{3,}:?\s*)+\|?\s*$""")

    private fun isSep(line: String): Boolean = sep.matches(line.trim())

    private fun cells(line: String): List<String> {
        val parts = line.trim().trim('|').split('|')
        return parts.map { it.trim() }
    }
}
