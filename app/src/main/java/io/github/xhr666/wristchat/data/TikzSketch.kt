package io.github.xhr666.wristchat.data

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * TikZ 离线矢量草图解析器：
 * - 支持 `\begin{scope}[shift=..., xshift=..., yshift=..., scale=...]` 嵌套坐标变换；
 * - 严格按顺序追踪 TikZ 路径游标（绝对 `(x,y)`、相对 `++(dx,dy)` 与不移位 `+(dx,dy)`、极坐标、命名坐标与正交投影 `(A |- B)` / `(A -| B)`）；
 * - 支持折线 `--`、正交拐角 `|-`/`-|`、矩形 `rectangle`、圆/椭圆/圆弧、网格、`to[out=..., in=...]` / `bend`、多段链式 `.. controls ..` 贝塞尔曲线、`plot[smooth] coordinates {...}` 与 `plot (\x, {expr})`；
 * - 支持平衡花括号 `\node` 与路径内嵌 `node[midway, above/below/left/right, rotate=..., draw, circle]`，保留化学式与上下标。
 */
object TikzSketch {
    enum class Anchor { CENTER, ABOVE, BELOW, LEFT, RIGHT, ABOVE_LEFT, ABOVE_RIGHT, BELOW_LEFT, BELOW_RIGHT }

    sealed class Op {
        data class Poly(
            val pts: List<Pair<Float, Float>>,
            val closed: Boolean = false,
            val dashed: Boolean = false,
            val fill: Boolean = false,
            val arrowStart: Boolean = false,
            val arrowEnd: Boolean = false,
            val strokeColor: String? = null,
        ) : Op()

        data class SmoothCurve(
            val pts: List<Pair<Float, Float>>,
            val dashed: Boolean = false,
            val arrowStart: Boolean = false,
            val arrowEnd: Boolean = false,
            val strokeColor: String? = null,
        ) : Op()

        data class Circle(
            val c: Pair<Float, Float>,
            val r: Float,
            val dashed: Boolean = false,
            val fill: Boolean = false,
            val strokeColor: String? = null,
        ) : Op()

        data class Ellipse(
            val c: Pair<Float, Float>,
            val rx: Float,
            val ry: Float,
            val dashed: Boolean = false,
            val fill: Boolean = false,
            val strokeColor: String? = null,
        ) : Op()

        data class Arc(
            val c: Pair<Float, Float>,
            val rx: Float,
            val ry: Float,
            val startDeg: Float,
            val endDeg: Float,
            val dashed: Boolean = false,
            val strokeColor: String? = null,
        ) : Op()

        data class Cubic(
            val p0: Pair<Float, Float>,
            val c1: Pair<Float, Float>,
            val c2: Pair<Float, Float>,
            val p1: Pair<Float, Float>,
            val dashed: Boolean = false,
            val arrowStart: Boolean = false,
            val arrowEnd: Boolean = false,
            val strokeColor: String? = null,
        ) : Op()

        data class Label(
            val at: Pair<Float, Float>,
            val text: String,
            val anchor: Anchor = Anchor.ABOVE,
            val rotateDeg: Float = 0f,
            val boxed: Boolean = false,
            val color: String? = null,
        ) : Op()

        data class Curve(val pts: List<Pair<Float, Float>>) : Op()
    }

    private data class Style(
        val dashed: Boolean,
        val fill: Boolean,
        val arrowStart: Boolean,
        val arrowEnd: Boolean,
        val color: String?,
        val draw: Boolean = true,
    )

    private data class Xform(val sx: Float = 1f, val sy: Float = 1f, val tx: Float = 0f, val ty: Float = 0f) {
        fun apply(p: Pair<Float, Float>): Pair<Float, Float> = (p.first * sx + tx) to (p.second * sy + ty)
        fun delta(d: Pair<Float, Float>): Pair<Float, Float> = (d.first * sx) to (d.second * sy)
        fun combine(child: Xform): Xform = Xform(
            sx = sx * child.sx,
            sy = sy * child.sy,
            tx = tx + child.tx * sx,
            ty = ty + child.ty * sy,
        )
    }

    private data class NodeSpec(
        val name: String?,
        val opt: String,
        val text: String,
    )

    private val xy = Regex("""^\s*([+-]?\d+(?:\.\d+)?)\s*(cm|mm|pt|em)?\s*,\s*([+-]?\d+(?:\.\d+)?)\s*(cm|mm|pt|em)?\s*$""")
    private val polar = Regex("""^\s*([+-]?\d+(?:\.\d+)?)\s*:\s*([+-]?\d+(?:\.\d+)?)\s*(cm|mm|pt|em)?\s*$""")
    private val knownColors = listOf("red", "blue", "green", "orange", "purple", "gray", "grey", "cyan", "teal", "yellow", "magenta", "brown", "black", "white")

    fun parse(src: String): List<Op>? {
        val cleaned = stripComments(src)
        val expanded = expandForeach(cleaned)
        val rootTf = parsePicOption(expanded)
        val named = LinkedHashMap<String, Pair<Float, Float>>()
        val ops = ArrayList<Op>()

        // 一次顺序扫描：遇到 scope 压栈/弹栈，按声明顺序收集 coordinate/node 并绘制路径
        walkBlock(expanded, rootTf, named, ops)

        PgfPlot.series(expanded)?.let { ops += Op.Curve(it.points) }
        return ops.ifEmpty { null }
    }

    /** 同一段里既有曲线又有节点时画草图，只有曲线没有节点时交给坐标图渲染。 */
    fun drawLabels(src: String): Boolean {
        val sketch = parse(src) ?: return false
        return PgfPlot.series(src) == null || sketch.any { it is Op.Label }
    }

