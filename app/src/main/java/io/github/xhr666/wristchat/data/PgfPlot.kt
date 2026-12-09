package io.github.xhr666.wristchat.data

/**
 * pgfplots 公式库画不了。这里只认两种常见写法，交给界面画成折线：
 * `\addplot coordinates {(0,0) (1,1)};`
 * `\addplot[domain=-2:2] {x^2};`
 */
object PgfPlot {
    class Series(
        val points: List<Pair<Float, Float>>,
        val smooth: Boolean = false,
        val xlabel: String = "",
        val ylabel: String = "",
    )

    fun series(src: String): Series? {
        val text = stripUnits(src)
        val xlabel = axisLabel(text, "xlabel")
        val ylabel = axisLabel(text, "ylabel")
        val smooth = Regex("""\\addplot\+?\s*\[[^\]]*smooth""").containsMatchIn(text)
        val pts = coordinates(text) ?: expression(text) ?: return null
        return Series(pts, smooth, xlabel, ylabel)
    }

    private fun axisLabel(src: String, name: String): String {
        val m = Regex("""$name\s*=\s*\{([^{}]*)\}""").find(src) ?: return ""
        return m.groupValues[1].replace(Regex("""\\[a-zA-Z]+"""), "").trim()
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

    private fun coordinates(src: String): List<Pair<Float, Float>>? {
        val block = Regex("""coordinates\s*\{([^}]*)\}""").find(src) ?: return null
        val pts = Regex("""\(\s*([+-]?\d+(?:\.\d+)?)\s*,\s*([+-]?\d+(?:\.\d+)?)\s*\)""")
            .findAll(block.groupValues[1])
            .map { it.groupValues[1].toFloat() to it.groupValues[2].toFloat() }
            .toList()
        return if (pts.size >= 2) pts else null
    }

    private fun expression(src: String): List<Pair<Float, Float>>? {
        val expr = Regex("""\\addplot\+?(?:\[[^\]]*\])?\s*\{([^{}]+)\}""").find(src) ?: return null
        val domain = Regex("""domain\s*=\s*([+-]?\d+(?:\.\d+)?)\s*:\s*([+-]?\d+(?:\.\d+)?)""").find(src)
        val a = domain?.groupValues?.get(1)?.toFloat() ?: -5f
        val b = domain?.groupValues?.get(2)?.toFloat() ?: 5f
        if (!(a < b)) return null
        val fn = Eval.compile(expr.groupValues[1].trim()) ?: return null
        val n = if (Regex("""smooth""").containsMatchIn(src)) 48 else 32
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
            val p = Parser(src)
            val fn = p.expr() ?: return null
            p.skip()
            if (p.i != src.length) return null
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
                    when (peek()) {
                        '*' -> { i++; val r = power() ?: return null; val l = left; left = { x -> l(x) * r(x) } }
                        '/' -> { i++; val r = power() ?: return null; val l = left; left = { x -> l(x) / r(x) } }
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
                return { x -> Math.pow(base(x).toDouble(), exp(x).toDouble()).toFloat() }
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
                    while (i < s.length && s[i].isLetter()) i++
                    val name = s.substring(start, i)
                    if (name == "x") return { x -> x }
                    skip()
                    if (peek() != '(') return null
                    i++
                    val arg = expr() ?: return null
                    skip()
                    if (peek() != ')') return null
                    i++
                    val f: (Float) -> Float = when (name) {
                        "sin" -> { z -> kotlin.math.sin(z) }
                        "cos" -> { z -> kotlin.math.cos(z) }
                        "tan" -> { z -> kotlin.math.tan(z) }
                        "sqrt" -> { z -> kotlin.math.sqrt(z) }
                        "ln" -> { z -> kotlin.math.ln(z) }
                        "exp" -> { z -> kotlin.math.exp(z) }
                        "abs" -> { z -> kotlin.math.abs(z) }
                        else -> return null
                    }
                    return { x -> f(arg(x)) }
                }
                return null
            }
        }
    }
}
