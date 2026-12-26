package io.github.xhr666.wristchat.data

/**
 * 富文本消息解析与版面编排：
 * - 用平衡花括号扫描提取公式与方框，避免多层嵌套截断；
 * - 跳过普通代码块与行内代码、货币 `$`、转义 `\$`；
 * - 不超出气泡宽度的公式用私用区占位符留在 Markdown 段落内与前后文字同行混排；
 * - 超宽公式或独立块级环境拆成可横向滑动块；
 * - 含中文 / Markdown / LaTeX 的方框拆成独立富文本方框递归渲染。
 */
object RichDoc {
    enum class DiagramKind { TIKZ_CD, CIRCUIT, SVG, MERMAID, DOT, PYTHON_PLOT }

    sealed class Node {
        data class Text(val text: String) : Node()
        data class Math(val body: String, val block: Boolean) : Node()
        data class Box(val title: String, val content: String) : Node()
        data class Code(val lang: String, val content: String, val isAsciiArt: Boolean) : Node()
        data class Diagram(val kind: DiagramKind, val source: String) : Node()
    }

    data class Doc(val nodes: List<Node>, val pending: String)

    data class InlineSlot(val placeholder: String, val body: String, val fallback: String)

    sealed class RenderBlock {
        data class Paragraph(val markdown: String, val inlineFormulas: List<InlineSlot>) : RenderBlock()
        data class WideMath(val body: String) : RenderBlock()
        data class Box(val title: String, val content: String) : RenderBlock()
        data class Code(val lang: String, val content: String, val isAsciiArt: Boolean) : RenderBlock()
        data class Diagram(val kind: DiagramKind, val source: String) : RenderBlock()
    }

    private val blockEnvs = listOf(
        "tikzpicture", "axis",
        "tabular*", "tabular", "table*", "table",
        "equation*", "equation",
        "align*", "align", "aligned",
        "gather*", "gather", "cases", "array",
        "matrix", "pmatrix", "bmatrix",
    )

    private val boxEnvs = listOf(
        "tcolorbox", "framed", "mdframed", "fminipage", "shaded", "leftbar",
    )

    private val bareTikzRegex = Regex("""\\(?:draw|fill|path|node)\b[^;]*;(?:\s*\\(?:draw|fill|path|node)\b[^;]*;)*""")

    /** 私用区占位符：不含任何 Markdown 标点或空白，Markwon 不会改写或打断格式。 */
    fun placeholder(index: Int): String {
        val sb = StringBuilder()
        sb.append('\uE100')
        for (ch in index.toString()) {
            sb.append((0xE110 + (ch - '0')).toChar())
        }
        sb.append('\uE101')
        return sb.toString()
    }

    fun parse(src: String, streaming: Boolean = false): Doc {
        val display = LatexBodies.forDisplay(src)
        val ready: String
        val pending: String
        if (streaming) {
            val parts = StreamRender.split(display)
            ready = parts.ready
            pending = parts.pending
        } else {
            ready = display
            pending = ""
        }
        if (ready.isBlank()) return Doc(emptyList(), pending)
        val nodes = scanNodes(ready)
        return Doc(nodes, pending)
    }

    fun layoutForWidth(
        nodes: List<Node>,
        maxInlineWidthPx: Int,
        measureWidthPx: (String) -> Int?,
    ): List<RenderBlock> {
        if (nodes.isEmpty()) return emptyList()
        val out = ArrayList<RenderBlock>()
        val mdBuf = StringBuilder()
        val slots = ArrayList<InlineSlot>()
        var slotIdx = 0

        fun flushParagraph(trimEdges: Boolean) {
            if (mdBuf.isEmpty()) return
            val raw = mdBuf.toString()
            val text = if (trimEdges) raw.trim('\n') else raw
            if (text.isNotBlank() || slots.isNotEmpty()) {
                out += RenderBlock.Paragraph(text, slots.toList())
            }
            mdBuf.clear()
            slots.clear()
        }

        for (node in nodes) {
            when (node) {
                is Node.Text -> mdBuf.append(node.text)
                is Node.Box -> {
                    flushParagraph(trimEdges = true)
                    out += RenderBlock.Box(node.title, node.content)
                }
                is Node.Code -> {
                    flushParagraph(trimEdges = true)
                    out += RenderBlock.Code(node.lang, node.content, node.isAsciiArt)
                }
                is Node.Diagram -> {
                    flushParagraph(trimEdges = true)
                    out += RenderBlock.Diagram(node.kind, node.source)
                }
                is Node.Math -> {
                    val mustBlock = node.block || isDiagramBody(node.body)
                    if (mustBlock) {
                        flushParagraph(trimEdges = true)
                        out += RenderBlock.WideMath(node.body)
                    } else {
                        val width = measureWidthPx(node.body)
                        when {
                            width == null -> {
                                val fb = FormulaText.fallback(node.body)
                                if (fb.isNotEmpty()) mdBuf.append(fb)
                            }
                            maxInlineWidthPx > 0 && width > maxInlineWidthPx -> {
                                flushParagraph(trimEdges = true)
                                out += RenderBlock.WideMath(node.body)
                            }
                            else -> {
                                val ph = placeholder(slotIdx++)
                                slots += InlineSlot(ph, node.body, FormulaText.fallback(node.body))
                                mdBuf.append(ph)
                            }
                        }
                    }
                }
            }
        }
        flushParagraph(trimEdges = out.isNotEmpty())
        return out
    }