    /** 清理 TikZ 节点文本，保留化学式、希腊字母与上下标。 */
    fun plainLabel(raw: String): String {
        var s = raw
        s = LatexBodies.inlineCe(s)
        s = Regex("""\\(?:textbf|textit|emph|textrm|text|mbox|mathrm|mathbf)\{([^{}]*)\}""").replace(s) { it.groupValues[1] }
        s = s.replace("\\\\", " ")
        s = s.replace("$", "")
        s = Regex("""\\begin\{[^{}]*\}(?:\[[^\]]*\])?""").replace(s, "")
        s = Regex("""\\end\{[^{}]*\}""").replace(s, "")
        s = io.github.xhr666.wristchat.ui.chat.Latex.pretty(s)
        return s.replace(Regex("""\s+"""), " ").trim()
    }

    private fun stripComments(src: String): String =
        src.lineSequence().joinToString("\n") { line ->
            var idx = -1
            var i = 0
            while (i < line.length) {
                if (line[i] == '\\' && i + 1 < line.length) { i += 2; continue }
                if (line[i] == '%') { idx = i; break }
                i++
            }
            if (idx >= 0) line.substring(0, idx) else line
        }

    private fun parsePicOption(src: String): Xform {
        val idx = src.indexOf("\\begin{tikzpicture}")
        if (idx < 0) return Xform()
        var j = idx + "\\begin{tikzpicture}".length
        while (j < src.length && src[j].isWhitespace()) j++
        if (j < src.length && src[j] == '[') {
            val end = findMatchingBracket(src, j)
            if (end > j) return parseXform(src.substring(j + 1, end))
        }
        return Xform()
    }

    private fun walkBlock(
        src: String,
        tf: Xform,
        named: MutableMap<String, Pair<Float, Float>>,
        ops: MutableList<Op>,
    ) {
        val n = src.length
        var i = 0
        while (i < n) {
            // 跳过 pgfplots axis 环境内部（交由 PgfPlot 统一处理）
            if (src.startsWith("\\begin{axis}", i)) {
                val endAxis = src.indexOf("\\end{axis}", i)
                i = if (endAxis > i) endAxis + "\\end{axis}".length else n
                continue
            }
            // 处理嵌套 scope 变换
            if (src.startsWith("\\begin{scope}", i)) {
                var j = i + "\\begin{scope}".length
                while (j < n && src[j].isWhitespace()) j++
                var childTf = Xform()
                if (j < n && src[j] == '[') {
                    val endOpt = findMatchingBracket(src, j)
                    if (endOpt > j) {
                        childTf = parseXform(src.substring(j + 1, endOpt))
                        j = endOpt + 1
                    }
                }
                val endScope = findMatchingScopeEnd(src, j)
                if (endScope != null) {
                    walkBlock(src.substring(j, endScope), tf.combine(childTf), named, ops)
                    i = endScope + "\\end{scope}".length
                    continue
                }
            }
            if (src[i] == '\\') {
                val cmd = readCommandWord(src, i)
                when (cmd) {
                    "coordinate" -> {
                        val semi = findStmtEnd(src, i + 1 + cmd.length)
                        if (semi > i) {
                            parseCoordinateStmt(src.substring(i + 1 + cmd.length, semi), tf, named)
                            i = semi + 1
                            continue
                        }
                    }
                    "node" -> {
                        val semi = findStmtEnd(src, i + 1 + cmd.length)
                        if (semi > i) {
                            parseStandaloneNode(src.substring(i + 1 + cmd.length, semi), tf, named, ops)
                            i = semi + 1
                            continue
                        }
                    }
                    "draw", "filldraw", "fill", "path" -> {
                        val semi = findStmtEnd(src, i + 1 + cmd.length)
                        if (semi > i) {
                            parseDrawStmt(cmd, src.substring(i + 1 + cmd.length, semi), tf, named, ops)
                            i = semi + 1
                            continue
                        }
                    }
                }
            }
            i++
        }
    }

    private fun parseCoordinateStmt(body: String, tf: Xform, named: MutableMap<String, Pair<Float, Float>>) {
        val m = Regex("""(?:\[[^\]]*\])?\s*\(([^()]+)\)\s*at\s*\(([^()]+)\)""").find(body) ?: return
        val name = m.groupValues[1].trim()
        val pt = resolveCoord(m.groupValues[2], tf, named) ?: return
        if (name.isNotEmpty()) named[name] = pt
    }

    private fun parseStandaloneNode(
        rawBody: String,
        tf: Xform,
        named: MutableMap<String, Pair<Float, Float>>,
        ops: MutableList<Op>,
    ) {
        var i = 0
        val n = rawBody.length
        var opt = ""
        var name: String? = null
        var atPt: Pair<Float, Float>? = null
        var text = ""

        while (i < n) {
            while (i < n && rawBody[i].isWhitespace()) i++
            if (i >= n) break
            when {
                rawBody[i] == '[' -> {
                    val end = findMatchingBracket(rawBody, i)
                    if (end > i) {
                        val chunk = rawBody.substring(i + 1, end)
                        opt = if (opt.isEmpty()) chunk else "$opt,$chunk"
                        i = end + 1
                    } else i++
                }
                rawBody.startsWith("at", i) && (i + 2 >= n || !rawBody[i + 2].isLetter()) -> {
                    var j = i + 2
                    while (j < n && rawBody[j].isWhitespace()) j++
                    if (j < n && rawBody[j] == '(') {
                        val close = rawBody.indexOf(')', j + 1)
                        if (close > j) {
                            atPt = resolveCoord(rawBody.substring(j + 1, close), tf, named)
                            i = close + 1
                            continue
                        }
                    }
                    i += 2
                }
                rawBody[i] == '(' -> {
                    val close = rawBody.indexOf(')', i + 1)
                    if (close > i) {
                        val inside = rawBody.substring(i + 1, close).trim()
                        if (name == null && !inside.contains(',') && !inside.contains(':')) {
                            name = inside
                        } else if (atPt == null) {
                            atPt = resolveCoord(inside, tf, named)
                        }
                        i = close + 1
                    } else i++
                }
                rawBody[i] == '{' -> {
                    val br = LatexBodies.readBrace(rawBody, i)
                    if (br != null) {
                        text = br.first
                        i = br.second
                    } else i++
                }
                else -> i++
            }
        }
        val pos = atPt ?: return
        if (!name.isNullOrEmpty()) named[name] = pos
        emitNodeOps(pos, NodeSpec(name, opt, text), tf, ops, isInline = false)
    }

