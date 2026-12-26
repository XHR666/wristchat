package io.github.xhr666.wristchat.data

/**
 * TikZ-cd 交换图离线解析器：
 * 解析 `\begin{tikzcd}...\end{tikzcd}` 网格单元格、可选换行间距 `\\[2em]`、
 * 以及 `\arrow[r/l/d/u, "label", dashed, bend left, from=1-1, to=2-2, ...]`。
 */
object TikzCd {
    data class Cell(val row: Int, val col: Int, val text: String)

    data class Arrow(
        val fromRow: Int,
        val fromCol: Int,
        val toRow: Int,
        val toCol: Int,
        val label: String = "",
        val swapSide: Boolean = false,
        val dashed: Boolean = false,
        val doubleLine: Boolean = false,
        val noHead: Boolean = false,
        val twoHeads: Boolean = false,
        val hook: Boolean = false,
        val bend: Int = 0, // -1 = bend right, 0 = straight, 1 = bend left
    )

    data class Diagram(
        val rows: Int,
        val cols: Int,
        val cells: List<Cell>,
        val arrows: List<Arrow>,
    )

    private val envRegex = Regex("""\\begin\{tikzcd\}(?:\[[^\]]*\])?([\s\S]*?)\\end\{tikzcd\}""")
    private val leadingRowOptRx = Regex("""^\*?\s*\[[^\]]*\]""")
    private val rcCoordRx = Regex("""^(\d+)\s*-\s*(\d+)$""")

    fun parse(src: String): Diagram? {
        val body = envRegex.find(src)?.groupValues?.get(1)?.trim() ?: return null
        if (body.isEmpty()) return null

        val rawRows = splitTopLevel(body, "\\\\")
            .map { leadingRowOptRx.replaceFirst(it.trimStart(), "").trim() }
            .filter { it.isNotEmpty() }
        if (rawRows.isEmpty()) return null

        val cells = ArrayList<Cell>()
        val arrows = ArrayList<Arrow>()
        var maxCols = 0

        rawRows.forEachIndexed { r, rowText ->
            val rawCols = splitTopLevel(rowText, "&")
            if (rawCols.size > maxCols) maxCols = rawCols.size
            rawCols.forEachIndexed { c, cellRaw ->
                val (stripped, arrowSpecs) = extractArrows(cellRaw)
                arrowSpecs.forEach { spec ->
                    parseArrow(r, c, spec)?.let { arrows += it }
                }
                val cleaned = cleanCellText(stripped)
                if (cleaned.isNotEmpty()) {
                    cells += Cell(r, c, cleaned)
                }
            }
        }
        if (cells.isEmpty() && arrows.isEmpty()) return null
        val rows = maxOf(
            (cells.maxOfOrNull { it.row } ?: 0) + 1,
            (arrows.maxOfOrNull { maxOf(it.fromRow, it.toRow) } ?: 0) + 1,
        )
        val cols = maxOf(
            maxCols,
            (arrows.maxOfOrNull { maxOf(it.fromCol, it.toCol) } ?: 0) + 1,
        )
        return Diagram(rows, cols, cells, arrows)
    }

    /** 使用平衡方括号提取单元格中的全部 `\arrow[...]` / `\ar[...]`，避免标签中含嵌套花括号或方括号时提前截断。 */
    private fun extractArrows(cellRaw: String): Pair<String, List<String>> {
        val specs = ArrayList<String>()
        val kept = StringBuilder(cellRaw.length)
        var i = 0
        val n = cellRaw.length
        while (i < n) {
            val tokenLen = when {
                cellRaw.startsWith("\\arrow", i) && (i + 6 >= n || !cellRaw[i + 6].isLetter()) -> 6
                cellRaw.startsWith("\\ar", i) && (i + 3 >= n || !cellRaw[i + 3].isLetter()) -> 3
                else -> 0
            }
            if (tokenLen > 0) {
                var j = i + tokenLen
                while (j < n && cellRaw[j].isWhitespace()) j++
                if (j < n && cellRaw[j] == '[') {
                    val close = findMatchingBracket(cellRaw, j)
                    if (close > j) {
                        specs += cellRaw.substring(j + 1, close)
                        i = close + 1
                        continue
                    }
                }
            }
            kept.append(cellRaw[i])
            i++
        }
        return kept.toString().trim() to specs
    }