    private fun isDiagramBody(body: String): Boolean {
        val t = body.trimStart()
        return t.startsWith("\\chemfig") ||
            t.startsWith("\\begin{tikzpicture}") ||
            t.startsWith("\\begin{tikzcd}") ||
            t.startsWith("\\begin{circuitikz}") ||
            t.startsWith("\\begin{axis}") ||
            t.startsWith("\\begin{array}") ||
            t.startsWith("\\begin{tabular") ||
            t.startsWith("\\draw") || t.startsWith("\\fill") || t.startsWith("\\path") || t.startsWith("\\node") ||
            FormulaText.unsupported(body)
    }

    private fun scanNodes(text: String): List<Node> {
        val out = ArrayList<Node>()
        val textBuf = StringBuilder()
        var foundSpecial = false

        fun flushText() {
            if (textBuf.isEmpty()) return
            val converted = convertProseStyleOutsideCode(textBuf.toString())
            if (converted.isNotEmpty()) {
                val prev = out.lastOrNull()
                if (prev is Node.Text) {
                    out[out.lastIndex] = Node.Text(prev.text + converted)
                } else {
                    out += Node.Text(converted)
                }
            }
            textBuf.clear()
        }

        fun emitMath(innerRaw: String, block: Boolean) {
            val body = innerRaw.trim()
            if (body.isEmpty()) return
            val unwrappedBox = LatexBodies.unwrapBox(body)
            if (unwrappedBox != null && isRichBox(unwrappedBox)) {
                flushText()
                out += Node.Box("", boxInnerToRich(unwrappedBox, fromMathMode = true))
                return
            }
            val split = splitTopLevelChineseMath(body)
            if (split != null) {
                flushText()
                for (part in split) {
                    if (part is Node.Text) {
                        val prev = out.lastOrNull()
                        if (prev is Node.Text) out[out.lastIndex] = Node.Text(prev.text + part.text)
                        else out += part
                    } else {
                        out += part
                    }
                }
                return
            }
            flushText()
            out += Node.Math(body, block)
        }

        var i = 0
        val n = text.length
        while (i < n) {
            // 1. 围栏代码块：识别多格式图表、Python 绘图预览、ASCII/Unicode 字符画或宽代码
            if (text.startsWith("```", i)) {
                val nl = text.indexOf('\n', i + 3)
                val close = if (nl >= 0) text.indexOf("```", nl + 1) else text.indexOf("```", i + 3)
                if (close >= 0) {
                    val lang = if (nl >= 0 && nl < close) text.substring(i + 3, nl).trim().lowercase() else ""
                    val rawInner = if (nl >= 0 && nl < close) text.substring(nl + 1, close) else text.substring(i + 3, close)
                    val inner = trimEdgeBlankLines(rawInner)
                    val diagKind = detectFenceDiagram(lang, inner)
                    if (inner.isNotEmpty() && diagKind != null) {
                        foundSpecial = true
                        flushText()
                        out += Node.Diagram(diagKind, inner)
                        if (diagKind == DiagramKind.PYTHON_PLOT) {
                            out += Node.Code(lang.ifEmpty { "python" }, inner, isAsciiArt = false)
                        }
                    } else {
                        val isArt = looksLikeAsciiArt(inner, lang)
                        val maxWidth = inner.lineSequence().maxOfOrNull { visualLineWidth(it) } ?: 0
                        if (inner.isNotEmpty() && (isArt || maxWidth >= 24 || inner.contains('\n'))) {
                            foundSpecial = true
                            flushText()
                            out += Node.Code(lang, inner, isAsciiArt = isArt)
                        } else {
                            textBuf.append(text, i, close + 3)
                        }
                    }
                    i = close + 3
                    continue
                }
            }
            // 1.3 内联 <svg ...>...</svg>
            if (text[i] == '<' && text.regionMatches(i, "<svg", 0, 4, ignoreCase = true)) {
                val closeTag = text.indexOf("</svg>", i + 4, ignoreCase = true)
                if (closeTag > i) {
                    val end = closeTag + 6
                    foundSpecial = true
                    flushText()
                    out += Node.Diagram(DiagramKind.SVG, text.substring(i, end))
                    i = end
                    continue
                }
            }
            // 1.5 行首裸 ASCII / Unicode 盒绘、树形图、盲文点阵块
            if (i == 0 || text[i - 1] == '\n') {
                val bareArt = matchBareArtBlock(text, i)
                if (bareArt != null) {
                    foundSpecial = true
                    flushText()
                    out += bareArt.first
                    i = bareArt.second
                    continue
                }
            }
            // 2. 保留行内代码原样
            if (text[i] == '`' && !text.startsWith("```", i)) {
                val close = text.indexOf('`', i + 1)
                if (close > i && !text.substring(i + 1, close).contains('\n')) {
                    textBuf.append(text, i, close + 1)
                    i = close + 1
                    continue
                }
            }
            // 3. 转义字符（如 \$）原样保留给 Markdown
            if (text[i] == '\\' && i + 1 < n && text[i + 1] == '$') {
                textBuf.append("\\$")
                i += 2
                continue
            }
            // 4. 方框环境与块级图表/公式环境
            if (text.startsWith("\\begin{", i)) {
                val boxMatch = matchBoxEnv(text, i)
                if (boxMatch != null) {
                    foundSpecial = true
                    flushText()
                    out += Node.Box(boxMatch.title, boxInnerToRich(boxMatch.inner, fromMathMode = false))
                    i = boxMatch.end
                    continue
                }
                val cdEnd = matchSingleEnv(text, i, "tikzcd")
                if (cdEnd != null) {
                    foundSpecial = true
                    flushText()
                    out += Node.Diagram(DiagramKind.TIKZ_CD, text.substring(i, cdEnd).trim())
                    i = cdEnd
                    continue
                }
                val cirEnd = matchSingleEnv(text, i, "circuitikz")
                if (cirEnd != null) {
                    foundSpecial = true
                    flushText()
                    out += Node.Diagram(DiagramKind.CIRCUIT, text.substring(i, cirEnd).trim())
                    i = cirEnd
                    continue
                }
                val envMatch = matchBlockEnv(text, i)
                if (envMatch != null) {
                    foundSpecial = true
                    flushText()
                    val rawEnv = text.substring(i, envMatch).trim()
                    if (CircuitDiagram.looksLikeCircuit(rawEnv)) {
                        out += Node.Diagram(DiagramKind.CIRCUIT, rawEnv)
                    } else {
                        out += Node.Math(rawEnv, block = true)
                    }
                    i = envMatch
                    continue
                }
            }
            // 5. 裸 \boxed{...} / \fbox{...} / \framebox[...]{...} / \fcolorbox{c1}{c2}{...}（支持任意层嵌套）
            if (text[i] == '\\' && (text.startsWith("\\boxed", i) || text.startsWith("\\fbox", i) ||
                    text.startsWith("\\framebox", i) || text.startsWith("\\fcolorbox", i))) {
                val boxCmd = matchBoxCommand(text, i)
                if (boxCmd != null) {
                    foundSpecial = true
                    val inner = boxCmd.first
                    val end = boxCmd.second
                    if (isRichBox(inner)) {
                        flushText()
                        out += Node.Box("", boxInnerToRich(inner, fromMathMode = false))
                    } else {
                        val onOwnLine = !hasSameLineProse(text, i, end)
                        flushText()
                        out += Node.Math(text.substring(i, end).trim(), block = onOwnLine)
                    }
                    i = end
                    continue
                }
            }
            // 6. \chemfig[...]{...}（支持任意层嵌套）
            if (text.startsWith("\\chemfig", i) && (i + 8 >= n || !text[i + 8].isLetter())) {
                val end = matchChemFig(text, i)
                if (end != null) {
                    foundSpecial = true
                    flushText()
                    out += Node.Math(text.substring(i, end).trim(), block = true)
                    i = end
                    continue
                }
            }
            // 7. 裸 TikZ 绘图命令
            if (text[i] == '\\' && (text.startsWith("\\draw", i) || text.startsWith("\\fill", i) ||
                    text.startsWith("\\path", i) || text.startsWith("\\node", i))) {
                val m = bareTikzRegex.matchAt(text, i)
                if (m != null) {
                    foundSpecial = true
                    flushText()
                    out += Node.Math(m.value.trim(), block = true)
                    i = m.range.last + 1
                    continue
                }
            }
            // 8. $$...$$
            if (text.startsWith("$$", i)) {
                val close = findClosingDoubleDollar(text, i + 2)
                if (close > i + 2) {
                    foundSpecial = true
                    val inner = text.substring(i + 2, close)
                    val end = close + 2
                    val inlineOk = !inner.contains('\n') && !isMultiLineBody(inner) && hasSameLineProse(text, i, end)
                    emitMath(inner, block = !inlineOk)
                    i = end
                    continue
                }
            }
            // 9. \[...\]
            if (text.startsWith("\\[", i)) {
                val close = text.indexOf("\\]", i + 2)
                if (close > i + 2) {
                    foundSpecial = true
                    val inner = text.substring(i + 2, close)
                    val end = close + 2
                    val inlineOk = !inner.contains('\n') && !isMultiLineBody(inner) && hasSameLineProse(text, i, end)
                    emitMath(inner, block = !inlineOk)
                    i = end
                    continue
                }
            }
            // 10. \(...\)
            if (text.startsWith("\\(", i)) {
                val close = text.indexOf("\\)", i + 2)
                if (close > i + 2) {
                    foundSpecial = true
                    val inner = text.substring(i + 2, close)
                    emitMath(inner, block = false)
                    i = close + 2
                    continue
                }
            }
            // 11. 行内 $...$（避开货币金额如 $5 和空白）
            if (text[i] == '$' && !text.startsWith("$$", i)) {
                val close = findInlineDollarClose(text, i)
                if (close > i + 1) {
                    foundSpecial = true
                    val inner = text.substring(i + 1, close)
                    emitMath(inner, block = false)
                    i = close + 1
                    continue
                }
            }
            textBuf.append(text[i])
            i++
        }
        flushText()

        // 没有显式数学分隔符时，保留原有裸公式行识别
        if (!foundSpecial) {
            val bare = LatexBodies.ranges(text)
            if (bare.isNotEmpty()) {
                val fallback = ArrayList<Node>()
                var at = 0
                for ((range, body) in bare) {
                    if (range.first > at) {
                        val t = text.substring(at, range.first).trim('\n')
                        if (t.isNotBlank()) fallback += Node.Text(t)
                    }
                    if (body.isNotBlank()) fallback += Node.Math(body, block = true)
                    at = range.last + 1
                }
                if (at < text.length) {
                    val t = text.substring(at).trim('\n')
                    if (t.isNotBlank()) fallback += Node.Text(t)
                }
                return fallback
            }
        }
        return out
    }