    private fun emitNodeOps(
        pos: Pair<Float, Float>,
        spec: NodeSpec,
        tf: Xform,
        ops: MutableList<Op>,
        isInline: Boolean,
    ) {
        val lower = spec.opt.lowercase()
        val hasDraw = Regex("""\bdraw\b""").containsMatchIn(lower)
        val hasFill = Regex("""\bfill\b""").containsMatchIn(lower) && !lower.contains("fill=none")
        val isCircle = Regex("""\bcircle\b""").containsMatchIn(lower)
        val dashed = lower.contains("dashed") || lower.contains("dotted")
        val col = knownColors.firstOrNull { Regex("""\b$it\b""").containsMatchIn(lower) }
        val cleaned = plainLabel(spec.text)
        val rot = Regex("""rotate\s*=\s*([+-]?\d+(?:\.\d+)?)""").find(lower)?.groupValues?.get(1)?.toFloatOrNull() ?: 0f

        if (hasDraw && isCircle) {
            val minSize = Regex("""minimum\s+(?:size|width)\s*=\s*([+-]?\d+(?:\.\d+)?)\s*(cm|mm|pt)?""").find(lower)
            val r = if (minSize != null) {
                unitToCm(minSize.groupValues[1].toFloat(), minSize.groupValues[2]) / 2f
            } else {
                0.38f * ((kotlin.math.abs(tf.sx) + kotlin.math.abs(tf.sy)) / 2f).coerceAtLeast(0.5f)
            }
            ops += Op.Circle(pos, r, dashed = dashed, fill = hasFill, strokeColor = col)
            if (cleaned.isNotEmpty()) {
                ops += Op.Label(pos, cleaned, Anchor.CENTER, rot, boxed = false, color = col)
            }
            return
        }

        if (cleaned.isEmpty()) return
        val anchor = parseAnchor(lower, defaultCenter = hasDraw || (!isInline && !hasExplicitAnchor(lower)))
        ops += Op.Label(pos, cleaned, anchor, rot, boxed = hasDraw, color = col)
    }

    private fun hasExplicitAnchor(lower: String): Boolean =
        Regex("""\b(?:above|below|left|right)\b""").containsMatchIn(lower)

    private fun parseAnchor(lower: String, defaultCenter: Boolean): Anchor {
        val above = Regex("""\babove\b""").containsMatchIn(lower)
        val below = Regex("""\bbelow\b""").containsMatchIn(lower)
        val left = Regex("""\bleft\b""").containsMatchIn(lower)
        val right = Regex("""\bright\b""").containsMatchIn(lower)
        return when {
            above && left -> Anchor.ABOVE_LEFT
            above && right -> Anchor.ABOVE_RIGHT
            below && left -> Anchor.BELOW_LEFT
            below && right -> Anchor.BELOW_RIGHT
            above -> Anchor.ABOVE
            below -> Anchor.BELOW
            left -> Anchor.LEFT
            right -> Anchor.RIGHT
            defaultCenter -> Anchor.CENTER
            else -> Anchor.ABOVE
        }
    }

