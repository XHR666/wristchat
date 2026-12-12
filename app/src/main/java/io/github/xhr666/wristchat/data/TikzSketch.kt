package io.github.xhr666.wristchat.data

/**
 * tikz 里能直接画出来的部分：`\draw` 折线、圆，`\node`，以及原来的 pgfplots 曲线。
 * 装饰、阴影和矩阵节点不在这里。
 */
object TikzSketch {
    sealed class Op {
        data class Poly(val pts: List<Pair<Float, Float>>) : Op()
        data class Circle(val c: Pair<Float, Float>, val r: Float) : Op()
        data class Label(val at: Pair<Float, Float>, val text: String) : Op()
        data class Curve(val pts: List<Pair<Float, Float>>) : Op()
    }

    private val xy = Regex("""([+-]?\d+(?:\.\d+)?)(?:cm|mm|pt|em)?\s*,\s*([+-]?\d+(?:\.\d+)?)(?:cm|mm|pt|em)?""")
    private val polar = Regex("""([+-]?\d+(?:\.\d+)?)\s*:\s*([+-]?\d+(?:\.\d+)?)(?:cm|mm|pt|em)?""")

    fun parse(src: String): List<Op>? {
        val ops = ArrayList<Op>()
        Regex("""\\(?:draw|fill|path)\b([^;]*);""").findAll(src).forEach { m ->
            val body = m.groupValues[1]
            val pts = pathPoints(body)
            when {
                body.contains("rectangle") && pts.size >= 2 -> {
                    val a = pts[0]
                    val b = pts[1]
                    ops += Op.Poly(listOf(a, b.first to a.second, b, a.first to b.second, a))
                }
                body.contains("grid") && pts.size >= 2 -> ops.addAll(grid(pts[0], pts[1]))
                Regex("""circle\s*\(\s*([+-]?\d+(?:\.\d+)?)""").find(body)?.let { c ->
                    if (pts.isNotEmpty()) ops += Op.Circle(pts.first(), c.groupValues[1].toFloat())
                    true
                } == true -> Unit
                pts.size >= 2 -> ops += Op.Poly(if (body.contains("cycle") && pts.first() != pts.last()) pts + pts.first() else pts)
            }
        }
        Regex("""\\node\b([^;]*);""").findAll(src).forEach { m ->
            val body = m.groupValues[1]
            val at = pathPoints(body).lastOrNull() ?: return@forEach
            val text = Regex("""\{([^{}]*)\}""").findAll(body).lastOrNull()?.groupValues?.get(1) ?: return@forEach
            ops += Op.Label(at, plainLabel(text))
        }
        PgfPlot.series(src)?.let { ops += Op.Curve(it.points) }
        return ops.ifEmpty { null }
    }

    /**
     * 同一段里既有曲线又有节点时，画这张草图，节点才不会被坐标图提前截走。
     * 只有曲线、没有节点时，交给带坐标框的图。
     */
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

    private fun pathPoints(body: String): List<Pair<Float, Float>> {
        val pts = ArrayList<Pair<Float, Float>>()
        var cursor = 0f to 0f
        var i = 0
        while (i < body.length) {
            if (body.startsWith("cycle", i)) {
                if (pts.isNotEmpty()) pts += pts.first()
                i += 5
                continue
            }
            val open = body.indexOf('(', i)
            if (open < 0) break
            val close = body.indexOf(')', open + 1)
            if (close < 0) break
            val inside = body.substring(open + 1, close)
            val rel = open > 0 && body[open - 1] == '+'
            val both = open > 1 && body[open - 2] == '+' && body[open - 1] == '+'
            val point = pointOf(inside)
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

    private fun pointOf(inside: String): Pair<Float, Float>? {
        xy.find(inside)?.let { return it.groupValues[1].toFloat() to it.groupValues[2].toFloat() }
        polar.find(inside)?.let {
            val deg = it.groupValues[1].toDouble()
            val r = it.groupValues[2].toFloat()
            val rad = Math.toRadians(deg)
            return (kotlin.math.cos(rad) * r).toFloat() to (kotlin.math.sin(rad) * r).toFloat()
        }
        return null
    }
}