    private data class BoxEnvMatch(val title: String, val inner: String, val end: Int)

    private fun matchBoxEnv(text: String, start: Int): BoxEnvMatch? {
        for (env in boxEnvs) {
            val head = "\\begin{$env}"
            if (!text.startsWith(head, start)) continue
            var j = start + head.length
            var title = ""
            while (j < text.length && (text[j] == ' ' || text[j] == '\t')) j++
            if (j < text.length && text[j] == '[') {
                val opt = readBracket(text, j) ?: return null
                title = extractBoxTitle(opt.first)
                j = opt.second
            }
            val endTag = "\\end{$env}"
            val close = findMatchingEnvEnd(text, j, head, endTag) ?: return null
            val inner = text.substring(j, close).trim()
            return BoxEnvMatch(title, inner, close + endTag.length)
        }
        return null
    }

    private fun extractBoxTitle(opt: String): String {
        val mBrace = Regex("""title\s*=\s*\{([^{}]*)\}""").find(opt)
        if (mBrace != null) return mBrace.groupValues[1].trim()
        val mPlain = Regex("""title\s*=\s*([^,\]]+)""").find(opt)
        return mPlain?.groupValues?.get(1)?.trim() ?: ""
    }

    private fun matchBlockEnv(text: String, start: Int): Int? {
        for (env in blockEnvs) {
            matchSingleEnv(text, start, env)?.let { return it }
        }
        return null
    }