    private fun parseDrawStmt(
        cmd: String,
        rawBody: String,
        tf: Xform,
        named: MutableMap<String, Pair<Float, Float>>,
        ops: MutableList<Op>,
    ) {
        val (opt, body) = extractLeadingOpt(rawBody)
        val style = parseStyle(cmd, opt)

        // 先处理 plot[smooth] coordinates { ... } 与 plot[domain=...] (\x, {expr})
        if (body.contains("plot")) {
            if (parsePlotInDraw(body, style, tf, ops)) return
        }

        val n = body.length
        var i = 0
        var cursor: Pair<Float, Float>? = null
        var subpathStart: Pair<Float, Float>? = null
        var currentPoly = ArrayList<Pair<Float, Float>>()
        var pendingConn: String? = null // "--", "|-", "-|", "rectangle", "to", "controls"
        var pendingToOpt = ""
        var pendingCtrl1: Pair<Float, Float>? = null
        var pendingCtrl2: Pair<Float, Float>? = null
        val pendingSegNodes = ArrayList<NodeSpec>()

        fun flushPoly(closed: Boolean = false, withEndArrow: Boolean = false) {
            if (currentPoly.size >= 2) {
                val pts = if (closed && currentPoly.first() != currentPoly.last()) currentPoly + currentPoly.first() else currentPoly.toList()
                ops += Op.Poly(
                    pts = pts,
                    closed = closed,
                    dashed = style.dashed,
                    fill = style.fill,
                    arrowStart = style.arrowStart && !closed,
                    arrowEnd = (style.arrowEnd || withEndArrow) && !closed,
                    strokeColor = style.color,
                )
            }
            currentPoly = ArrayList()
        }

        fun placePendingSegNodes(a: Pair<Float, Float>, b: Pair<Float, Float>) {
            for (ns in pendingSegNodes) {
                val posFrac = parsePosFraction(ns.opt.lowercase())
                val px = a.first + (b.first - a.first) * posFrac
                val py = a.second + (b.second - a.second) * posFrac
                if (!ns.name.isNullOrEmpty()) named[ns.name] = px to py
                emitNodeOps(px to py, ns, tf, ops, isInline = true)
            }
            pendingSegNodes.clear()
        }

        while (i < n) {
            while (i < n && body[i].isWhitespace()) i++
            if (i >= n) break

            // 1. cycle 闭合
            if (body.startsWith("cycle", i) && (i + 5 >= n || !body[i + 5].isLetter())) {
                flushPoly(closed = true)
                cursor = subpathStart
                pendingConn = null
                i += 5
                continue
            }

            // 2. rectangle
            if (body.startsWith("rectangle", i) && (i + 9 >= n || !body[i + 9].isLetter())) {
                pendingConn = "rectangle"
                i += 9
                continue
            }

            // 3. grid
            if (body.startsWith("grid", i) && (i + 4 >= n || !body[i + 4].isLetter())) {
                pendingConn = "grid"
                i += 4
                continue
            }

            // 4. circle(...) / circle[radius=...]
            if (body.startsWith("circle", i) && (i + 6 >= n || !body[i + 6].isLetter())) {
                var j = i + 6
                while (j < n && body[j].isWhitespace()) j++
                val center = cursor
                if (j < n && body[j] == '(') {
                    val close = body.indexOf(')', j + 1)
                    if (close > j && center != null) {
                        val r = parseSingleLen(body.substring(j + 1, close))
                        if (r != null) {
                            val sr = r * ((kotlin.math.abs(tf.sx) + kotlin.math.abs(tf.sy)) / 2f)
                            ops += Op.Circle(center, sr, style.dashed, style.fill, style.color)
                        }
                        i = close + 1
                        continue
                    }
                } else if (j < n && body[j] == '[') {
                    val close = findMatchingBracket(body, j)
                    if (close > j && center != null) {
                        val rm = Regex("""radius\s*=\s*([+-]?\d+(?:\.\d+)?)\s*(cm|mm|pt|em)?""").find(body.substring(j + 1, close))
                        if (rm != null) {
                            val r = unitToCm(rm.groupValues[1].toFloat(), rm.groupValues[2])
                            val sr = r * ((kotlin.math.abs(tf.sx) + kotlin.math.abs(tf.sy)) / 2f)
                            ops += Op.Circle(center, sr, style.dashed, style.fill, style.color)
                        }
                        i = close + 1
                        continue
                    }
                }
                i += 6
                continue
            }

            // 5. ellipse
            if (body.startsWith("ellipse", i) && (i + 7 >= n || !body[i + 7].isLetter())) {
                var j = i + 7
                while (j < n && body[j].isWhitespace()) j++
                val center = cursor
                val rest = body.substring(j)
                val m1 = Regex("""^\(\s*([+-]?\d+(?:\.\d+)?)\s*(cm|mm|pt|em)?\s+and\s+([+-]?\d+(?:\.\d+)?)\s*(cm|mm|pt|em)?\s*\)""").find(rest)
                val m2 = if (m1 == null) Regex("""^\[\s*x\s*radius\s*=\s*([+-]?\d+(?:\.\d+)?)\s*(cm|mm|pt|em)?[^,\]]*,\s*y\s*radius\s*=\s*([+-]?\d+(?:\.\d+)?)\s*(cm|mm|pt|em)?[^\]]*\]""").find(rest) else null
                val hit = m1 ?: m2
                if (hit != null && center != null) {
                    val rx = unitToCm(hit.groupValues[1].toFloat(), hit.groupValues[2]) * kotlin.math.abs(tf.sx)
                    val ry = unitToCm(hit.groupValues[3].toFloat(), hit.groupValues[4]) * kotlin.math.abs(tf.sy)
                    ops += Op.Ellipse(center, rx, ry, style.dashed, style.fill, style.color)
                    i = j + hit.range.last + 1
                    continue
                }
                i += 7
                continue
            }

            // 6. arc
            if (body.startsWith("arc", i) && (i + 3 >= n || !body[i + 3].isLetter())) {
                var j = i + 3
                while (j < n && body[j].isWhitespace()) j++
                val startPt = cursor
                val m = Regex("""^\(\s*([+-]?\d+(?:\.\d+)?)\s*:\s*([+-]?\d+(?:\.\d+)?)\s*:\s*([+-]?\d+(?:\.\d+)?)(?:\s+and\s+([+-]?\d+(?:\.\d+)?))?\s*\)""")
                    .find(body.substring(j))
                if (m != null && startPt != null) {
                    val startDeg = m.groupValues[1].toFloat()
                    val endDeg = m.groupValues[2].toFloat()
                    val rx = m.groupValues[3].toFloat() * kotlin.math.abs(tf.sx)
                    val ry = m.groupValues[4].ifEmpty { m.groupValues[3] }.toFloat() * kotlin.math.abs(tf.sy)
                    val sRad = Math.toRadians(startDeg.toDouble())
                    val eRad = Math.toRadians(endDeg.toDouble())
                    val cx = startPt.first - (cos(sRad) * rx).toFloat()
                    val cy = startPt.second - (sin(sRad) * ry).toFloat()
                    ops += Op.Arc(cx to cy, rx, ry, startDeg, endDeg, style.dashed, style.color)
                    cursor = (cx + (cos(eRad) * rx).toFloat()) to (cy + (sin(eRad) * ry).toFloat())
                    i = j + m.range.last + 1
                    continue
                }
                i += 3
                continue
            }

            // 7. .. controls (c1) [and (c2)] ..
            if (body.startsWith("..", i)) {
                val ctrlMatch = Regex("""^\.\.\s*controls\s*(\+\+|\+)?\s*\(([^()]+)\)(?:\s*and\s*(\+\+|\+)?\s*\(([^()]+)\))?\s*\.\.""").find(body.substring(i))
                if (ctrlMatch != null && cursor != null) {
                    val base = cursor
                    val c1 = resolveCoordToken(ctrlMatch.groupValues[2], ctrlMatch.groupValues[1], base, tf, named)
                    val c2 = if (ctrlMatch.groupValues[4].isNotEmpty()) {
                        resolveCoordToken(ctrlMatch.groupValues[4], ctrlMatch.groupValues[3], base, tf, named)
                    } else c1
                    if (c1 != null && c2 != null) {
                        flushPoly()
                        pendingConn = "controls"
                        pendingCtrl1 = c1
                        pendingCtrl2 = c2
                        i += ctrlMatch.range.last + 1
                        continue
                    }
                }
                i += 2
                continue
            }

            // 8. to[...]
            if (body.startsWith("to", i) && (i + 2 >= n || !body[i + 2].isLetter())) {
                var j = i + 2
                while (j < n && body[j].isWhitespace()) j++
                var toOpt = ""
                if (j < n && body[j] == '[') {
                    val end = findMatchingBracket(body, j)
                    if (end > j) {
                        toOpt = body.substring(j + 1, end)
                        j = end + 1
                    }
                }
                pendingConn = "to"
                pendingToOpt = toOpt
                i = j
                continue
            }

            // 9. --, |-, -|
            if (body.startsWith("--", i)) { pendingConn = "--"; i += 2; continue }
            if (body.startsWith("|-", i)) { pendingConn = "|-"; i += 2; continue }
            if (body.startsWith("-|", i)) { pendingConn = "-|"; i += 2; continue }

            // 10. 内嵌 node[opt] (name) {text}
            if (body.startsWith("node", i) && (i + 4 >= n || !body[i + 4].isLetter())) {
                val parsed = parseInlineNodeAt(body, i + 4)
                if (parsed != null) {
                    val (ns, nextI) = parsed
                    if (pendingConn != null) {
                        // 位于连接符之后、目标点之前（如 `-- node[midway, left] {$E_{a1}$} (2,4)`）
                        pendingSegNodes += ns
                    } else if (cursor != null) {
                        if (!ns.name.isNullOrEmpty()) named[ns.name] = cursor
                        emitNodeOps(cursor, ns, tf, ops, isInline = true)
                    }
                    i = nextI
                    continue
                }
                i += 4
                continue
            }

            // 11. 坐标：++(...), +(...), (...)
            if (body[i] == '(' || body.startsWith("++(", i) || body.startsWith("+(", i)) {
                val relMode = when {
                    body.startsWith("++(", i) -> "++"
                    body.startsWith("+(", i) -> "+"
                    else -> ""
                }
                val open = i + relMode.length
                val close = body.indexOf(')', open + 1)
                if (close > open) {
                    val inside = body.substring(open + 1, close)
                    val pt = resolveCoordToken(inside, relMode, cursor, tf, named)
                    i = close + 1
                    if (pt != null) {
                        val prev = cursor
                        when (pendingConn) {
                            null -> {
                                // 新起点（move-to）：不与前一段连线
                                flushPoly()
                                currentPoly.add(pt)
                                subpathStart = pt
                            }
                            "--" -> {
                                if (prev != null) {
                                    if (currentPoly.isEmpty()) currentPoly.add(prev)
                                    currentPoly.add(pt)
                                    placePendingSegNodes(prev, pt)
                                } else {
                                    currentPoly.add(pt)
                                }
                            }
                            "|-" -> {
                                if (prev != null) {
                                    val corner = prev.first to pt.second
                                    if (currentPoly.isEmpty()) currentPoly.add(prev)
                                    currentPoly.add(corner)
                                    currentPoly.add(pt)
                                    placePendingSegNodes(prev, pt)
                                }
                            }
                            "-|" -> {
                                if (prev != null) {
                                    val corner = pt.first to prev.second
                                    if (currentPoly.isEmpty()) currentPoly.add(prev)
                                    currentPoly.add(corner)
                                    currentPoly.add(pt)
                                    placePendingSegNodes(prev, pt)
                                }
                            }
                            "rectangle" -> {
                                flushPoly()
                                if (prev != null) {
                                    ops += Op.Poly(
                                        pts = listOf(prev, pt.first to prev.second, pt, prev.first to pt.second, prev),
                                        closed = true,
                                        dashed = style.dashed,
                                        fill = style.fill,
                                        strokeColor = style.color,
                                    )
                                    placePendingSegNodes(prev, pt)
                                }
                            }
                            "grid" -> {
                                flushPoly()
                                if (prev != null) ops.addAll(grid(prev, pt))
                            }
                            "controls" -> {
                                if (prev != null && pendingCtrl1 != null && pendingCtrl2 != null) {
                                    ops += Op.Cubic(
                                        p0 = prev,
                                        c1 = pendingCtrl1,
                                        c2 = pendingCtrl2,
                                        p1 = pt,
                                        dashed = style.dashed,
                                        arrowStart = style.arrowStart,
                                        arrowEnd = style.arrowEnd,
                                        strokeColor = style.color,
                                    )
                                    placePendingSegNodes(prev, pt)
                                }
                                pendingCtrl1 = null
                                pendingCtrl2 = null
                            }
                            "to" -> {
                                if (prev != null) {
                                    val cubic = buildToCubic(prev, pt, pendingToOpt, style)
                                    if (cubic != null) {
                                        flushPoly()
                                        ops += cubic
                                    } else {
                                        if (currentPoly.isEmpty()) currentPoly.add(prev)
                                        currentPoly.add(pt)
                                    }
                                    placePendingSegNodes(prev, pt)
                                }
                                pendingToOpt = ""
                            }
                        }
                        // 只有 "+" 相对偏移不推进游标；绝对坐标与 "++" 均更新游标
                        if (relMode != "+") {
                            cursor = pt
                            if (subpathStart == null) subpathStart = pt
                        }
                        pendingConn = null
                        continue
                    }
                }
            }
            i++
        }
        flushPoly()
    }

