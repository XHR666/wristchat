package io.github.xhr666.wristchat.data

/**
 * mhchem 化学式 `\ce{...}` 与物理量 `\pu{...}` 离线转换器，
 * 将常见化学方程式、可逆箭头、反应条件、离子电荷、气体/沉淀符号与科学计数单位
 * 转成 JLatexMath 可稳定绘制的标准 LaTeX。
 */
object MhChem {
    private val arrowTokens = listOf("<=>", "<-->", "<->", "<=>>", "<<=>", "->", "<-")

    fun formatCe(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty()) return ""
        val out = StringBuilder(s.length + 24)
        var i = 0
        val n = s.length
        while (i < n) {
            // 1. 化学反应箭头（含可选 [上条件][下条件]）
            val matchedArrow = arrowTokens.firstOrNull { s.startsWith(it, i) }
            if (matchedArrow != null) {
                var j = i + matchedArrow.length
                val above = readOptBracket(s, j)?.also { j = it.second }?.first
                val below = readOptBracket(s, j)?.also { j = it.second }?.first
                out.append(renderArrow(matchedArrow, above, below))
                i = j
                continue
            }
            // 2. 独立气体/沉淀符号（前置空白或行首的 `^` 或 `v`，且后接空白/结尾/标点）
            if ((s[i] == '^' || s[i] == 'v') && isStandalonePhaseMarker(s, i)) {
                out.append(if (s[i] == '^') "\\uparrow" else "\\downarrow")
                i++
                continue
            }
            // 3. 水合点 `*` 或独立 `.`
            if (s[i] == '*' && (i == 0 || s[i - 1] != '\\')) {
                out.append("\\cdot ")
                i++
                continue
            }
            // 4. 显式上标电荷：`^2+` / `^2-` / `^+` / `^-` / `^{3+}`
            if (s[i] == '^') {
                val (sup, end) = readChargeSup(s, i + 1)
                if (sup.isNotEmpty()) {
                    out.append("^{").append(sup).append('}')
                    i = end
                    continue
                }
            }
            // 5. 保留已有 LaTeX 命令（如 \Delta, \text{...}）
            if (s[i] == '\\' && i + 1 < n && s[i + 1].isLetter()) {
                var j = i + 1
                while (j < n && s[j].isLetter()) j++
                out.append(s, i, j)
                i = j
                continue
            }
            // 6. 化学式下标数字：紧跟在字母、右括号或右中括号后的数字
            if (s[i].isDigit()) {
                val prev = if (i > 0) s[i - 1] else ' '
                val isSub = prev.isLetter() || prev == ')' || prev == ']' || prev == '}'
                var j = i
                while (j < n && s[j].isDigit()) j++
                val digits = s.substring(i, j)
                // 检查紧随的电荷（如 Fe2+ -> Fe^{2+}, NH4+ -> NH_{4}^{+}）
                if (isSub && j < n && (s[j] == '+' || s[j] == '-') && isTokenBoundary(s, j + 1)) {
                    // 单离子电荷：例如 H+ 在下方处理；这里是紧接数字后的 +/-（如 NH4+ -> 下标4+上标+）
                    out.append("_{").append(digits).append("}^{").append(s[j]).append('}')
                    i = j + 1
                    continue
                }
                if (isSub) {
                    out.append("_{").append(digits).append('}')
                } else {
                    out.append(digits)
                }
                i = j
                continue
            }
            // 7. 隐式末尾单电荷：如 `OH-`、`H+`、`e-`（紧贴字母或右括号且后接边界）
            if ((s[i] == '+' || s[i] == '-') && i > 0 &&
                (s[i - 1].isLetter() || s[i - 1] == ')') &&
                isTokenBoundary(s, i + 1)
            ) {
                out.append("^{").append(s[i]).append('}')
                i++
                continue
            }
            out.append(s[i])
            i++
        }
        return out.toString()
    }

    fun formatPu(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty()) return ""
        val parts = s.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val formatted = parts.map { token -> formatPuToken(token) }
        return formatted.joinToString("\\ ")
    }

    private fun formatPuToken(token: String): String {
        // 科学计数法：6.02e23 / 1.5E-3 / -2.5e+4
        val sci = Regex("""^([+-]?\d+(?:\.\d+)?)[eE]([+-]?\d+)$""").matchEntire(token)
        if (sci != null) {
            return "${sci.groupValues[1]} \\times 10^{${sci.groupValues[2]}}"
        }
        // 纯数值
        if (Regex("""^[+-]?\d+(?:\.\d+)?$""").matches(token)) return token
        // 单位（含斜杠与指数，如 kJ/mol, mol^-1, m/s^2）
        val out = StringBuilder()
        var i = 0
        val n = token.length
        while (i < n) {
            when {
                token[i] == '^' -> {
                    val (exp, end) = readExponent(token, i + 1)
                    out.append("^{").append(exp).append('}')
                    i = end
                }
                token[i].isLetter() -> {
                    var j = i
                    while (j < n && token[j].isLetter()) j++
                    out.append("\\mathrm{").append(token, i, j).append('}')
                    i = j
                }
                token[i] == '*' -> {
                    out.append("\\cdot ")
                    i++
                }
                else -> {
                    out.append(token[i])
                    i++
                }
            }
        }
        return out.toString()
    }

    private fun readExponent(s: String, start: Int): Pair<String, Int> {
        if (start >= s.length) return "" to start
        if (s[start] == '{') {
            val br = LatexBodies.readBrace(s, start)
            if (br != null) return br
        }
        var j = start
        if (j < s.length && (s[j] == '+' || s[j] == '-')) j++
        while (j < s.length && s[j].isDigit()) j++
        if (j == start && j < s.length) j++
        return s.substring(start, j) to j
    }

    private fun readOptBracket(s: String, start: Int): Pair<String, Int>? {
        if (start >= s.length || s[start] != '[') return null
        var depth = 0
        var brace = 0
        val sb = StringBuilder()
        var i = start
        while (i < s.length) {
            val ch = s[i]
            when (ch) {
                '{' -> { brace++; sb.append(ch) }
                '}' -> { if (brace > 0) brace--; sb.append(ch) }
                '[' -> {
                    if (brace == 0) {
                        depth++
                        if (depth > 1) sb.append(ch)
                    } else sb.append(ch)
                }
                ']' -> {
                    if (brace == 0) {
                        depth--
                        if (depth == 0) return sb.toString().trim() to (i + 1)
                        sb.append(ch)
                    } else sb.append(ch)
                }
                else -> sb.append(ch)
            }
            i++
        }
        return null
    }

    private fun formatCond(cond: String): String {
        val t = cond.trim()
        if (t.isEmpty()) return ""
        if (t.contains('\\')) return t
        return formatCe(t)
    }

    private fun renderArrow(arrow: String, above: String?, below: String?): String {
        val a = above?.let { formatCond(it) }.orEmpty()
        val b = below?.let { formatCond(it) }.orEmpty()
        return when (arrow) {
            "->" -> when {
                a.isEmpty() && b.isEmpty() -> "\\rightarrow"
                b.isEmpty() -> "\\xrightarrow{$a}"
                else -> "\\xrightarrow[$b]{$a}"
            }
            "<-" -> when {
                a.isEmpty() && b.isEmpty() -> "\\leftarrow"
                b.isEmpty() -> "\\xleftarrow{$a}"
                else -> "\\xleftarrow[$b]{$a}"
            }
            "<=>", "<=>>", "<<=>" -> when {
                a.isEmpty() && b.isEmpty() -> "\\rightleftharpoons"
                b.isEmpty() -> "\\overset{$a}{\\rightleftharpoons}"
                a.isEmpty() -> "\\underset{$b}{\\rightleftharpoons}"
                else -> "\\overset{$a}{\\underset{$b}{\\rightleftharpoons}}"
            }
            else -> when {
                a.isEmpty() && b.isEmpty() -> "\\leftrightarrow"
                b.isEmpty() -> "\\overset{$a}{\\leftrightarrow}"
                else -> "\\overset{$a}{\\underset{$b}{\\leftrightarrow}}"
            }
        }
    }

    private fun readChargeSup(s: String, start: Int): Pair<String, Int> {
        if (start >= s.length) return "" to start
        if (s[start] == '{') {
            val br = LatexBodies.readBrace(s, start)
            if (br != null) return br
        }
        var j = start
        while (j < s.length && s[j].isDigit()) j++
        if (j < s.length && (s[j] == '+' || s[j] == '-')) {
            j++
            return s.substring(start, j) to j
        }
        if (j > start) return s.substring(start, j) to j
        return "" to start
    }

    private fun isStandalonePhaseMarker(s: String, idx: Int): Boolean {
        val prevOk = idx > 0 && s[idx - 1].isWhitespace()
        if (!prevOk) return false
        return isTokenBoundary(s, idx + 1)
    }

    private fun isTokenBoundary(s: String, idx: Int): Boolean {
        if (idx >= s.length) return true
        val ch = s[idx]
        return ch.isWhitespace() || ch in ",;.)]}+"
    }
}
