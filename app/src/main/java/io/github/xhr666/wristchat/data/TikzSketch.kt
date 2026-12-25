package io.github.xhr666.wristchat.data

import kotlin.math.cos
import kotlin.math.sin

/**
 * TikZ 离线矢量草图解析器：
 * 支持 `\draw`/`\fill`/`\filldraw`/`\path` 折线、矩形、网格、圆、椭圆、圆弧、三次贝塞尔曲线、
 * 箭头/虚线/颜色样式、`\coordinate`/`\node` 命名坐标引用、简单 `\foreach` 展开以及内嵌 pgfplots 曲线。
 */
object TikzSketch {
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

        data class Label(val at: Pair<Float, Float>, val text: String) : Op()
        data class Curve(val pts: List<Pair<Float, Float>>) : Op()
    }

    private data class Style(
        val dashed: Boolean,
        val fill: Boolean,
        val arrowStart: Boolean,
        val arrowEnd: Boolean,
        val color: String?,
    )

    private val xy = Regex("""^\s*([+-]?\d+(?:\.\d+)?)(?:cm|mm|pt|em)?\s*,\s*([+-]?\d+(?:\.\d+)?)(?:cm|mm|pt|em)?\s*$""")
    private val polar = Regex("""^\s*([+-]?\d+(?:\.\d+)?)\s*:\s*([+-]?\d+(?:\.\d+)?)(?:cm|mm|pt|em)?\s*$""")
    private val knownColors = listOf("red", "blue", "green", "orange", "purple", "gray", "grey", "cyan", "teal", "yellow", "magenta", "brown")

    fun parse(src: String): List<Op>? {
        val expanded = expandForeach(src)
        val named = collectNamedCoords(expanded)
        val ops = ArrayList<Op>()

        Regex("""\\(draw|filldraw|fill|path)\b([^;]*);""").findAll(expanded).forEach { m ->
            val cmd = m.groupValues[1]
            val rawBody = m.groupValues[2]
            val opt = extractLeadingOpt(rawBody)
            val style = parseStyle(cmd, opt.first)
            val body = opt.second
            val pts = pathPoints(body, named)

            // 沿线内嵌 node[...] {文字}
            parseInlineNodes(body, pts, named, ops)

            when {
                body.contains("controls") && pts.size >= 3 -> {
                    val p0 = pts[0]
                    val c1 = pts[1]
                    val c2 = if (pts.size >= 4) pts[2] else pts[1]
                    val p1 = pts.last()
                    ops += Op.Cubic(p0, c1, c2, p1, style.dashed, style.arrowStart, style.arrowEnd, style.color)
                }
                body.contains("rectangle") && pts.size >= 2 -> {
                    val a = pts[0]
                    val b = pts[1]
                    ops += Op.Poly(
                        listOf(a, b.first to a.second, b, a.first to b.second, a),
                        closed = true, dashed = style.dashed, fill = style.fill, strokeColor = style.color,
                    )
                }
                body.contains("grid") && pts.size >= 2 -> ops.addAll(grid(pts[0], pts[1]))
                parseEllipse(body, pts, style)?.let { ops += it; true } == true -> Unit
                parseArc(body, pts, style)?.let { ops += it; true } == true -> Unit
                Regex("""circle\s*(?:\(\s*([+-]?\d+(?:\.\d+)?)(?:cm|mm|pt|em)?\s*\)|\[\s*radius\s*=\s*([+-]?\d+(?:\.\d+)?)[^\]]*\])""")
                    .find(body)?.let { c ->
                        val r = (c.groupValues[1].ifEmpty { c.groupValues[2] }).toFloatOrNull()
                        if (r != null && pts.isNotEmpty()) {
                            ops += Op.Circle(pts.first(), r, style.dashed, style.fill, style.color)
                        }
                        true
                    } == true -> Unit
                pts.size >= 2 -> {
                    val closed = body.contains("cycle")
                    val polyPts = if (closed && pts.first() != pts.last()) pts + pts.first() else pts
                    ops += Op.Poly(polyPts, closed, style.dashed, style.fill, style.arrowStart, style.arrowEnd, style.color)
                }
            }
        }

        Regex("""\\node\b([^;]*);""").findAll(expanded).forEach { m ->
            val body = m.groupValues[1]
            val at = resolveNodePos(body, named) ?: return@forEach
            val text = Regex("""\{([^{}]*)\}""").findAll(body).lastOrNull()?.groupValues?.get(1) ?: return@forEach
            val cleaned = plainLabel(text)
            if (cleaned.isNotEmpty()) ops += Op.Label(at, cleaned)
        }

        PgfPlot.series(expanded)?.let { ops += Op.Curve(it.points) }
        return ops.ifEmpty { null }
    }

    /** 同一段里既有曲线又有节点时画草图，只有曲线没有节点时交给坐标图渲染。 */
    fun drawLabels(src: String): Boolean {
        val sketch = parse(src) ?: return false
        return PgfPlot.series(src) == null || sketch.any { it is Op.Label }
    }

    fun plainLabel(raw: String): String {
        var s = raw
        s = Regex("""\\(?:textbf|textit|emph|textrm|text|mbox)\{([^{}]*)\}""").replace(s) { it.groupValues[1] }
        s = s.replace("$", "")
        s = Regex("""\\begin\{[^{}]*\}""").replace(s, "")
        s = Regex("""\\end\{[^{}]*\}""").replace(s, "")
        s = Regex("""\\[a-zA-Z]+""").replace(s, "")
        return s.trim()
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

    private fun collectNamedCoords(src: String): Map<String, Pair<Float, Float>> {
        val map = LinkedHashMap<String, Pair<Float, Float>>()
        Regex("""\\coordinate\s*(?:\[[^\]]*\])?\s*\(([^()]+)\)\s*at\s*\(([^()]+)\)\s*;""").findAll(src).forEach { m ->
            val name = m.groupValues[1].trim()
            val pt = pointOf(m.groupValues[2], map)
            if (name.isNotEmpty() && pt != null) map[name] = pt
        }
        Regex("""\\node\s*(?:\[[^\]]*\])?\s*\(([^()]+)\)\s*(?:\[[^\]]*\])?\s*at\s*\(([^()]+)\)""").findAll(src).forEach { m ->
            val name = m.groupValues[1].trim()
            val pt = pointOf(m.groupValues[2], map)
            if (name.isNotEmpty() && pt != null) map[name] = pt
        }
        return map
    }

    private fun resolveNodePos(body: String, named: Map<String, Pair<Float, Float>>): Pair<Float, Float>? {
        val atMatch = Regex("""at\s*\(([^()]+)\)""").find(body)
        if (atMatch != null) {
            pointOf(atMatch.groupValues[1], named)?.let { return it }
        }
        return pathPoints(body, named).lastOrNull()
    }

    private fun extractLeadingOpt(body: String): Pair<String, String> {
        val trimmed = body.trimStart()
        if (!trimmed.startsWith("[")) return "" to body
        val close = trimmed.indexOf(']')
        if (close < 0) return "" to body
        return trimmed.substring(1, close) to trimmed.substring(close + 1)
    }

    private fun parseStyle(cmd: String, opt: String): Style {
        val lower = opt.lowercase()
        val fill = cmd == "fill" || cmd == "filldraw" || Regex("""\bfill\b""").containsMatchIn(lower)
        val dashed = lower.contains("dashed") || lower.contains("dotted")
        val arrowBoth = opt.contains("<->") || opt.contains("<-->")
        val arrowEnd = arrowBoth || opt.contains("->") || lower.contains("-stealth") || lower.contains("-latex")
        val arrowStart = arrowBoth || opt.contains("<-") || lower.contains("stealth-") || lower.contains("latex-")
        val color = knownColors.firstOrNull { Regex("""\b$it\b""").containsMatchIn(lower) }
        return Style(dashed, fill, arrowStart, arrowEnd, color)
    }

    private fun parseEllipse(body: String, pts: List<Pair<Float, Float>>, style: Style): Op.Ellipse? {
        if (pts.isEmpty()) return null
        val m1 = Regex("""ellipse\s*\(\s*([+-]?\d+(?:\.\d+)?)(?:cm|mm|pt|em)?\s+and\s+([+-]?\d+(?:\.\d+)?)(?:cm|mm|pt|em)?\s*\)""").find(body)
        if (m1 != null) {
            return Op.Ellipse(pts.first(), m1.groupValues[1].toFloat(), m1.groupValues[2].toFloat(), style.dashed, style.fill, style.color)
        }
        val m2 = Regex("""ellipse\s*\[\s*x\s*radius\s*=\s*([+-]?\d+(?:\.\d+)?)[^,\]]*,\s*y\s*radius\s*=\s*([+-]?\d+(?:\.\d+)?)[^\]]*\]""").find(body)
        if (m2 != null) {
            return Op.Ellipse(pts.first(), m2.groupValues[1].toFloat(), m2.groupValues[2].toFloat(), style.dashed, style.fill, style.color)
        }
        return null
    }

    private fun parseArc(body: String, pts: List<Pair<Float, Float>>, style: Style): Op.Arc? {
        if (pts.isEmpty()) return null
        val m = Regex("""arc\s*\(\s*([+-]?\d+(?:\.\d+)?)\s*:\s*([+-]?\d+(?:\.\d+)?)\s*:\s*([+-]?\d+(?:\.\d+)?)(?:\s+and\s+([+-]?\d+(?:\.\d+)?))?\s*\)""").find(body)
            ?: return null
        val startDeg = m.groupValues[1].toFloat()
        val endDeg = m.groupValues[2].toFloat()
        val rx = m.groupValues[3].toFloat()
        val ry = m.groupValues[4].ifEmpty { m.groupValues[3] }.toFloat()
        val startPt = pts.first()
        val sRad = Math.toRadians(startDeg.toDouble())
        val cx = startPt.first - (cos(sRad) * rx).toFloat()
        val cy = startPt.second - (sin(sRad) * ry).toFloat()
        return Op.Arc(cx to cy, rx, ry, startDeg, endDeg, style.dashed, style.color)
    }

    private fun parseInlineNodes(
        body: String,
        pts: List<Pair<Float, Float>>,
        named: Map<String, Pair<Float, Float>>,
        ops: MutableList<Op>,
    ) {
        if (pts.isEmpty()) return
        Regex("""node\s*(?:\[[^\]]*\])?\s*\{([^{}]*)\}""").findAll(body).forEach { m ->
            val label = plainLabel(m.groupValues[1])
            if (label.isEmpty()) return@forEach
            val prefixPts = pathPoints(body.substring(0, m.range.first), named)
            val at = when {
                prefixPts.size >= 2 && body.substring(0, m.range.first).trimEnd().let { it.endsWith("--") || it.contains("--") } ->
                    prefixPts.last()
                prefixPts.isNotEmpty() -> prefixPts.last()
                else -> pts.last()
            }
            ops += Op.Label(at, label)
        }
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

    private fun pathPoints(body: String, named: Map<String, Pair<Float, Float>>): List<Pair<Float, Float>> {
        val pts = ArrayList<Pair<Float, Float>>()
        var cursor = 0f to 0f
        var i = 0
        while (i < body.length) {
            if (body.startsWith("cycle", i)) {
                if (pts.isNotEmpty()) pts += pts.first()
                i += 5
                continue
            }
            // 跳过 circle(...), ellipse(...), arc(...) 的参数括号
            if (body.startsWith("circle", i) || body.startsWith("ellipse", i) || body.startsWith("arc", i)) {
                val pOpen = body.indexOf('(', i)
                val pClose = if (pOpen >= 0) body.indexOf(')', pOpen + 1) else -1
                if (pClose > pOpen) {
                    i = pClose + 1
                    continue
                }
            }
            val open = body.indexOf('(', i)
            if (open < 0) break
            val close = body.indexOf(')', open + 1)
            if (close < 0) break
            val inside = body.substring(open + 1, close)
            val rel = open > 0 && body[open - 1] == '+'
            val both = open > 1 && body[open - 2] == '+' && body[open - 1] == '+'
            val point = pointOf(inside, named)
            if (point != null) {
                val abs = when {
                    both -> cursor.first + point.first to cursor.second + point.second
                    rel -> (pts.lastOrNull() ?: cursor).let { it.first + point.first to it.second + point.second }
                    else -> point
                }
                if (both) cursor = abs
                pts += abs
            }
            i = close + 1
        }
        return pts
    }

    private fun pointOf(inside: String, named: Map<String, Pair<Float, Float>>): Pair<Float, Float>? {
        val t = inside.trim()
        named[t]?.let { return it }
        xy.matchEntire(t)?.let { return it.groupValues[1].toFloat() to it.groupValues[2].toFloat() }
        polar.matchEntire(t)?.let {
            val deg = it.groupValues[1].toDouble()
            val r = it.groupValues[2].toFloat()
            val rad = Math.toRadians(deg)
            return (cos(rad) * r).toFloat() to (sin(rad) * r).toFloat()
        }
        return null
    }
}