    /** 把 `to[out=a, in=b]` / `to[bend left/right]` 转成精确三次贝塞尔曲线。 */
    private fun buildToCubic(
        p0: Pair<Float, Float>,
        p1: Pair<Float, Float>,
        opt: String,
        style: Style,
    ): Op.Cubic? {
        val lower = opt.lowercase()
        val dist = hypot((p1.first - p0.first).toDouble(), (p1.second - p0.second).toDouble()).toFloat()
        if (dist < 1e-4f) return null
        val outM = Regex("""\bout\s*=\s*([+-]?\d+(?:\.\d+)?)""").find(lower)
        val inM = Regex("""\bin\s*=\s*([+-]?\d+(?:\.\d+)?)""").find(lower)
        val looseness = Regex("""looseness\s*=\s*([+-]?\d+(?:\.\d+)?)""").find(lower)?.groupValues?.get(1)?.toFloatOrNull() ?: 1f
        if (outM != null || inM != null) {
            val baseAng = Math.toDegrees(kotlin.math.atan2((p1.second - p0.second).toDouble(), (p1.first - p0.first).toDouble())).toFloat()
            val outDeg = outM?.groupValues?.get(1)?.toFloatOrNull() ?: baseAng
            val inDeg = inM?.groupValues?.get(1)?.toFloatOrNull() ?: (baseAng + 180f)
            val handle = dist * 0.39f * looseness.coerceIn(0.3f, 2.5f)
            val oRad = Math.toRadians(outDeg.toDouble())
            val iRad = Math.toRadians(inDeg.toDouble())
            val c1 = (p0.first + (cos(oRad) * handle).toFloat()) to (p0.second + (sin(oRad) * handle).toFloat())
            val c2 = (p1.first + (cos(iRad) * handle).toFloat()) to (p1.second + (sin(iRad) * handle).toFloat())
            return Op.Cubic(p0, c1, c2, p1, style.dashed, style.arrowStart, style.arrowEnd, style.color)
        }
        val bendLeft = lower.contains("bend left")
        val bendRight = lower.contains("bend right")
        if (bendLeft || bendRight) {
            val deg = Regex("""bend\s+(?:left|right)\s*=\s*([+-]?\d+(?:\.\d+)?)""").find(lower)?.groupValues?.get(1)?.toFloatOrNull() ?: 30f
            val sign = if (bendLeft) 1f else -1f
            val baseAng = Math.toDegrees(kotlin.math.atan2((p1.second - p0.second).toDouble(), (p1.first - p0.first).toDouble())).toFloat()
            val oRad = Math.toRadians((baseAng + sign * deg).toDouble())
            val iRad = Math.toRadians((baseAng + 180f - sign * deg).toDouble())
            val handle = dist * 0.38f
            val c1 = (p0.first + (cos(oRad) * handle).toFloat()) to (p0.second + (sin(oRad) * handle).toFloat())
            val c2 = (p1.first + (cos(iRad) * handle).toFloat()) to (p1.second + (sin(iRad) * handle).toFloat())
            return Op.Cubic(p0, c1, c2, p1, style.dashed, style.arrowStart, style.arrowEnd, style.color)
        }
        return null
    }

