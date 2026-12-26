package io.github.xhr666.wristchat.data

/** 从回复里抽出公式正文，并把 JLatexMath 容易整段失败的命令收成它能画的形式。 */
object LatexBodies {
    private val envNames = listOf(
        "tikzpicture", "axis",
        "tabular*", "tabular", "table*", "table",
        "equation*", "equation",
        "align*", "align", "aligned",
        "gather*", "gather", "cases", "array",
        "matrix", "pmatrix", "bmatrix",
    )

    /** 结束符必须和开始符同名。共享一个结束列表时，`\\end{axis}` 会把 `tikzpicture` 提前截断。 */
    private val math = Regex(buildString {
        envNames.forEachIndexed { i, name ->
            if (i > 0) append('|')
            val q = Regex.escape(name)
            append("""\\begin\{""").append(q).append("""\}(?:\[[^\]]*\])?[\s\S]*?\\end\{""").append(q).append("""\}""")
        }
        append("""|\\chemfig\s*(?:\[[^\]]*\])?\s*\{(?:[^{}]|\{[^{}]*\})*\}""")
        append("""|\\(?:boxed|fbox)\s*\{(?:[^{}]|\{[^{}]*\})*\}""")
        append("""|\\(?:draw|fill|path|node)\b[^;]*;(?:\s*\\(?:draw|fill|path|node)\b[^;]*;)*""")
        append("""|\$\$[\s\S]+?\$\$|\\\[[\s\S]+?\\\]|\\\([\s\S]+?\\\)|(?<!\$)\$(?!\$)[^\$\n]+?\$(?!\$)""")
    })

    sealed class Block {
        data class Md(val text: String) : Block()
        data class Math(val body: String) : Block()
    }

    class Laid(val blocks: List<Block>, val pending: String)

    fun extract(src: String): List<String> = ranges(src).map { it.second }

    fun ranges(src: String): List<Pair<IntRange, String>> {
        val text = normalize(src)
        val found = math.findAll(text).map { it.range to unwrap(it.value).trim() }.toList()
        if (found.isNotEmpty()) return found
        return bareLines(text)
    }

    /**
     * 模型有时把命令写成两个反斜杠。偶数个、并且后面是字母或括号时，对半收成命令。
     * 换行 `\\` 后面不是字母，必须留着，否则矩阵和 align 会画失败。
     */
    private val rowBreakSpacingRx = Regex("""^\[[+-]?\d+(?:\.\d+)?\s*(?:em|ex|pt|px|cm|mm|in|bp|pc|dd|cc|sp)\]""")

    fun normalize(src: String): String {
        val hasDoubleCloseParen = src.contains("\\\\)")
        val sb = StringBuilder(src.length)
        var i = 0
        while (i < src.length) {
            if (src[i] == '\\') {
                var j = i
                while (j < src.length && src[j] == '\\') j++
                val count = j - i
                val next = src.getOrNull(j)
                val isRowBreakBracket = count == 2 && next == '[' &&
                    rowBreakSpacingRx.containsMatchIn(src.substring(j, (j + 24).coerceAtMost(src.length)))
                val isPlainParenAfterBreak = count == 2 && next == '(' && !hasDoubleCloseParen
                val command = next != null &&
                    !isRowBreakBracket &&
                    !isPlainParenAfterBreak &&
                    (next.isLetter() || next == '[' || next == ']' || next == '(' || next == ')')
                if (command && count >= 2 && count % 2 == 0) repeat(count / 2) { sb.append('\\') }
                else repeat(count) { sb.append('\\') }
                i = j
            } else {
                sb.append(src[i])
                i++
            }
        }
        return sb.toString().replace("\\dfrac", "\\frac").replace("\\tfrac", "\\frac")
    }

    /** 去掉文档脚手架和 LaTeX/TikZ 代码围栏；保留普通编程代码块与行内代码。 */
    fun forDisplay(src: String): String {
        val (heldVerb, verbs) = holdVerb(normalize(src))
        val (heldCode, codes) = holdNonLatexCode(heldVerb)
        var s = heldCode
        s = s.lineSequence().filterNot { isScaffold(it.trim()) }.joinToString("\n")
        s = prose(s)
        s = slides(s)
        s = schemes(s)
        s = braceFrac(s)
        s = stripSetup(s)
        s = replaceCe(s)
        s = replacePu(s)
        s = replaceSi(s)
        s = tables(s)
        s = restoreCode(s, codes)
        return restoreVerb(s, verbs).trim()
    }