    private fun matchSingleEnv(text: String, start: Int, env: String): Int? {
        val head = "\\begin{$env}"
        if (!text.startsWith(head, start)) return null
        val endTag = "\\end{$env}"
        val close = findMatchingEnvEnd(text, start + head.length, head, endTag) ?: return null
        return close + endTag.length
    }

    private fun detectFenceDiagram(lang: String, inner: String): DiagramKind? {
        val l = lang.lowercase()
        return when {
            l == "mermaid" -> DiagramKind.MERMAID
            l == "dot" || l == "graphviz" -> DiagramKind.DOT
            l == "svg" || ((l == "xml" || l == "html" || l.isEmpty()) && inner.trimStart().startsWith("<svg", ignoreCase = true)) -> DiagramKind.SVG
            l == "tikzcd" || l == "tikz-cd" -> DiagramKind.TIKZ_CD
            l == "circuitikz" -> DiagramKind.CIRCUIT
            l == "python" || l == "py" -> if (PythonPlot.parse(inner) != null) DiagramKind.PYTHON_PLOT else null
            l.isEmpty() && Regex("""^(?:flowchart|graph\s+(?:TD|TB|LR|RL|BT)|sequenceDiagram|stateDiagram|pie\b|gantt\b|classDiagram|erDiagram|mindmap\b|timeline\b|xychart-beta\b)""", RegexOption.IGNORE_CASE).containsMatchIn(inner.trimStart()) -> DiagramKind.MERMAID
            l.isEmpty() && Regex("""^(?:strict\s+)?(?:di)?graph\s+\S*\s*\{""", RegexOption.IGNORE_CASE).containsMatchIn(inner.trimStart()) -> DiagramKind.DOT
            else -> null
        }
    }

    private fun findMatchingEnvEnd(text: String, from: Int, openTag: String, closeTag: String): Int? {
        var depth = 1
        var i = from
        while (i < text.length) {
            if (text.startsWith(openTag, i)) {
                depth++
                i += openTag.length
                continue
            }
            if (text.startsWith(closeTag, i)) {
                depth--
                if (depth == 0) return i
                i += closeTag.length
                continue
            }
            i++
        }
        return null
    }