    /** 解析 `\draw plot[smooth] coordinates { ... }` 与 `\draw plot[domain=a:b] (\x, {expr})` */
    private fun parsePlotInDraw(body: String, style: Style, tf: Xform, ops: MutableList<Op>): Boolean {
        val smooth = body.contains("smooth")
        val coordBlock = Regex("""plot\s*(?:\[[^\]]*\])?\s*coordinates\s*\{([^}]*)\}""").find(body)
        if (coordBlock != null) {
            val pts = ArrayList<Pair<Float, Float>>()
            Regex("""\(\s*([+-]?\d+(?:\.\d+)?)\s*,\s*([+-]?\d+(?:\.\d+)?)\s*\)""").findAll(coordBlock.groupValues[1]).forEach { m ->
                pts += tf.apply(m.groupValues[1].toFloat() to m.groupValues[2].toFloat())
            }
            if (pts.size >= 2) {
                ops += if (smooth) Op.SmoothCurve(pts, style.dashed, style.arrowStart, style.arrowEnd, style.color)
                else Op.Poly(pts, false, style.dashed, style.fill, style.arrowStart, style.arrowEnd, style.color)
                return true
            }
        }
        val exprPlot = Regex("""plot\s*(?:\[([^\]]*)\])?\s*\(\s*\\x\s*,\s*\{([^{}]+)\}\s*\)""").find(body)
        if (exprPlot != null) {
            val opts = exprPlot.groupValues[1]
            val dom = Regex("""domain\s*=\s*([+-]?\d+(?:\.\d+)?)\s*:\s*([+-]?\d+(?:\.\d+)?)""").find(opts)
            val a = dom?.groupValues?.get(1)?.toFloatOrNull() ?: -3f
            val b = dom?.groupValues?.get(2)?.toFloatOrNull() ?: 3f
            val expr = exprPlot.groupValues[2].replace("\\x", "x")
            val fn = PgfPlot.compileExpr(expr)
            if (fn != null && a < b) {
                val n = 40
                val pts = ArrayList<Pair<Float, Float>>(n)
                for (k in 0 until n) {
                    val x = a + (b - a) * k / (n - 1)
                    val y = fn(x)
                    if (y.isFinite()) pts += tf.apply(x to y)
                }
                if (pts.size >= 2) {
                    ops += Op.SmoothCurve(pts, style.dashed, style.arrowStart, style.arrowEnd, style.color)
                    return true
                }
            }
        }
        return false
    }

