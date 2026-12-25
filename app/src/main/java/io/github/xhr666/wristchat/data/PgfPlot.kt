package io.github.xhr666.wristchat.data

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * pgfplots 图表解析器：支持多系列 `\addplot`、坐标点集、表格数据、函数表达式（含隐式乘法如 `2x`）、
 * 柱状图（`ybar`）、散点图（`only marks`）、网格、标题与图例。
 */
object PgfPlot {
    enum class PlotStyle { LINE, BAR, SCATTER }

    class Series(
        val points: List<Pair<Float, Float>>,
        val smooth: Boolean = false,
        val xlabel: String = "",
        val ylabel: String = "",
    )

    data class PlotSeries(
        val points: List<Pair<Float, Float>>,
        val style: PlotStyle = PlotStyle.LINE,
        val smooth: Boolean = false,
        val legend: String = "",
        val color: String? = null,
    )

    data class Chart(
        val series: List<PlotSeries>,
        val title: String = "",
        val xlabel: String = "",
        val ylabel: String = "",
        val grid: Boolean = false,
        val xLabels: List<String> = emptyList(),
    )

    private val colors = listOf("red", "blue", "green", "orange", "purple", "teal", "cyan", "magenta", "gray")

    fun series(src: String): Series? {
        val c = chart(src) ?: return null
        val first = c.series.firstOrNull() ?: return null
        return Series(first.points, first.smooth, c.xlabel, c.ylabel)
    }

    fun chart(src: String): Chart? {
        val text = stripUnits(src)
        val axisOpts = extractAxisOptions(text)
        val title = axisLabel(text, "title")
        val xlabel = axisLabel(text, "xlabel")
        val ylabel = axisLabel(text, "ylabel")
        val grid = Regex("""grid\s*=\s*(?:major|both|minor|true)""").containsMatchIn(axisOpts)
        val defaultBar = Regex("""\b(?:ybar|xbar)\b""").containsMatchIn(axisOpts)
        val defaultScatter = Regex("""\bonly\s+marks\b|\bscatter\b""").containsMatchIn(axisOpts)
        val axisDomain = extractDomain(axisOpts)
        val symbolic = extractListOpt(axisOpts, "symbolic\\s+x\\s+coords")
            .ifEmpty { extractListOpt(axisOpts, "xticklabels") }
        val legendList = extractLegendEntries(text)

        val plots = ArrayList<PlotSeries>()
        val addPlotRegex = Regex("""\\addplot\+?\s*(\[[^\]]*\])?\s*([^;]+);""")
        val matches = addPlotRegex.findAll(text).toList()
        if (matches.isEmpty()) {
            // 兼容没有分号结尾的单段 addplot
            val pts = coordinates(text, symbolic) ?: expression(text, axisDomain) ?: return null
            val smooth = Regex("""\\addplot\+?\s*\[[^\]]*smooth""").containsMatchIn(text)
            val style = when {
                defaultBar -> PlotStyle.BAR
                defaultScatter -> PlotStyle.SCATTER
                else -> PlotStyle.LINE
            }
            plots += PlotSeries(pts, style, smooth, legendList.firstOrNull().orEmpty(), null)
        } else {
            matches.forEachIndexed { idx, m ->
                val opt = m.groupValues[1]
                val body = m.groupValues[2].trim()
                val domain = extractDomain(opt) ?: axisDomain
                val pts = when {
                    body.contains("coordinates") -> coordinates(body, symbolic)
                    body.contains("table") -> tablePoints(body, symbolic)
                    else -> {
                        val braced = Regex("""\{([^{}]+)\}""").find(body)?.groupValues?.get(1)
                        if (braced != null) evaluateExprPoints(braced.trim(), domain, opt.contains("smooth"))
                        else null
                    }
                } ?: return@forEachIndexed
                val style = when {
                    Regex("""\b(?:ybar|xbar)\b""").containsMatchIn(opt) -> PlotStyle.BAR
                    Regex("""\bonly\s+marks\b|\bscatter\b""").containsMatchIn(opt) -> PlotStyle.SCATTER
                    body.contains("coordinates") && defaultBar -> PlotStyle.BAR
                    defaultBar && !body.contains("{") -> PlotStyle.BAR
                    defaultScatter -> PlotStyle.SCATTER
                    else -> PlotStyle.LINE
                }
                val smooth = opt.contains("smooth") || (style == PlotStyle.LINE && !body.contains("coordinates") && !body.contains("table"))
                val color = colors.firstOrNull { Regex("""\b$it\b""").containsMatchIn(opt.lowercase()) }
                plots += PlotSeries(
                    points = pts,
                    style = style,
                    smooth = smooth,
                    legend = legendList.getOrElse(idx) { "" },
                    color = color,
                )
            }
        }
        if (plots.isEmpty()) return null
        return Chart(plots, title, xlabel, ylabel, grid, symbolic)
    }