    private fun matchBoxCommand(text: String, start: Int): Pair<String, Int>? {
        val (cmd, skipBraces) = when {
            text.startsWith("\\fcolorbox", start) -> "\\fcolorbox" to 2
            text.startsWith("\\boxed", start) -> "\\boxed" to 0
            text.startsWith("\\fbox", start) -> "\\fbox" to 0
            text.startsWith("\\framebox", start) -> "\\framebox" to 0
            else -> return null
        }
        var j = start + cmd.length
        if (j < text.length && text[j].isLetter()) return null
        while (j < text.length && text[j].isWhitespace()) j++
        while (j < text.length && text[j] == '[') {
            val opt = readBracket(text, j) ?: return null
            j = opt.second
            while (j < text.length && text[j].isWhitespace()) j++
        }
        repeat(skipBraces) {
            val skip = LatexBodies.readBrace(text, j) ?: return null
            j = skip.second
            while (j < text.length && text[j].isWhitespace()) j++
        }
        val brace = LatexBodies.readBrace(text, j) ?: return null
        return brace.first to brace.second
    }

    private fun matchChemFig(text: String, start: Int): Int? {
        var j = start + "\\chemfig".length
        while (j < text.length && text[j].isWhitespace()) j++
        if (j < text.length && text[j] == '[') {
            val opt = readBracket(text, j) ?: return null
            j = opt.second
            while (j < text.length && text[j].isWhitespace()) j++
        }
        val brace = LatexBodies.readBrace(text, j) ?: return null
        return brace.second
    }

    private fun readBracket(src: String, open: Int): Pair<String, Int>? {
        if (open >= src.length || src[open] != '[') return null
        var depth = 0
        var braceDepth = 0
        val inner = StringBuilder()
        var j = open
        while (j < src.length) {
            val ch = src[j]
            when (ch) {
                '{' -> { braceDepth++; inner.append(ch) }
                '}' -> { if (braceDepth > 0) braceDepth--; inner.append(ch) }
                '[' -> {
                    if (braceDepth == 0) {
                        depth++
                        if (depth > 1) inner.append(ch)
                    } else inner.append(ch)
                }
                ']' -> {
                    if (braceDepth == 0) {
                        depth--
                        if (depth == 0) return inner.toString() to (j + 1)
                        inner.append(ch)
                    } else inner.append(ch)
                }
                else -> inner.append(ch)
            }
            j++
        }
        return null
    }

    private fun findClosingDoubleDollar(text: String, from: Int): Int {
        var i = from
        while (i + 1 < text.length) {
            if (text[i] == '\\' && i + 1 < text.length) {
                i += 2
                continue
            }
            if (text[i] == '$' && text[i + 1] == '$') return i
            i++
        }
        return -1
    }

    private fun findInlineDollarClose(text: String, open: Int): Int {
        val n = text.length
        if (open + 1 >= n) return -1
        val first = text[open + 1]
        if (first.isWhitespace() || first == '$') return -1
        // 识别货币金额（如 "$5 和"、"$100，"）：数字后面跟中文/标点或普通词时不当作公式起手
        if (first.isDigit() && looksLikeCurrency(text, open + 1)) return -1
        var j = open + 1
        while (j < n && text[j] != '\n') {
            if (text[j] == '\\' && j + 1 < n) {
                j += 2
                continue
            }
            if (text[j] == '$') {
                if (text.startsWith("$$", j)) return -1
                if (text[j - 1].isWhitespace()) {
                    j++
                    continue
                }
                val after = text.getOrNull(j + 1)
                if (first.isDigit() && after != null && after.isDigit()) {
                    j++
                    continue
                }
                return j
            }
            j++
        }
        return -1
    }

    private fun looksLikeCurrency(text: String, digitStart: Int): Boolean {
        var j = digitStart
        while (j < text.length && (text[j].isDigit() || text[j] == '.' || text[j] == ',')) j++
        if (j >= text.length) return true
        val immediate = text[j]
        // 紧跟闭合 $（如 $5$）或数学符号/字母（如 $5x$, $5^2$）时属于数学
        if (immediate == '$' || immediate.isLetter() || immediate in "\\^_+-*/=<>()[]") return false
        if (isCjkOrPunct(immediate)) return true
        // 数字后有空格时，看下一个非空字符是否是数学运算符或闭合符
        if (immediate == ' ' || immediate == '\t') {
            var k = j
            while (k < text.length && (text[k] == ' ' || text[k] == '\t')) k++
            if (k >= text.length || text[k] == '\n') return true
            val nxt = text[k]
            if (nxt in "+-*/=<>^_\\|") return false
            return true
        }
        return false
    }

    private fun hasSameLineProse(text: String, start: Int, end: Int): Boolean {
        var l = start - 1
        while (l >= 0 && text[l] != '\n') {
            if (!text[l].isWhitespace()) return true
            l--
        }
        var r = end
        while (r < text.length && text[r] != '\n') {
            if (!text[r].isWhitespace()) return true
            r++
        }
        return false
    }

    private fun isMultiLineBody(inner: String): Boolean {
        val t = inner.trim()
        return t.contains("\\\\") || t.contains("\\begin{") || t.startsWith("\\chemfig")
    }