    private fun parseInlineNodeAt(body: String, start: Int): Pair<NodeSpec, Int>? {
        var i = start
        val n = body.length
        var opt = ""
        var name: String? = null
        var text = ""
        var foundBrace = false
        while (i < n) {
            while (i < n && body[i].isWhitespace()) i++
            if (i >= n) break
            when (body[i]) {
                '[' -> {
                    val end = findMatchingBracket(body, i)
                    if (end > i) {
                        val chunk = body.substring(i + 1, end)
                        opt = if (opt.isEmpty()) chunk else "$opt,$chunk"
                        i = end + 1
                    } else break
                }
                '(' -> {
                    if (name != null) break
                    val close = body.indexOf(')', i + 1)
                    if (close > i) {
                        val inside = body.substring(i + 1, close).trim()
                        if (!inside.contains(',') && !inside.contains(':')) {
                            name = inside
                            i = close + 1
                        } else break
                    } else break
                }
                '{' -> {
                    val br = LatexBodies.readBrace(body, i) ?: break
                    text = br.first
                    i = br.second
                    foundBrace = true
                    break
                }
                else -> break
            }
        }
        return if (foundBrace) NodeSpec(name, opt, text) to i else null
    }

    private fun parsePosFraction(lower: String): Float {
        Regex("""\bpos\s*=\s*([+-]?\d+(?:\.\d+)?)""").find(lower)?.groupValues?.get(1)?.toFloatOrNull()?.let {
            return it.coerceIn(0f, 1f)
        }
        return when {
            lower.contains("at start") -> 0f
            lower.contains("very near start") -> 0.125f
            lower.contains("near start") -> 0.25f
            lower.contains("near end") -> 0.75f
            lower.contains("very near end") -> 0.875f
            lower.contains("at end") -> 1f
            else -> 0.5f // midway 或连接符中间默认中点
        }
    }

    private fun resolveCoordToken(
        inside: String,
        relMode: String,
        cursor: Pair<Float, Float>?,
        tf: Xform,
        named: Map<String, Pair<Float, Float>>,
    ): Pair<Float, Float>? {
        if (relMode.isNotEmpty()) {
            val base = cursor ?: tf.apply(0f to 0f)
            val d = rawPoint(inside) ?: return null
            val td = tf.delta(d)
            return (base.first + td.first) to (base.second + td.second)
        }
        return resolveCoord(inside, tf, named)
    }

    private fun resolveCoord(
        inside: String,
        tf: Xform,
        named: Map<String, Pair<Float, Float>>,
    ): Pair<Float, Float>? {
        val t = inside.trim()
        // 支持正交投影 (A |- B) = (A.x, B.y) 与 (A -| B) = (B.x, A.y)
        if (t.contains("|-")) {
            val a = resolveCoord(t.substringBefore("|-"), tf, named)
            val b = resolveCoord(t.substringAfter("|-"), tf, named)
            if (a != null && b != null) return a.first to b.second
        }
        if (t.contains("-|")) {
            val a = resolveCoord(t.substringBefore("-|"), tf, named)
            val b = resolveCoord(t.substringAfter("-|"), tf, named)
            if (a != null && b != null) return b.first to a.second
        }
        // 命名坐标（含 .north / .south / .east / .west / .center 锚点后缀）
        named[t]?.let { return it }
        val dot = t.indexOf('.')
        if (dot > 0) {
            val baseName = t.substring(0, dot).trim()
            named[baseName]?.let { return it }
        }
        rawPoint(t)?.let { return tf.apply(it) }
        return null
    }

    private fun rawPoint(inside: String): Pair<Float, Float>? {
        val t = inside.trim()
        xy.matchEntire(t)?.let {
            val x = unitToCm(it.groupValues[1].toFloat(), it.groupValues[2])
            val y = unitToCm(it.groupValues[3].toFloat(), it.groupValues[4])
            return x to y
        }
        polar.matchEntire(t)?.let {
            val deg = it.groupValues[1].toDouble()
            val r = unitToCm(it.groupValues[2].toFloat(), it.groupValues[3])
            val rad = Math.toRadians(deg)
            return (cos(rad) * r).toFloat() to (sin(rad) * r).toFloat()
        }
        return null
    }

    private fun parseSingleLen(raw: String): Float? {
        val m = Regex("""^\s*([+-]?\d+(?:\.\d+)?)\s*(cm|mm|pt|em)?\s*$""").matchEntire(raw) ?: return null
        return unitToCm(m.groupValues[1].toFloat(), m.groupValues[2])
    }

    private fun unitToCm(value: Float, unit: String): Float = when (unit.lowercase()) {
        "mm" -> value * 0.1f
        "pt" -> value / 28.45f
        "em" -> value * 0.35f
        else -> value
    }

    private fun parseXform(opt: String): Xform {
        var sx = 1f
        var sy = 1f
        var tx = 0f
        var ty = 0f
        Regex("""\bscale\s*=\s*([+-]?\d+(?:\.\d+)?)""").find(opt)?.let {
            val s = it.groupValues[1].toFloatOrNull() ?: 1f
            sx *= s; sy *= s
        }
        Regex("""\bxscale\s*=\s*([+-]?\d+(?:\.\d+)?)""").find(opt)?.let {
            sx *= it.groupValues[1].toFloatOrNull() ?: 1f
        }
        Regex("""\byscale\s*=\s*([+-]?\d+(?:\.\d+)?)""").find(opt)?.let {
            sy *= it.groupValues[1].toFloatOrNull() ?: 1f
        }
        Regex("""\bshift\s*=\s*\{?\s*\(\s*([+-]?\d+(?:\.\d+)?)\s*(cm|mm|pt|em)?\s*,\s*([+-]?\d+(?:\.\d+)?)\s*(cm|mm|pt|em)?\s*\)\s*\}?""").find(opt)?.let {
            tx += unitToCm(it.groupValues[1].toFloat(), it.groupValues[2])
            ty += unitToCm(it.groupValues[3].toFloat(), it.groupValues[4])
        }
        Regex("""\bxshift\s*=\s*([+-]?\d+(?:\.\d+)?)\s*(cm|mm|pt|em)?""").find(opt)?.let {
            tx += unitToCm(it.groupValues[1].toFloat(), it.groupValues[2])
        }
        Regex("""\byshift\s*=\s*([+-]?\d+(?:\.\d+)?)\s*(cm|mm|pt|em)?""").find(opt)?.let {
            ty += unitToCm(it.groupValues[1].toFloat(), it.groupValues[2])
        }
        return Xform(sx, sy, tx, ty)
    }