    internal fun compileExpr(expr: String): ((Float) -> Float)? = Eval.compile(expr)

    private fun extractAxisOptions(src: String): String {
        val m = Regex("""\\begin\{axis\}\s*\[([\s\S]*?)\]""").find(src)
        return m?.groupValues?.get(1) ?: ""
    }

    private fun axisLabel(src: String, name: String): String {
        val mBrace = Regex("""\b$name\s*=\s*\{([^{}]*)\}""").find(src)
        if (mBrace != null) return mBrace.groupValues[1].replace(Regex("""\\[a-zA-Z]+"""), "").trim()
        val mPlain = Regex("""\b$name\s*=\s*([^,\]\n]+)""").find(src)
        return mPlain?.groupValues?.get(1)?.replace(Regex("""\\[a-zA-Z]+"""), "")?.trim() ?: ""
    }

    private fun extractListOpt(opts: String, keyRegex: String): List<String> {
        val m = Regex("""$keyRegex\s*=\s*\{([^{}]*)\}""").find(opts) ?: return emptyList()
        return m.groupValues[1].split(',').map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun extractLegendEntries(src: String): List<String> {
        val out = ArrayList<String>()
        Regex("""legend\s+entries\s*=\s*\{([^{}]*)\}""").find(src)?.let { m ->
            out.addAll(m.groupValues[1].split(',').map { it.trim() }.filter { it.isNotEmpty() })
        }
        if (out.isEmpty()) {
            Regex("""\\addlegendentry\s*\{([^{}]*)\}""").findAll(src).forEach { m ->
                out += m.groupValues[1].trim()
            }
        }
        return out
    }

    private fun extractDomain(src: String): Pair<Float, Float>? {
        val domain = Regex("""domain\s*=\s*([+-]?\d+(?:\.\d+)?)\s*:\s*([+-]?\d+(?:\.\d+)?)""").find(src) ?: return null
        val a = domain.groupValues[1].toFloatOrNull() ?: return null
        val b = domain.groupValues[2].toFloatOrNull() ?: return null
        return if (a < b) a to b else null
    }

    private fun stripUnits(src: String): String {
        var s = src
        val units = mapOf(
            "per" to "/", "mol" to "mol", "mole" to "mol", "liter" to "L", "litre" to "L",
            "gram" to "g", "meter" to "m", "metre" to "m", "second" to "s", "kelvin" to "K",
            "joule" to "J", "kilo" to "k", "celsius" to "°C",
        )
        fun expand(body: String) = Regex("""\\([A-Za-z]+)""").replace(body) { units[it.groupValues[1]] ?: "" }
        s = Regex("""\\(?:SI|qty)\{([^{}]*)\}\{([^{}]*)\}""").replace(s) { it.groupValues[1] + " " + expand(it.groupValues[2]) }
        s = Regex("""\\(?:si|unit|pu)\{([^{}]*)\}""").replace(s) { expand(it.groupValues[1]) }
        return s
    }

    private fun coordinates(src: String, symbolic: List<String>): List<Pair<Float, Float>>? {
        val block = Regex("""coordinates\s*\{([^}]*)\}""").find(src) ?: return null
        val pts = ArrayList<Pair<Float, Float>>()
        Regex("""\(\s*([^,()]+?)\s*,\s*([+-]?\d+(?:\.\d+)?)\s*\)""").findAll(block.groupValues[1]).forEach { m ->
            val rawX = m.groupValues[1].trim()
            val y = m.groupValues[2].toFloatOrNull() ?: return@forEach
            val x = rawX.toFloatOrNull() ?: symbolic.indexOf(rawX).takeIf { it >= 0 }?.toFloat() ?: pts.size.toFloat()
            pts += x to y
        }
        return if (pts.size >= 2) pts else null
    }

    private fun tablePoints(src: String, symbolic: List<String>): List<Pair<Float, Float>>? {
        val block = Regex("""table(?:\[[^\]]*\])?\s*\{([^}]*)\}""").find(src) ?: return null
        val pts = ArrayList<Pair<Float, Float>>()
        block.groupValues[1].lineSequence().forEach { line ->
            val cols = line.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (cols.size >= 2) {
                val y = cols[1].toFloatOrNull() ?: return@forEach
                val x = cols[0].toFloatOrNull() ?: symbolic.indexOf(cols[0]).takeIf { it >= 0 }?.toFloat() ?: return@forEach
                pts += x to y
            }
        }
        return if (pts.size >= 2) pts else null
    }

    private fun expression(src: String, fallbackDomain: Pair<Float, Float>?): List<Pair<Float, Float>>? {
        val expr = Regex("""\\addplot\+?(?:\[[^\]]*\])?\s*\{([^{}]+)\}""").find(src) ?: return null
        val domain = extractDomain(src) ?: fallbackDomain
        return evaluateExprPoints(expr.groupValues[1].trim(), domain, Regex("""smooth""").containsMatchIn(src))
    }

    private fun evaluateExprPoints(
        exprText: String,
        domain: Pair<Float, Float>?,
        smooth: Boolean,
    ): List<Pair<Float, Float>>? {
        val a = domain?.first ?: -5f
        val b = domain?.second ?: 5f
        if (!(a < b)) return null
        val fn = Eval.compile(exprText) ?: return null
        val n = if (smooth) 48 else 32
        val pts = ArrayList<Pair<Float, Float>>(n)
        for (i in 0 until n) {
            val x = a + (b - a) * i / (n - 1)
            val y = fn(x)
            if (!y.isFinite()) return null
            pts.add(x to y)
        }
        return pts
    }

    private object Eval {
        fun compile(src: String): ((Float) -> Float)? {
            val cleaned = src.replace("**", "^").replace("np.", "").replace("math.", "")
            val p = Parser(cleaned)
            val fn = p.expr() ?: return null
            p.skip()
            if (p.i != cleaned.length) return null
            return fn
        }

        private class Parser(val s: String) {
            var i = 0
            fun skip() { while (i < s.length && s[i].isWhitespace()) i++ }
            fun peek(): Char? = if (i < s.length) s[i] else null

            fun expr(): ((Float) -> Float)? {
                var left = term() ?: return null
                while (true) {
                    skip()
                    when (peek()) {
                        '+' -> { i++; val r = term() ?: return null; val l = left; left = { x -> l(x) + r(x) } }
                        '-' -> { i++; val r = term() ?: return null; val l = left; left = { x -> l(x) - r(x) } }
                        else -> return left
                    }
                }
            }

            fun term(): ((Float) -> Float)? {
                var left = power() ?: return null
                while (true) {
                    skip()
                    when (val ch = peek()) {
                        '*' -> { i++; val r = power() ?: return null; val l = left; left = { x -> l(x) * r(x) } }
                        '/' -> { i++; val r = power() ?: return null; val l = left; left = { x -> l(x) / r(x) } }
                        // 隐式乘法：如 2x、3sin(x)、2(x+1)
                        '(', in 'a'..'z', in 'A'..'Z' -> {
                            val r = power() ?: return null
                            val l = left
                            left = { x -> l(x) * r(x) }
                        }
                        else -> return left
                    }
                }
            }

            fun power(): ((Float) -> Float)? {
                val base = unary() ?: return null
                skip()
                if (peek() != '^') return base
                i++
                val exp = power() ?: return null
                return { x -> base(x).toDouble().pow(exp(x).toDouble()).toFloat() }
            }

            fun unary(): ((Float) -> Float)? {
                skip()
                if (peek() == '+') { i++; return unary() }
                if (peek() == '-') { i++; val u = unary() ?: return null; return { x -> -u(x) } }
                return primary()
            }

            fun primary(): ((Float) -> Float)? {
                skip()
                val c = peek() ?: return null
                if (c == '(') {
                    i++
                    val inner = expr() ?: return null
                    skip()
                    if (peek() != ')') return null
                    i++
                    return inner
                }
                if (c.isDigit() || c == '.') {
                    val start = i
                    while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
                    val n = s.substring(start, i).toFloatOrNull() ?: return null
                    return { n }
                }
                if (c.isLetter()) {
                    val start = i
                    while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '_')) i++
                    val name = s.substring(start, i)
                    when (name) {
                        "x", "t" -> return { x -> x }
                        "pi", "PI" -> return { PI.toFloat() }
                        "e", "E" -> return { kotlin.math.E.toFloat() }
                    }
                    skip()
                    if (peek() != '(') return null
                    i++
                    val arg = expr() ?: return null
                    skip()
                    if (peek() != ')') return null
                    i++
                    val f: (Float) -> Float = when (name) {
                        "sin" -> { z -> sin(z) }
                        "cos" -> { z -> cos(z) }
                        "tan" -> { z -> tan(z) }
                        "sqrt" -> { z -> sqrt(z) }
                        "ln", "log" -> { z -> ln(z) }
                        "log10" -> { z -> log10(z) }
                        "exp" -> { z -> exp(z) }
                        "abs" -> { z -> abs(z) }
                        "deg" -> { z -> (z * 180.0 / PI).toFloat() }
                        "rad" -> { z -> (z * PI / 180.0).toFloat() }
                        else -> return null
                    }
                    return { x -> f(arg(x)) }
                }
                return null
            }
        }
    }
}