    /** 方框内容包含中文、Markdown 或文本命令时，改走富文本方框（支持中文 + Markdown + LaTeX 同框）。 */
    fun isRichBox(inner: String): Boolean {
        if (inner.any { isCjk(it) }) return true
        if (inner.contains("**") || inner.contains("`") || inner.contains("$") ||
            inner.contains("\\(") || inner.contains("\\[") || inner.contains("\n")) return true
        return Regex("""\\(?:text|textbf|textit|emph|textrm|mbox)\b""").containsMatchIn(inner)
    }

    /** 把方框内部内容整理成 Markdown + 行内 LaTeX，供富文本方框递归渲染。 */
    fun boxInnerToRich(inner: String, fromMathMode: Boolean): String {
        val trimmed = inner.trim()
        if (trimmed.isEmpty()) return ""
        val hasExplicitMath = trimmed.contains('$') || trimmed.contains("\\(") ||
            trimmed.contains("\\[") || trimmed.contains("\\begin{")
        if (hasExplicitMath) {
            return convertTextCmdsOutsideMath(trimmed).trim()
        }
        val out = StringBuilder()
        val mathBuf = StringBuilder()

        fun flushMath() {
            if (mathBuf.isEmpty()) return
            val raw = mathBuf.toString()
            mathBuf.clear()
            val leadSpace = raw.firstOrNull()?.isWhitespace() == true
            val trailSpace = raw.lastOrNull()?.isWhitespace() == true
            val core = raw.trim()
            if (core.isEmpty()) {
                if (out.isNotEmpty() && !out.last().isWhitespace()) out.append(' ')
                return
            }
            val isRealMath = core.contains('\\') || core.any { it in "=^_<>+-*/" } ||
                (fromMathMode && core.any { it.isLetterOrDigit() })
            if (leadSpace && out.isNotEmpty() && !out.last().isWhitespace()) out.append(' ')
            if (isRealMath) {
                out.append('$').append(core).append('$')
            } else {
                out.append(core)
            }
            if (trailSpace) out.append(' ')
        }

        var i = 0
        val n = trimmed.length
        while (i < n) {
            // \textbf{...} / \textit{...} / \emph{...} / \text{...} / \textrm{...} / \mbox{...}
            val textCmd = matchTextStyleCmd(trimmed, i)
            if (textCmd != null) {
                flushMath()
                out.append(textCmd.first)
                i = textCmd.second
                continue
            }
            // Markdown 粗体 **...**（含中文）
            if (trimmed.startsWith("**", i)) {
                val close = trimmed.indexOf("**", i + 2)
                if (close > i + 2 && trimmed.substring(i + 2, close).any { isCjk(it) }) {
                    flushMath()
                    out.append(trimmed, i, close + 2)
                    i = close + 2
                    continue
                }
            }
            // Markdown 斜体 *...*（含中文，非 **）
            if (trimmed[i] == '*' && !trimmed.startsWith("**", i)) {
                val close = trimmed.indexOf('*', i + 1)
                if (close > i + 1 && !trimmed.startsWith("**", close) && trimmed.substring(i + 1, close).any { isCjk(it) }) {
                    flushMath()
                    out.append(trimmed, i, close + 1)
                    i = close + 1
                    continue
                }
            }
            // 中文字符与中文标点归入正文
            if (isCjkOrPunct(trimmed[i])) {
                flushMath()
                out.append(trimmed[i])
                i++
                continue
            }
            // LaTeX 命令及其平衡花括号参数整体归入数学
            if (trimmed[i] == '\\' && i + 1 < n && trimmed[i + 1].isLetter()) {
                var j = i + 1
                while (j < n && trimmed[j].isLetter()) j++
                while (j < n) {
                    var k = j
                    while (k < n && (trimmed[k] == ' ' || trimmed[k] == '\t')) k++
                    if (k < n && trimmed[k] == '[') {
                        val opt = readBracket(trimmed, k) ?: break
                        j = opt.second
                        continue
                    }
                    if (k < n && trimmed[k] == '{') {
                        val br = LatexBodies.readBrace(trimmed, k) ?: break
                        j = br.second
                        continue
                    }
                    break
                }
                mathBuf.append(trimmed, i, j)
                i = j
                continue
            }
            // 若当前还没开始数学片段，且遇到空白，保留给正文
            if (mathBuf.isEmpty() && trimmed[i].isWhitespace()) {
                out.append(trimmed[i])
                i++
                continue
            }
            mathBuf.append(trimmed[i])
            i++
        }
        flushMath()
        return out.toString().trim()
    }