    private fun holdNonLatexCode(src: String): Pair<String, List<String>> {
        val kept = ArrayList<String>()
        val out = StringBuilder(src.length)
        var i = 0
        while (i < src.length) {
            if (src.startsWith("```", i)) {
                val nl = src.indexOf('\n', i + 3)
                val close = if (nl >= 0) src.indexOf("```", nl + 1) else src.indexOf("```", i + 3)
                if (close >= 0) {
                    val lang = if (nl >= 0 && nl < close) src.substring(i + 3, nl).trim().lowercase() else ""
                    val inner = if (nl >= 0 && nl < close) src.substring(nl + 1, close) else src.substring(i + 3, close)
                    if (isLatexFence(lang, inner)) {
                        out.append(inner)
                    } else {
                        val n = kept.size
                        kept += src.substring(i, close + 3)
                        out.append("\uE002").append(n).append("\uE003")
                    }
                    i = close + 3
                    continue
                }
            }
            if (src[i] == '`' && !src.startsWith("```", i)) {
                val close = src.indexOf('`', i + 1)
                if (close > i && !src.substring(i + 1, close).contains('\n')) {
                    val n = kept.size
                    kept += src.substring(i, close + 1)
                    out.append("\uE002").append(n).append("\uE003")
                    i = close + 1
                    continue
                }
            }
            out.append(src[i])
            i++
        }
        return out.toString() to kept
    }

    private fun restoreCode(src: String, kept: List<String>): String =
        Regex("""\uE002(\d+)\uE003""").replace(src) { m ->
            kept.getOrElse(m.groupValues[1].toInt()) { "" }
        }

    private fun isLatexFence(lang: String, inner: String): Boolean {
        if (lang in setOf("latex", "tex", "tikz", "math", "pgfplots", "chemfig", "tikzcd", "tikz-cd", "circuitikz")) return true
        if (lang.isNotEmpty()) return false
        val t = inner.trimStart()
        return t.startsWith("\\documentclass") || t.startsWith("\\begin{") ||
            t.startsWith("\\chemfig") || t.startsWith("\\draw") ||
            t.startsWith("\\boxed") || t.startsWith("\\fbox") ||
            t.startsWith("$$") || t.startsWith("\\[")
    }

    /** `\verb|...|` 里的内容是举例，不能再当成命令拆掉。 */
    fun holdVerb(src: String): Pair<String, List<String>> {
        val kept = ArrayList<String>()
        val out = Regex("""\\verb\*?([^a-zA-Z\s])([\s\S]*?)\1""").replace(src) {
            val n = kept.size
            kept += it.groupValues[2]
            "\uE000$n\uE001"
        }
        return out to kept
    }

    fun restoreVerb(src: String, kept: List<String>): String =
        Regex("""\uE000(\d+)\uE001""").replace(src) { m ->
            kept.getOrElse(m.groupValues[1].toInt()) { "" }
        }

    /** 整段方框里是纯文字（尤其是中文、不含复杂公式或 Markdown）时返回纯文字；混合内容交由富文本方框。 */
    fun boxText(src: String): String? {
        val inner = unwrapBox(src) ?: return null
        if (inner.contains("**") || inner.contains("$") || inner.contains("\\(") || inner.contains("\\[")) return null
        if (Regex("""\\(?:frac|sqrt|sum|int|prod|lim|begin|chemfig|draw|addplot|alpha|beta|gamma|delta|pi|theta|pm|times|cdot|leq|geq|neq)\b""").containsMatchIn(inner)) {
            return null
        }
        val text = Regex("""\\text\*?\{([^{}]*)\}""").replace(inner) { it.groupValues[1] }
            .replace(Regex("""\\[a-zA-Z]+"""), "")
            .replace("{", "")
            .replace("}", "")
            .trim()
        if (text.isEmpty()) return null
        val words = inner.contains("\\text") || text.any { it.code in 0x4E00..0x9FFF }
        return if (words) text else null
    }

    private fun schemes(src: String): String {
        // 保护 tikzcd / tikzpicture / circuitikz 环境，避免全局删除 chemfig \arrow 时误删交换图箭头
        val held = ArrayList<String>()
        val protectedEnvRx = Regex("""\\begin\{(tikzcd|tikzpicture|circuitikz)\}[\s\S]*?\\end\{\1\}""")
        var s = protectedEnvRx.replace(src) { m ->
            val idx = held.size
            held += m.value
            "\uE004$idx\uE005"
        }
        s = s.replace(Regex("""\\schemestart\b"""), "\n")
        s = s.replace(Regex("""\\schemestop\b"""), "\n")
        s = s.replace(Regex("""\\\+"""), "\n+\n")
        s = s.replace(Regex("""\\begin\{(?:center|figure|flushleft|flushright)\}(?:\[[^\]]*\])?"""), "")
        s = s.replace(Regex("""\\end\{(?:center|figure|flushleft|flushright)\}"""), "")
        s = dropBracedCommand(s, "arrow")
        return Regex("""\uE004(\d+)\uE005""").replace(s) { m ->
            held.getOrElse(m.groupValues[1].toInt()) { "" }
        }
    }