    private fun expandForeach(src: String): String {
        if (!src.contains("\\foreach")) return src
        val out = StringBuilder(src.length)
        var i = 0
        while (i < src.length) {
            if (src.startsWith("\\foreach", i)) {
                val head = Regex("""\\foreach\s+(\\[A-Za-z]+)\s+in\s+\{([^{}]*)\}\s*""").matchAt(src, i)
                if (head != null) {
                    val varName = head.groupValues[1]
                    val items = expandRangeList(head.groupValues[2])
                    val bodyStart = head.range.last + 1
                    val braced = if (bodyStart < src.length && src[bodyStart] == '{') {
                        LatexBodies.readBrace(src, bodyStart)
                    } else null
                    if (braced != null && items.isNotEmpty()) {
                        for (v in items.take(64)) {
                            out.append(braced.first.replace(varName, v)).append('\n')
                        }
                        i = braced.second
                        continue
                    }
                }
            }
            out.append(src[i])
            i++
        }
        return out.toString()
    }

    private fun expandRangeList(raw: String): List<String> {
        val tokens = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val dots = tokens.indexOf("...")
        if (dots >= 1 && dots + 1 < tokens.size) {
            val start = tokens[0].toDoubleOrNull()
            val end = tokens[dots + 1].toDoubleOrNull()
            val second = if (dots >= 2) tokens[1].toDoubleOrNull() else null
            if (start != null && end != null) {
                val step = if (second != null && second != start) second - start else if (end >= start) 1.0 else -1.0
                if (step != 0.0) {
                    val res = ArrayList<String>()
                    var cur = start
                    var guard = 0
                    while (((step > 0 && cur <= end + 1e-6) || (step < 0 && cur >= end - 1e-6)) && guard < 64) {
                        res += if (cur == cur.toInt().toDouble()) cur.toInt().toString() else cur.toString()
                        cur += step
                        guard++
                    }
                    return res
                }
            }
        }
        return tokens
    }

    private fun extractLeadingOpt(body: String): Pair<String, String> {
        val trimmed = body.trimStart()
        if (!trimmed.startsWith("[")) return "" to body
        val close = findMatchingBracket(trimmed, 0)
        if (close < 0) return "" to body
        return trimmed.substring(1, close) to trimmed.substring(close + 1)
    }

    private fun parseStyle(cmd: String, opt: String): Style {
        val lower = opt.lowercase()
        val fill = cmd == "fill" || cmd == "filldraw" || (Regex("""\bfill\b""").containsMatchIn(lower) && !lower.contains("fill=none"))
        val dashed = lower.contains("dashed") || lower.contains("dotted")
        val arrowBoth = opt.contains("<->") || opt.contains("<-->") || lower.contains("stealth-stealth") || lower.contains("latex-latex")
        val arrowEnd = arrowBoth || opt.contains("->") || lower.contains("-stealth") || lower.contains("-latex")
        val arrowStart = arrowBoth || opt.contains("<-") || lower.contains("stealth-") || lower.contains("latex-")
        val color = knownColors.firstOrNull { Regex("""\b$it\b""").containsMatchIn(lower) }
        return Style(dashed, fill, arrowStart, arrowEnd, color, draw = cmd != "fill")
    }

    private fun grid(a: Pair<Float, Float>, b: Pair<Float, Float>): List<Op> {
        val out = ArrayList<Op>()
        val x0 = minOf(a.first, b.first).toInt()
        val x1 = maxOf(a.first, b.first).toInt()
        val y0 = minOf(a.second, b.second).toInt()
        val y1 = maxOf(a.second, b.second).toInt()
        for (x in x0..x1) out += Op.Poly(listOf(x.toFloat() to y0.toFloat(), x.toFloat() to y1.toFloat()))
        for (y in y0..y1) out += Op.Poly(listOf(x0.toFloat() to y.toFloat(), x1.toFloat() to y.toFloat()))
        return out
    }

    private fun readCommandWord(src: String, slashIdx: Int): String {
        var j = slashIdx + 1
        while (j < src.length && src[j].isLetter()) j++
        return src.substring(slashIdx + 1, j)
    }

    /** 跳过平衡花括号与方括号查找 TikZ 语句结束分号 `;`。 */
    private fun findStmtEnd(src: String, start: Int): Int {
        var brace = 0
        var bracket = 0
        var i = start
        while (i < src.length) {
            when (src[i]) {
                '\\' -> i++
                '{' -> brace++
                '}' -> if (brace > 0) brace--
                '[' -> if (brace == 0) bracket++
                ']' -> if (brace == 0 && bracket > 0) bracket--
                ';' -> if (brace == 0 && bracket == 0) return i
            }
            i++
        }
        return -1
    }

    private fun findMatchingBracket(src: String, open: Int): Int {
        var depth = 0
        var brace = 0
        for (i in open until src.length) {
            when (src[i]) {
                '{' -> brace++
                '}' -> if (brace > 0) brace--
                '[' -> if (brace == 0) depth++
                ']' -> if (brace == 0) {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return -1
    }

    private fun findMatchingScopeEnd(src: String, start: Int): Int? {
        var depth = 1
        var i = start
        while (i < src.length) {
            if (src.startsWith("\\begin{scope}", i)) { depth++; i += 13; continue }
            if (src.startsWith("\\end{scope}", i)) {
                depth--
                if (depth == 0) return i
                i += 11
                continue
            }
            i++
        }
        return null
    }
}