    /** 普通公式中出现顶层 `\text{中文}` 时拆成正文 + 行内公式，避免字体库丢汉字。 */
    private fun splitTopLevelChineseMath(body: String): List<Node>? {
        if (isDiagramBody(body) || body.contains("\\begin{")) return null
        if (!body.any { isCjk(it) }) return null
        val parts = ArrayList<Node>()
        val mathBuf = StringBuilder()
        var foundTopChinese = false
        var braceDepth = 0
        var i = 0
        val n = body.length

        fun flushMathPart() {
            val raw = mathBuf.toString()
            mathBuf.clear()
            val core = raw.trim()
            if (core.isEmpty()) return
            parts += Node.Math(core, block = false)
        }

        while (i < n) {
            if (braceDepth == 0) {
                val cmd = matchTextStyleCmd(body, i)
                if (cmd != null && cmd.first.any { isCjk(it) }) {
                    foundTopChinese = true
                    val hadMath = mathBuf.toString().isNotBlank()
                    flushMathPart()
                    val textOut = if (hadMath && !cmd.first.startsWith(" ")) " " + cmd.first else cmd.first
                    parts += Node.Text(textOut)
                    i = cmd.second
                    continue
                }
            }
            val ch = body[i]
            if (ch == '\\' && i + 1 < n) {
                mathBuf.append(ch).append(body[i + 1])
                i += 2
                continue
            }
            if (ch == '{') braceDepth++
            else if (ch == '}' && braceDepth > 0) braceDepth--
            mathBuf.append(ch)
            i++
        }
        if (!foundTopChinese) return null
        flushMathPart()
        // 补空格让中文和紧随的数学之间视觉自然
        val spaced = ArrayList<Node>(parts.size)
        for (idx in parts.indices) {
            val cur = parts[idx]
            val next = parts.getOrNull(idx + 1)
            if (cur is Node.Text && next is Node.Math && !cur.text.endsWith(" ")) {
                spaced += Node.Text(cur.text + " ")
            } else {
                spaced += cur
            }
        }
        return spaced
    }

    private fun matchTextStyleCmd(src: String, start: Int): Pair<String, Int>? {
        val specs = listOf(
            "\\textbf" to ("**" to "**"),
            "\\textit" to ("*" to "*"),
            "\\emph" to ("*" to "*"),
            "\\text" to ("" to ""),
            "\\textrm" to ("" to ""),
            "\\mbox" to ("" to ""),
        )
        for ((token, wrap) in specs) {
            if (!src.startsWith(token, start)) continue
            var j = start + token.length
            if (j < src.length && src[j].isLetter()) continue
            if (j < src.length && src[j] == '*') j++
            while (j < src.length && src[j].isWhitespace()) j++
            val brace = LatexBodies.readBrace(src, j) ?: return null
            val formatted = if (wrap.first.isEmpty()) brace.first else "${wrap.first}${brace.first}${wrap.second}"
            return formatted to brace.second
        }
        return null
    }

    private fun convertTextCmdsOutsideMath(src: String): String {
        val out = StringBuilder(src.length)
        var i = 0
        val n = src.length
        while (i < n) {
            if (src.startsWith("$$", i)) {
                val close = findClosingDoubleDollar(src, i + 2)
                if (close > i + 2) {
                    out.append(src, i, close + 2)
                    i = close + 2
                    continue
                }
            }
            if (src.startsWith("\\[", i)) {
                val close = src.indexOf("\\]", i + 2)
                if (close > i + 2) {
                    out.append(src, i, close + 2)
                    i = close + 2
                    continue
                }
            }
            if (src.startsWith("\\(", i)) {
                val close = src.indexOf("\\)", i + 2)
                if (close > i + 2) {
                    out.append(src, i, close + 2)
                    i = close + 2
                    continue
                }
            }
            if (src[i] == '$' && !src.startsWith("$$", i)) {
                val close = findInlineDollarClose(src, i)
                if (close > i + 1) {
                    out.append(src, i, close + 1)
                    i = close + 1
                    continue
                }
            }
            val cmd = matchTextStyleCmd(src, i)
            if (cmd != null) {
                out.append(cmd.first)
                i = cmd.second
                continue
            }
            out.append(src[i])
            i++
        }
        return out.toString()
    }

    private fun convertProseStyleOutsideCode(src: String): String {
        if (!src.contains("\\text") && !src.contains("\\emph")) return src
        val out = StringBuilder(src.length)
        var i = 0
        val n = src.length
        while (i < n) {
            if (src.startsWith("```", i)) {
                val nl = src.indexOf('\n', i + 3)
                val close = if (nl >= 0) src.indexOf("```", nl + 1) else src.indexOf("```", i + 3)
                if (close >= 0) {
                    out.append(src, i, close + 3)
                    i = close + 3
                    continue
                }
            }
            if (src[i] == '`' && !src.startsWith("```", i)) {
                val close = src.indexOf('`', i + 1)
                if (close > i && !src.substring(i + 1, close).contains('\n')) {
                    out.append(src, i, close + 1)
                    i = close + 1
                    continue
                }
            }
            val cmd = matchTextStyleCmd(src, i)
            if (cmd != null) {
                out.append(cmd.first)
                i = cmd.second
                continue
            }
            out.append(src[i])
            i++
        }
        return out.toString()
    }

    private fun isCjk(ch: Char): Boolean = ch.code in 0x4E00..0x9FFF

    private fun isCjkOrPunct(ch: Char): Boolean =
        isCjk(ch) || ch in "：，。！？（）【】《》、；“”‘’—…"