    private fun dropBracedCommand(src: String, cmd: String): String {
        val token = "\\$cmd"
        val out = StringBuilder()
        var i = 0
        while (i < src.length) {
            if (src.startsWith(token, i) && (i + token.length >= src.length || !src[i + token.length].isLetter())) {
                var j = i + token.length
                while (j < src.length && (src[j].isWhitespace() || src[j] == '*')) j++
                while (j < src.length && src[j] == '[') {
                    val end = src.indexOf(']', j + 1)
                    if (end < 0) break
                    j = end + 1
                }
                while (j < src.length && src[j].isWhitespace()) j++
                if (j < src.length && src[j] == '{') {
                    val brace = readBrace(src, j)
                    if (brace != null) {
                        out.append('\n')
                        i = brace.second
                        continue
                    }
                }
                out.append('\n')
                i = j
                continue
            }
            out.append(src[i])
            i++
        }
        return out.toString()
    }

    /** 公式单独成块，前后的文字不能留在同一块里。 */
    fun layout(src: String): Laid {
        val parts = StreamRender.split(forDisplay(src))
        return Laid(blocksReady(parts.ready), parts.pending)
    }

    fun blocksReady(text: String): List<Block> {
        if (text.isBlank()) return emptyList()
        val found = ranges(text)
        if (found.isEmpty()) return listOf(Block.Md(text.trim()))
        val out = ArrayList<Block>()
        var i = 0
        for ((range, body) in found) {
            if (range.first > i) {
                val md = text.substring(i, range.first).trim('\n')
                if (md.isNotBlank()) out += Block.Md(md)
            }
            if (body.isNotBlank()) out += Block.Math(body)
            i = range.last + 1
        }
        if (i < text.length) {
            val md = text.substring(i).trim('\n')
            if (md.isNotBlank()) out += Block.Md(md)
        }
        return out
    }

    /** `\section{标题}` 这类结构命令不是公式。保留粗斜体语义，避免破坏方框内 Markdown/LaTeX 混排。 */
    fun prose(src: String): String {
        var s = src
        s = s.replace(Regex("""\\begin\{(?:itemize|enumerate|description)\}"""), "")
        s = s.replace(Regex("""\\end\{(?:itemize|enumerate|description)\}"""), "")
        s = Regex("""\\(?:sub)*section\*?\{([^{}]*)\}""").replace(s) { "\n${it.groupValues[1]}\n" }
        s = Regex("""\\textrm\{([^{}]*)\}""").replace(s) { it.groupValues[1] }
        s = s.replace(Regex("""\\item\s*"""), "\n• ")
        return s
    }

    /** `\ce{2H2O}` 与完整 mhchem 化学式收成公式库可稳定绘制的 LaTeX。 */
    fun chem(body: String): String = MhChem.formatCe(body)

    /** 展开 `\pu{...}` 物理量与单位（行内包 `$...$`，公式内直接替换）。 */
    fun replacePu(src: String): String {
        val out = StringBuilder()
        var i = 0
        var math = 0
        while (i < src.length) {
            if (src.startsWith("\\pu{", i)) {
                val brace = readBrace(src, i + 3)
                if (brace == null) {
                    out.append(src[i])
                    i++
                    continue
                }
                val body = MhChem.formatPu(brace.first)
                if (math == 0) out.append('$').append(body).append('$') else out.append(body)
                i = brace.second
                continue
            }
            if (src.startsWith("$$", i)) {
                math = if (math == 0) 2 else 0
                out.append("$$")
                i += 2
                continue
            }
            if (src.startsWith("\\\\", i)) {
                out.append("\\\\")
                i += 2
                continue
            }
            if (src.startsWith("\\[", i) || src.startsWith("\\(", i)) {
                math++
                out.append(src, i, i + 2)
                i += 2
                continue
            }
            if (src.startsWith("\\]", i) || src.startsWith("\\)", i)) {
                if (math > 0) math--
                out.append(src, i, i + 2)
                i += 2
                continue
            }
            if (src[i] == '$') {
                math = if (math == 0) 1 else math - 1
                out.append('$')
                i++
                continue
            }
            out.append(src[i])
            i++
        }
        return out.toString()
    }

