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

    private val coord = Regex("""\(\s*([+-]?\d+(?:\.\d+)?)\s*,\s*([+-]?\d+(?:\.\d+)?)\s*\)""")

    fun parse(src: String): List<Op>? {
        val ops = ArrayList<Op>()
        Regex("""\\(?:draw|fill)\b([^;]*);""").findAll(src).forEach { m ->
            val body = m.groupValues[1]
            val circle = Regex("""circle\s*\(\s*([+-]?\d+(?:\.\d+)?)\s*\)""").find(body)
            val pts = coord.findAll(body).map { it.groupValues[1].toFloat() to it.groupValues[2].toFloat() }.toList()
            if (circle != null && pts.isNotEmpty()) ops += Op.Circle(pts.first(), circle.groupValues[1].toFloat())
            else if (pts.size >= 2) ops += Op.Poly(pts)
        }
        Regex("""\\node\b([^;]*);""").findAll(src).forEach { m ->
            val body = m.groupValues[1]
            val at = coord.find(body) ?: return@forEach
            val text = Regex("""\{([^{}]*)\}""").findAll(body).lastOrNull()?.groupValues?.get(1) ?: return@forEach
            ops += Op.Label(at.groupValues[1].toFloat() to at.groupValues[2].toFloat(), text)
        }
        PgfPlot.series(src)?.let { ops += Op.Curve(it.points) }
        return ops.ifEmpty { null }
    }
}