    private fun isBoxOrBlockChar(ch: Char): Boolean {
        val code = ch.code
        return (code in 0x2500..0x259F) || (code in 0x2800..0x28FF)
    }

    private fun visualLineWidth(line: String): Int {
        var w = 0
        for (ch in line) w += if (isCjk(ch) || ch.code >= 0xFF00) 2 else 1
        return w
    }

    private fun trimEdgeBlankLines(src: String): String {
        val lines = src.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        var first = 0
        while (first < lines.size && lines[first].isBlank()) first++
        var last = lines.lastIndex
        while (last >= first && lines[last].isBlank()) last--
        if (first > last) return ""
        return lines.subList(first, last + 1).joinToString("\n")
    }

    private val asciiBorderLine = Regex("""^\s*\+[-=+]{2,}\+(\s*\+[-=+]{2,}\+)*\s*$""")
    private val asciiConnectorLine = Regex("""(?:---+[<>]|<---+|\|--+|\\--+|/--+|\|\s+[^|]+\s+\|)""")
    private val mdTableSepLine = Regex("""^\s*\|?\s*:?-{2,}:?\s*(\|\s*:?-{2,}:?\s*)+\|?\s*$""")

    fun looksLikeAsciiArt(content: String, lang: String = ""): Boolean {
        if (content.isBlank()) return false
        val l = lang.lowercase()
        if (l in setOf("ascii", "art", "asciiart", "box", "tree", "unicode")) return true
        val lines = content.lines()
        val unicodeHits = lines.count { line -> line.any { isBoxOrBlockChar(it) } }
        if (unicodeHits >= 1 && (lines.size >= 2 || content.count { isBoxOrBlockChar(it) } >= 3)) return true
        if (l in setOf("", "text", "txt", "plain", "diagram")) {
            val borderHits = lines.count { asciiBorderLine.matches(it) }
            val connHits = lines.count { asciiConnectorLine.containsMatchIn(it) }
            if (borderHits >= 1 && lines.size >= 2) return true
            if (connHits >= 2 && lines.size >= 2) return true
            val slashHits = lines.count { line ->
                val trimmed = line.trim()
                trimmed.length >= 3 && trimmed.count { it in "/\\|_-+^v<>()[]=" } * 2 >= trimmed.length
            }
            if (slashHits >= 3) return true
        }
        return false
    }

    private fun matchBareArtBlock(text: String, start: Int): Pair<Node.Code, Int>? {
        val firstNl = text.indexOf('\n', start).let { if (it < 0) text.length else it }
        val firstLine = text.substring(start, firstNl)
        val firstUnicode = firstLine.any { isBoxOrBlockChar(it) }
        val firstAsciiBorder = asciiBorderLine.matches(firstLine)
        if (!firstUnicode && !firstAsciiBorder) return null
        if (mdTableSepLine.matches(firstLine)) return null

        val lines = ArrayList<String>()
        var pos = start
        var end = start
        var unicodeCount = 0
        var borderCount = 0
        while (pos < text.length) {
            val nl = text.indexOf('\n', pos).let { if (it < 0) text.length else it }
            val line = text.substring(pos, nl)
            val hasUni = line.any { isBoxOrBlockChar(it) }
            val isBorder = asciiBorderLine.matches(line)
            val isCont = hasUni || isBorder ||
                (lines.isNotEmpty() && !mdTableSepLine.matches(line) &&
                    (asciiConnectorLine.containsMatchIn(line) ||
                        (line.trim().startsWith("|") && line.trim().endsWith("|")) ||
                        (line.trim().length in 1..12 && line.trim().all { it in "|/\\^v<>-+* " })))
            if (!isCont) break
            if (hasUni) unicodeCount++
            if (isBorder) borderCount++
            lines += line
            end = if (nl < text.length) nl + 1 else nl
            pos = end
        }
        val valid = (unicodeCount >= 2) ||
            (unicodeCount == 1 && lines.first().count { isBoxOrBlockChar(it) } >= 4) ||
            (borderCount >= 2 && lines.size >= 3)
        if (!valid) return null
        val content = lines.joinToString("\n")
        val lang = if (unicodeCount > 0) "unicode" else "ascii"
        return Node.Code(lang, content, isAsciiArt = true) to end
    }
}

/** 代码块标题归一化：把围栏语言标识格式化为简短大写标签（如 html → HTML），便于搭配右侧复制按钮显示。 */
object CodeBlockHeader {
    fun title(lang: String, isAsciiArt: Boolean): String {
        val clean = lang.trim()
        if (clean.isEmpty()) return if (isAsciiArt) "字符图" else "代码"
        return when (clean.lowercase()) {
            "ascii", "unicode", "art", "asciiart", "box", "tree" -> if (isAsciiArt) "字符图" else clean.uppercase()
            "py" -> "PYTHON"
            "js" -> "JAVASCRIPT"
            "ts" -> "TYPESCRIPT"
            "kt" -> "KOTLIN"
            "sh", "zsh" -> "SHELL"
            "yml" -> "YAML"
            "md" -> "MARKDOWN"
            else -> clean.uppercase()
        }
    }
}