    /**
     * 行内的 `\ce` 收成 `$...$`，公式内部的只换成下标，不再套一层美元符。
     * 套在 `\[...\]` 里面会让公式库把美元符当成语法错误，整段退回纯文本。
     */
    fun replaceCe(src: String): String {
        val out = StringBuilder()
        var i = 0
        var math = 0
        while (i < src.length) {
            if (src.startsWith("\\ce{", i)) {
                val open = i + 3
                val brace = readBrace(src, open)
                if (brace == null) {
                    out.append(src[i])
                    i++
                    continue
                }
                val body = chem(brace.first)
                if (math == 0) out.append('$').append(body).append('$') else out.append(body)
                i = brace.second
                continue
            }
            if (src.startsWith("$$", i)) {
                math = if (math == 0) 2 else 0
                out.append("$$")
                i += 2
                continue
            }
            if (src.startsWith("\\\\", i)) {
                out.append("\\\\")
                i += 2
                continue
            }
            if (src.startsWith("\\[", i) || src.startsWith("\\(", i)) {
                math++
                out.append(src, i, i + 2)
                i += 2
                continue
            }
            if (src.startsWith("\\]", i) || src.startsWith("\\)", i)) {
                if (math > 0) math--
                out.append(src, i, i + 2)
                i += 2
                continue
            }
            if (src[i] == '$') {
                math = if (math == 0) 1 else math - 1
                out.append('$')
                i++
                continue
            }
            out.append(src[i])
            i++
        }
        return out.toString()
    }

    fun inlineCe(src: String): String {
        var s = src
        s = rewriteBraced(s, "ce") { chem(it) }
        s = rewriteBraced(s, "pu") { MhChem.formatPu(it) }
        return s
    }

    fun isScaffold(line: String): Boolean {
        if (line.startsWith("%")) return true
        return line.startsWith("\\documentclass") || line.startsWith("\\usepackage") ||
            line.startsWith("\\begin{document}") || line.startsWith("\\end{document}") ||
            line.startsWith("\\maketitle") || line.startsWith("\\title") ||
            line.startsWith("\\author") || line.startsWith("\\date")
    }