    private fun findMatchingBracket(src: String, open: Int): Int {
        var depth = 0
        var brace = 0
        var inQuote = false
        for (i in open until src.length) {
            val ch = src[i]
            when {
                ch == '"' -> inQuote = !inQuote
                !inQuote && ch == '{' -> brace++
                !inQuote && ch == '}' -> if (brace > 0) brace--
                !inQuote && brace == 0 && ch == '[' -> depth++
                !inQuote && brace == 0 && ch == ']' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return -1
    }

    private fun parseArrow(r: Int, c: Int, spec: String): Arrow? {
        val parts = splitArgs(spec)
        if (parts.isEmpty()) return null
        var dr = 0
        var dc = 0
        var fromRow = r
        var fromCol = c
        var explicitTo: Pair<Int, Int>? = null
        var label = ""
        var swap = false
        var dashed = false
        var doubleLine = false
        var noHead = false
        var twoHeads = false
        var hook = false
        var bend = 0
        var hasDir = false

        for (rawPart in parts) {
            val p = rawPart.trim()
            if (p.isEmpty()) continue
            if (!hasDir && p.all { it in "rludRLUD" }) {
                hasDir = true
                for (ch in p.lowercase()) {
                    when (ch) {
                        'r' -> dc++
                        'l' -> dc--
                        'd' -> dr++
                        'u' -> dr--
                    }
                }
                continue
            }
            if (p.startsWith("\"")) {
                val endQ = p.indexOf('"', 1)
                if (endQ > 0) {
                    label = cleanCellText(p.substring(1, endQ))
                    val tail = p.substring(endQ + 1)
                    if (tail.contains("'") || tail.contains("swap")) swap = true
                    continue
                }
            }
            val lower = p.lowercase()
            when {
                lower.startsWith("from=") -> {
                    val m = rcCoordRx.matchEntire(p.substringAfter('=').trim())
                    if (m != null) {
                        fromRow = (m.groupValues[1].toInt() - 1).coerceAtLeast(0)
                        fromCol = (m.groupValues[2].toInt() - 1).coerceAtLeast(0)
                    }
                }
                lower.startsWith("to=") -> {
                    val m = rcCoordRx.matchEntire(p.substringAfter('=').trim())
                    if (m != null) {
                        explicitTo = (m.groupValues[1].toInt() - 1).coerceAtLeast(0) to
                            (m.groupValues[2].toInt() - 1).coerceAtLeast(0)
                    }
                }
                lower.contains("dashed") || lower.contains("dotted") -> dashed = true
                lower.contains("rightarrow") && p.startsWith("R") -> doubleLine = true
                lower == "equal" || lower == "equals" -> { doubleLine = true; noHead = true }
                lower.contains("no head") || lower == "dash" -> noHead = true
                lower.contains("two heads") -> twoHeads = true
                lower.contains("hook") -> hook = true
                lower.contains("bend left") -> bend = 1
                lower.contains("bend right") -> bend = -1
                lower == "swap" || p == "'" -> swap = true
            }
        }
        val tr: Int
        val tc: Int
        if (explicitTo != null) {
            tr = explicitTo.first
            tc = explicitTo.second
            if (tr == fromRow && tc == fromCol) return null
        } else {
            if (!hasDir || (dr == 0 && dc == 0)) return null
            tr = fromRow + dr
            tc = fromCol + dc
        }
        if (tr < 0 || tc < 0) return null
        return Arrow(
            fromRow = fromRow, fromCol = fromCol, toRow = tr, toCol = tc,
            label = label, swapSide = swap, dashed = dashed,
            doubleLine = doubleLine, noHead = noHead, twoHeads = twoHeads,
            hook = hook, bend = bend,
        )
    }

    private fun cleanCellText(raw: String): String {
        var s = raw.trim()
        if (s.startsWith("{") && s.endsWith("}") && s.length >= 2) {
            s = s.substring(1, s.length - 1).trim()
        }
        s = LatexBodies.inlineCe(s)
        s = s.replace("$", "")
        s = LatexBodies.prose(s)
        s = io.github.xhr666.wristchat.ui.chat.Latex.pretty(s)
        // 把常见简单分数 (1)/(2) 收成 1/2 便于交换图单元格显示
        s = Regex("""\((\d+)\)/\((\d+)\)""").replace(s) { "${it.groupValues[1]}/${it.groupValues[2]}" }
        return s.replace(Regex("\\s+"), " ").trim()
    }

    private fun splitTopLevel(src: String, delim: String): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var brace = 0
        var bracket = 0
        var inQuote = false
        var i = 0
        while (i < src.length) {
            if (!inQuote && brace == 0 && bracket == 0 && src.startsWith(delim, i)) {
                out += cur.toString()
                cur.clear()
                i += delim.length
                continue
            }
            val ch = src[i]
            when {
                ch == '"' -> inQuote = !inQuote
                !inQuote && ch == '{' -> brace++
                !inQuote && ch == '}' -> if (brace > 0) brace--
                !inQuote && brace == 0 && ch == '[' -> bracket++
                !inQuote && brace == 0 && ch == ']' -> if (bracket > 0) bracket--
            }
            cur.append(ch)
            i++
        }
        out += cur.toString()
        return out
    }

    private fun splitArgs(spec: String): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var inQuote = false
        var brace = 0
        for (ch in spec) {
            when {
                ch == '"' -> { inQuote = !inQuote; cur.append(ch) }
                !inQuote && ch == '{' -> { brace++; cur.append(ch) }
                !inQuote && ch == '}' -> { if (brace > 0) brace--; cur.append(ch) }
                !inQuote && brace == 0 && ch == ',' -> {
                    out += cur.toString()
                    cur.clear()
                }
                else -> cur.append(ch)
            }
        }
        if (cur.isNotEmpty()) out += cur.toString()
        return out
    }
}