    /**
     * 公式模式会丢掉两个词之间的普通空格（如 `kJ mol`）。
     * 只在相邻字母/数字词之间改为强制空格，避免在 `^`、`_`、`\left`、`\sqrt` 或运算符旁插入 `\ ` 破坏语法。
     */
    fun visibleSpaces(src: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < src.length) {
            if (src[i] == '\\') {
                val start = i
                i++
                if (i < src.length && src[i].isLetter()) {
                    while (i < src.length && src[i].isLetter()) i++
                    out.append(src, start, i)
                } else if (i < src.length) {
                    out.append(src, start, i + 1)
                    i++
                } else {
                    out.append('\\')
                }
                continue
            }
            if (src[i] == ' ' || src[i] == '\t') {
                val start = i
                var n = 0
                while (i < src.length && (src[i] == ' ' || src[i] == '\t')) {
                    n++
                    i++
                }
                val prev = if (start > 0) src[start - 1] else null
                val next = if (i < src.length) src[i] else null
                val prevIsCmd = isEndOfTexCommand(src, start - 1)
                val betweenWords = prev != null && next != null &&
                    !prevIsCmd &&
                    (prev.isLetterOrDigit() || prev == ')') &&
                    (next.isLetterOrDigit() || next == '(')
                if (betweenWords) {
                    repeat(n.coerceAtMost(4)) { out.append("\\ ") }
                } else {
                    out.append(' ')
                }
                continue
            }
            out.append(src[i])
            i++
        }
        return out.toString()
    }

    private fun isEndOfTexCommand(src: String, idx: Int): Boolean {
        if (idx < 0 || !src[idx].isLetter()) return false
        var k = idx
        while (k > 0 && src[k - 1].isLetter()) k--
        return k > 0 && src[k - 1] == '\\'
    }

    /** 绘制时按这个顺序试。对齐符 `&` 和 aligned 环境是 JLatexMath 整段失败的常见原因。 */
    fun attempts(body: String): List<String> {
        val clean = braceFrac(body.trim())
        val raw = visibleSpaces(clean)
        if (raw.isEmpty()) return emptyList()
        val ce = inlineCe(raw)
        val cleanCe = inlineCe(clean)
        val uni = unicodeMath(ce)
        val noAmp = ce.replace("&", "")
        val soft = soften(noAmp)
        val flat = soft.replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
        val array = flat
            .replace("\\begin{aligned}", "\\begin{array}{l}")
            .replace("\\end{aligned}", "\\end{array}")
        val plain = safe(clean)
        return listOf(raw, clean, uni, ce, cleanCe, noAmp, soft, flat, array, plain)
            .map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    /**
     * 最后一试：去掉公式库不认识的命令和汉字，留下分式、上下标和希腊字母。
     * 未知字符会让整段公式失败，界面就只能显示纯文本。
     */
    fun safe(body: String): String {
        var s = unicodeMath(inlineCe(body))
        s = s.replace(Regex("""\\(?:begin|end)\{[^}]*\}"""), " ")
        s = s.replace("&", " ")
        s = s.replace(Regex("""\\(?:left|right|bigl|bigr|Bigl|Bigr|biggl|biggr|Biggl|Biggr|big|Big|bigg|Bigg)\s*"""), "")
        s = s.replace(Regex("""\\(?:displaystyle|textstyle|scriptstyle|scriptscriptstyle|limits|nolimits)\b"""), "")
        for (cmd in listOf("mathrm", "mathbf", "mathit", "mathsf", "mathtt", "text", "mbox", "operatorname", "boldsymbol", "bm", "textbf", "textit", "textrm", "pu", "unit")) {
            s = unwrapCmd(s, cmd)
        }
        s = unwrapTwo(s, "SI")
        s = unwrapTwo(s, "qty")
        s = dropColor(s)
        s = s.replace(Regex("""\\[,;:! ]"""), " ")
        s = s.replace("\\\\", " ")
        s = peelUnknown(s)
        return s.replace(Regex("\\s+"), " ").trim()
    }

    private val keep = setOf(
        "frac", "dfrac", "tfrac", "sqrt", "sum", "prod", "int", "iint", "oint", "lim",
        "sin", "cos", "tan", "log", "ln", "exp", "min", "max",
        "alpha", "beta", "gamma", "delta", "epsilon", "zeta", "eta", "theta", "iota", "kappa",
        "lambda", "mu", "nu", "xi", "pi", "rho", "sigma", "tau", "phi", "chi", "psi", "omega",
        "Gamma", "Delta", "Theta", "Lambda", "Xi", "Pi", "Sigma", "Phi", "Psi", "Omega",
        "times", "cdot", "div", "pm", "mp", "leq", "geq", "neq", "approx", "equiv", "infty",
        "partial", "nabla", "in", "subset", "cup", "cap", "forall", "exists",
        "to", "rightarrow", "leftarrow", "Rightarrow", "Leftarrow", "leftrightarrow",
        "circ", "ominus", "oplus", "otimes", "cdot", "ldots", "cdots", "dots",
        "overline", "underline", "hat", "bar", "vec", "binom", "over",
        "quad", "qquad", "boxed", "fbox",
    )

    private fun unicodeMath(src: String): String {
        val map = listOf(
            "Δ" to "\\Delta ", "Θ" to "\\Theta ", "θ" to "\\theta ", "α" to "\\alpha ", "β" to "\\beta ",
            "γ" to "\\gamma ", "δ" to "\\delta ", "ε" to "\\epsilon ", "λ" to "\\lambda ", "μ" to "\\mu ",
            "π" to "\\pi ", "σ" to "\\sigma ", "φ" to "\\phi ", "ω" to "\\omega ", "Σ" to "\\Sigma ",
            "Ω" to "\\Omega ", "→" to "\\rightarrow ", "←" to "\\leftarrow ", "⇒" to "\\Rightarrow ",
            "−" to "-", "·" to "\\cdot ", "×" to "\\times ", "°" to "^{\\circ}",
        )
        var s = src
        for ((u, t) in map) s = s.replace(u, t)
        val out = StringBuilder(s.length)
        for (ch in s) if (ch.code < 128) out.append(ch)
        return out.toString()
    }

    private fun peelUnknown(src: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < src.length) {
            if (src[i] == '\\' && i + 1 < src.length && src[i + 1].isLetter()) {
                var j = i + 1
                while (j < src.length && src[j].isLetter()) j++
                val name = src.substring(i + 1, j)
                if (name in keep) {
                    out.append(src, i, j)
                    i = j
                } else {
                    i = j
                    while (i < src.length && src[i].isWhitespace()) i++
                    if (i < src.length && src[i] == '{') {
                        val (inner, end) = readBrace(src, i) ?: break
                        out.append(inner)
                        i = end
                    }
                }
            } else {
                out.append(src[i])
                i++
            }
        }
        return out.toString()
    }

    private fun unwrapCmd(src: String, cmd: String): String {
        val token = "\\$cmd"
        val out = StringBuilder()
        var i = 0
        while (i < src.length) {
            if (src.startsWith(token, i)) {
                val after = i + token.length
                if (after < src.length && src[after].isLetter()) {
                    out.append(src[i])
                    i++
                    continue
                }
                var j = after
                while (j < src.length && src[j].isWhitespace()) j++
                if (j < src.length && src[j] == '{') {
                    val brace = readBrace(src, j)
                    if (brace != null) {
                        out.append(brace.first)
                        i = brace.second
                        continue
                    }
                }
                i = after
                continue
            }
            out.append(src[i])
            i++
        }
        return out.toString()
    }

    private fun unwrapTwo(src: String, cmd: String): String {
        val token = "\\$cmd"
        var s = src
        while (true) {
            val idx = s.indexOf(token)
            if (idx < 0) return s
            var i = idx + token.length
            while (i < s.length && s[i].isWhitespace()) i++
            val first = if (i < s.length && s[i] == '{') readBrace(s, i) else null
            if (first == null) {
                s = s.removeRange(idx, idx + token.length)
                continue
            }
            var k = first.second
            while (k < s.length && s[k].isWhitespace()) k++
            val second = if (k < s.length && s[k] == '{') readBrace(s, k) else null
            val text = if (second != null) first.first + " " + second.first else first.first
            val end = second?.second ?: first.second
            s = s.substring(0, idx) + text + s.substring(end)
        }
    }

    private fun dropColor(src: String): String {
        var s = src
        for (cmd in listOf("\\textcolor", "\\colorbox", "\\color")) {
            while (true) {
                val idx = s.indexOf(cmd)
                if (idx < 0) break
                var i = idx + cmd.length
                while (i < s.length && s[i].isWhitespace()) i++
                if (i < s.length && s[i] == '{') {
                    val brace = readBrace(s, i) ?: break
                    i = brace.second
                }
                while (i < s.length && s[i].isWhitespace()) i++
                if (cmd != "\\color" && i < s.length && s[i] == '{') {
                    val brace = readBrace(s, i) ?: break
                    s = s.substring(0, idx) + brace.first + s.substring(brace.second)
                } else {
                    s = s.removeRange(idx, i)
                }
            }
        }
        return s
    }

    internal fun readBrace(src: String, open: Int): Pair<String, Int>? {
        if (open >= src.length || src[open] != '{') return null
        var depth = 0
        val inner = StringBuilder()
        var j = open
        while (j < src.length) {
            val ch = src[j]
            if (ch == '{') {
                depth++
                if (depth > 1) inner.append(ch)
            } else if (ch == '}') {
                depth--
                if (depth == 0) return inner.toString() to (j + 1)
                inner.append(ch)
            } else inner.append(ch)
            j++
        }
        return null
    }

    fun prepare(body: String): String {
        val soft = soften(body).replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
        return soft
    }

    private fun bareLines(text: String): List<Pair<IntRange, String>> {
        val out = ArrayList<Pair<IntRange, String>>()
        var at = 0
        for (line in text.split('\n')) {
            val t = line.trim()
            if (isBare(t) && !isScaffold(t)) out += (at until at + line.length) to prepare(t)
            at += line.length + 1
        }
        return out
    }

    private fun isBare(line: String): Boolean {
        if (line.length < 3 || line.any { it.code in 0x4E00..0x9FFF }) return false
        if (!line.contains('\\')) return false
        return line.contains('=') || line.contains('^') || line.contains('{') || line.contains('_')
    }

    fun soften(body: String): String = body
        .replace(Regex("""\\operatorname\{([^}]*)\}"""), "\\mathrm{$1}")
        .replace(Regex("""\\text\{([^}]*)\}"""), "$1")
        .replace(Regex("""\\(?:label|tag|nonumber)\{[^}]*\}"""), "")
        .replace("\\begin{align*}", "\\begin{aligned}")
        .replace("\\end{align*}", "\\end{aligned}")
        .replace("\\begin{align}", "\\begin{aligned}")
        .replace("\\end{align}", "\\end{aligned}")
        .replace(Regex("""\\begin\{equation\*?\}"""), "")
        .replace(Regex("""\\end\{equation\*?\}"""), "")
        .trim()

    private fun unwrap(raw: String): String = when {
        raw.startsWith("$$") && raw.endsWith("$$") && raw.length >= 4 -> raw.substring(2, raw.length - 2)
        raw.startsWith("\\[") && raw.endsWith("\\]") && raw.length >= 4 -> raw.substring(2, raw.length - 2)
        raw.startsWith("\\(") && raw.endsWith("\\)") && raw.length >= 4 -> raw.substring(2, raw.length - 2)
        raw.startsWith("$") && raw.endsWith("$") -> raw.substring(1, raw.length - 1)
        else -> raw
    }

    /** `\frac12`、`\frac{a}b` 收成带花括号的参数，否则分数线经常画不出来。 */
    fun braceFrac(src: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < src.length) {
            if (src.startsWith("\\frac", i) && (i + 5 >= src.length || !src[i + 5].isLetter())) {
                var j = i + 5
                while (j < src.length && src[j].isWhitespace()) j++
                val a = readAtom(src, j)
                if (a != null) {
                    var k = a.second
                    while (k < src.length && src[k].isWhitespace()) k++
                    val b = readAtom(src, k)
                    if (b != null) {
                        out.append("\\frac{").append(a.first).append("}{").append(b.first).append("}")
                        i = b.second
                        continue
                    }
                }
            }
            out.append(src[i])
            i++
        }
        return out.toString()
    }

    /** 整段就是 `\boxed{...}` / `\fbox{...}` / `\framebox{...}` 时返回里面的内容。夹在别的式子中间则不是外框。 */
    fun unwrapBox(src: String): String? {
        val t = src.trim()
        val token = when {
            t.startsWith("\\boxed") -> "\\boxed"
            t.startsWith("\\fbox") -> "\\fbox"
            t.startsWith("\\framebox") -> "\\framebox"
            else -> return null
        }
        var i = token.length
        if (i < t.length && t[i].isLetter()) return null
        while (i < t.length && t[i].isWhitespace()) i++
        while (i < t.length && t[i] == '[') {
            val end = t.indexOf(']', i + 1)
            if (end < 0) return null
            i = end + 1
            while (i < t.length && t[i].isWhitespace()) i++
        }
        val brace = readBrace(t, i) ?: return null
        if (brace.second != t.length) return null
        return brace.first
    }

    private fun readAtom(src: String, i: Int): Pair<String, Int>? {
        if (i >= src.length) return null
        if (src[i] == '{') {
            val brace = readBrace(src, i) ?: return null
            return brace.first to brace.second
        }
        if (src[i].isLetterOrDigit()) return src[i].toString() to (i + 1)
        return null
    }

    /** beamer 的页、块和标题收成正文。主题命令不是公式。 */
    private fun slides(src: String): String {
        var s = src
        s = s.replace(Regex("""\\begin\{frame\}(?:<[^>]*>)?(?:\[[^\]]*\])?"""), "")
        s = s.replace(Regex("""\\end\{frame\}"""), "")
        s = s.replace(Regex("""\\begin\{(?:alertblock|exampleblock|block)\}\{([^{}]*)\}"""), "\n$1\n")
        s = s.replace(Regex("""\\end\{(?:alertblock|exampleblock|block)\}"""), "")
        s = s.replace(Regex("""\\begin\{columns\}(?:\[[^\]]*\])?"""), "")
        s = s.replace(Regex("""\\end\{columns\}"""), "")
        s = s.replace(Regex("""\\column(?:<[^>]*>)?(?:\[[^\]]*\])?\{[^}]*\}"""), "")
        s = liftBraced(s, "frametitle")
        s = liftBraced(s, "framesubtitle")
        for (cmd in listOf("usetheme", "usecolortheme", "useinnertheme", "useoutertheme", "setbeamerfont", "setbeamertemplate", "setbeamercolor")) {
            s = dropBraced(s, cmd)
        }
        s = s.replace(Regex("""\\(?:pause|onslide)(?:<[^>]*>)?\b"""), "")
        s = unwrapOverlay(s, "only")
        s = unwrapOverlay(s, "visible")
        s = unwrapOverlay(s, "uncover")
        s = unwrapOverlay(s, "alert")
        return s
    }

    private fun unwrapOverlay(src: String, cmd: String): String {
        val token = "\\$cmd"
        val out = StringBuilder()
        var i = 0
        while (i < src.length) {
            if (src.startsWith(token, i) && (i + token.length >= src.length || !src[i + token.length].isLetter())) {
                var j = i + token.length
                if (j < src.length && src[j] == '<') {
                    val end = src.indexOf('>', j)
                    if (end > j) j = end + 1
                }
                while (j < src.length && src[j].isWhitespace()) j++
                if (j < src.length && src[j] == '{') {
                    val brace = readBrace(src, j)
                    if (brace != null) {
                        out.append(brace.first)
                        i = brace.second
                        continue
                    }
                }
            }
            out.append(src[i])
            i++
        }
        return out.toString()
    }

    private fun stripSetup(src: String): String {
        var s = liftBraced(src, "caption")
        for (cmd in listOf("sisetup", "pgfplotsset", "usetikzlibrary", "tikzset", "pgfkeys", "label", "tag")) {
            s = dropBraced(s, cmd)
        }
        // 纯版面留白/分页控制命令不应把源码露在手表正文里
        s = s.replace(Regex("""\\(?:vspace|hspace)\*?\s*\{[^{}]*\}"""), "")
        s = s.replace(Regex("""\\(?:smallskip|medskip|bigskip|noindent|clearpage|newpage|hfill|vfill)\b"""), "")
        s = s.replace(Regex("""\\begin\{table\*?\}(?:\[[^\]]*\])?"""), "")
        s = s.replace(Regex("""\\end\{table\*?\}"""), "")
        s = s.replace(Regex("""\\centering\b"""), "")
        return s
    }

    private fun liftBraced(src: String, cmd: String): String = rewriteBraced(src, cmd) { "\n" + it + "\n" }

    private fun dropBraced(src: String, cmd: String): String = rewriteBraced(src, cmd) { "" }

    private fun rewriteBraced(src: String, cmd: String, body: (String) -> String): String {
        val token = "\\$cmd"
        val out = StringBuilder()
        var i = 0
        while (i < src.length) {
            if (src.startsWith(token, i)) {
                val after = i + token.length
                if (after < src.length && src[after].isLetter()) {
                    out.append(src[i])
                    i++
                    continue
                }
                var j = after
                while (j < src.length && src[j].isWhitespace()) j++
                if (j < src.length && src[j] == '{') {
                    val brace = readBrace(src, j)
                    if (brace != null) {
                        out.append(body(brace.first))
                        i = brace.second
                        continue
                    }
                }
                i = after
                continue
            }
            out.append(src[i])
            i++
        }
        return out.toString()
    }

    private fun replaceSi(src: String): String {
        var s = rewriteTwo(src, "SI") { a, b -> a.trim() + " " + siUnit(b) }
        s = rewriteBraced(s, "si") { siUnit(it) }
        return s
    }

    private fun rewriteTwo(src: String, cmd: String, body: (String, String) -> String): String {
        val token = "\\$cmd"
        val out = StringBuilder()
        var i = 0
        while (i < src.length) {
            if (src.startsWith(token, i)) {
                val after = i + token.length
                if (after >= src.length || !src[after].isLetter()) {
                    var j = after
                    while (j < src.length && src[j].isWhitespace()) j++
                    val first = if (j < src.length && src[j] == '{') readBrace(src, j) else null
                    if (first != null) {
                        var k = first.second
                        while (k < src.length && src[k].isWhitespace()) k++
                        val second = if (k < src.length && src[k] == '{') readBrace(src, k) else null
                        if (second != null) {
                            out.append(body(first.first, second.first))
                            i = second.second
                            continue
                        }
                    }
                }
            }
            out.append(src[i])
            i++
        }
        return out.toString()
    }

    private val siUnits = mapOf(
        "per" to "/", "of" to "", "liter" to "L", "litre" to "L", "mol" to "mol", "mole" to "mol",
        "kilo" to "k", "gram" to "g", "meter" to "m", "metre" to "m", "second" to "s",
        "kelvin" to "K", "joule" to "J", "ampere" to "A", "volt" to "V", "watt" to "W",
        "hertz" to "Hz", "pascal" to "Pa", "newton" to "N", "ohm" to "Ω", "celsius" to "°C",
        "degree" to "°", "percent" to "%",
    )

    private fun siUnit(body: String): String {
        val mapped = Regex("""\\([A-Za-z]+)""").replace(body) { siUnits[it.groupValues[1]] ?: it.groupValues[1] }
        return mapped.replace(" ", "")
    }

    private fun tables(src: String): String {
        val token = "\\begin{tabular}"
        val out = StringBuilder()
        var i = 0
        while (i < src.length) {
            if (src.startsWith(token, i)) {
                var j = i + token.length
                if (j < src.length && src[j] == '*') j++
                while (j < src.length && src[j].isWhitespace()) j++
                if (j < src.length && src[j] == '{') {
                    val spec = readBrace(src, j)
                    if (spec != null) {
                        out.append("\\begin{array}{").append(arraySpec(spec.first)).append("}")
                        i = spec.second
                        continue
                    }
                }
                out.append("\\begin{array}{c}")
                i = j
                continue
            }
            out.append(src[i])
            i++
        }
        val ended = out.toString().replace("\\end{tabular*}", "\\end{array}").replace("\\end{tabular}", "\\end{array}")
        return mapRules(ended)
    }

    private fun arraySpec(spec: String): String {
        val cols = Regex("""[lcr]|S(?:\[[^\]]*\])?""").findAll(spec).joinToString("") {
            if (it.value.startsWith("S")) "c" else it.value
        }
        return cols.ifEmpty { "c" }
    }

    /** 表格里的线换成公式库认识的 `\\hline`；句子里的线命令换成一条线，不再露源码。 */
    private fun mapRules(src: String): String {
        val out = StringBuilder()
        var i = 0
        var depth = 0
        while (i < src.length) {
            if (src.startsWith("\\begin{array}", i)) {
                depth++
                out.append("\\begin{array}")
                i += "\\begin{array}".length
                continue
            }
            if (src.startsWith("\\end{array}", i)) {
                if (depth > 0) depth--
                out.append("\\end{array}")
                i += "\\end{array}".length
                continue
            }
            val rule = ruleEnd(src, i)
            if (rule != null) {
                out.append(if (depth > 0) "\\hline" else "─")
                i = rule
                continue
            }
            out.append(src[i])
            i++
        }
        return out.toString()
    }

    private fun ruleEnd(src: String, i: Int): Int? {
        for (name in listOf("\\toprule", "\\midrule", "\\bottomrule", "\\hline")) {
            if (!src.startsWith(name, i)) continue
            val after = i + name.length
            if (after < src.length && src[after].isLetter()) continue
            return after
        }
        return null
    }
}
