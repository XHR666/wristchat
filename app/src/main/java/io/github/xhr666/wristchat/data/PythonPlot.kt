package io.github.xhr666.wristchat.data

/**
 * Python 绘图代码（matplotlib / seaborn / plotly）零执行静态子集预览提取器：
 * 只在纯静态可求值时生成手表预览图表，无法静态提取的复杂脚本返回 null（保留为可横滑代码块）。
 */
object PythonPlot {
    sealed class Preview {
        data class Chart(val chart: PgfPlot.Chart) : Preview()
        data class Pie(val title: String, val slices: List<Pair<String, Float>>) : Preview()
    }

    private val plotCallHint = Regex("""\b(?:plt|ax|sns|px|go)\.(?:plot|bar|barh|scatter|pie|lineplot|barplot|scatterplot|line|Scatter)\s*\(""")

    fun parse(code: String): Preview? {
        if (!plotCallHint.containsMatchIn(code)) return null

        val numVars = LinkedHashMap<String, List<Float>>()
        val strVars = LinkedHashMap<String, List<String>>()

        // 1. 静态解析常见数值数组、标签数组、np.linspace / np.arange / range 及基于已知自变量的表达式
        for (rawLine in code.lines()) {
            val line = stripComment(rawLine).trim()
            if (line.isEmpty() || line.startsWith("import ") || line.startsWith("from ")) continue
            val assign = Regex("""^([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.+)$""").matchEntire(line) ?: continue
            val name = assign.groupValues[1]
            val rhs = assign.groupValues[2].trim()
            val nums = parseNumVector(rhs, numVars)
            if (nums != null) {
                numVars[name] = nums
                continue
            }
            val strs = parseStrVector(rhs)
            if (strs != null) {
                strVars[name] = strs
                continue
            }
        }

        val title = extractSingleStrCall(code, "title")
        val xlabel = extractSingleStrCall(code, "xlabel")
        val ylabel = extractSingleStrCall(code, "ylabel")
        val grid = Regex("""\.(?:grid)\s*\(\s*(?:True)?\s*[,)]""").containsMatchIn(code)

        // 2. 饼图优先
        val pieMatch = Regex("""\b(?:plt|ax)\.pie\s*\(([^)\n]+)\)""").find(code)
        if (pieMatch != null) {
            val args = splitCallArgs(pieMatch.groupValues[1])
            val vals = args.firstOrNull()?.let { resolveNums(it, numVars) }
            val labelsArg = args.firstOrNull { it.trim().startsWith("labels") }?.substringAfter('=')?.trim()
            val lbls = labelsArg?.let { resolveStrs(it, strVars) }
            if (vals != null && vals.isNotEmpty()) {
                val slices = vals.mapIndexedNotNull { idx, v ->
                    if (v > 0f) (lbls?.getOrNull(idx) ?: "#${idx + 1}") to v else null
                }
                if (slices.isNotEmpty()) return Preview.Pie(title, slices)
            }
        }

        // 3. 折线 / 柱状 / 散点图
        val series = ArrayList<PgfPlot.PlotSeries>()
        var xLabels: List<String> = emptyList()
        val callRx = Regex("""\b(?:plt|ax|sns|px)\.(plot|bar|scatter|lineplot|barplot|scatterplot|line)\s*\(([^)\n]+)\)""")
        callRx.findAll(code).forEach { m ->
            val fn = m.groupValues[1]
            val args = splitCallArgs(m.groupValues[2])
            val posArgs = args.filter { !it.contains('=') }
            val kwArgs = args.filter { it.contains('=') }.associate {
                it.substringBefore('=').trim() to it.substringAfter('=').trim()
            }
            val label = kwArgs["label"]?.let { unquote(it) }.orEmpty()
            val style = when (fn) {
                "bar", "barplot" -> PgfPlot.PlotStyle.BAR
                "scatter", "scatterplot" -> PgfPlot.PlotStyle.SCATTER
                else -> PgfPlot.PlotStyle.LINE
            }

            val rawX = kwArgs["x"] ?: if (posArgs.size >= 2) posArgs[0] else null
            val rawY = kwArgs["y"] ?: if (posArgs.size >= 2) posArgs[1] else posArgs.firstOrNull()
            val ys = rawY?.let { resolveNums(it, numVars) } ?: return@forEach
            if (ys.size < 2) return@forEach

            val xsNum = rawX?.let { resolveNums(it, numVars) }
            val xsStr = if (xsNum == null) rawX?.let { resolveStrs(it, strVars) } else null
            if (xsStr != null && xsStr.size == ys.size && xLabels.isEmpty()) {
                xLabels = xsStr
            }

            val count = if (xsNum != null) minOf(xsNum.size, ys.size) else ys.size
            if (count < 2) return@forEach
            val pts = ArrayList<Pair<Float, Float>>(count)
            for (k in 0 until count) {
                val x = xsNum?.get(k) ?: k.toFloat()
                pts += x to ys[k]
            }
            series += PgfPlot.PlotSeries(
                points = pts,
                style = style,
                smooth = style == PgfPlot.PlotStyle.LINE && pts.size >= 16,
                legend = label,
            )
        }
        if (series.isEmpty()) return null
        return Preview.Chart(PgfPlot.Chart(series, title, xlabel, ylabel, grid, xLabels))
    }

    private fun parseNumVector(rhs: String, env: Map<String, List<Float>>): List<Float>? {
        // 字面量列表 [1, 2, 3] 或 np.array([1, 2, 3])
        val listMatch = Regex("""^(?:np\.array\s*\(\s*)?\[([^\]]+)\]\s*\)?$""").matchEntire(rhs)
        if (listMatch != null) {
            val items = listMatch.groupValues[1].split(',').map { it.trim() }.filter { it.isNotEmpty() }
            val nums = items.mapNotNull { it.toFloatOrNull() }
            if (nums.size == items.size && nums.isNotEmpty()) return nums
        }
        // np.linspace(a, b, n)
        val lin = Regex("""^np\.linspace\s*\(\s*([^,]+),\s*([^,]+)(?:,\s*([^)]+))?\s*\)$""").matchEntire(rhs)
        if (lin != null) {
            val a = evalConst(lin.groupValues[1]) ?: return null
            val b = evalConst(lin.groupValues[2]) ?: return null
            val n = (lin.groupValues[3].trim().toIntOrNull() ?: 50).coerceIn(2, 120)
            return List(n) { i -> a + (b - a) * i / (n - 1) }
        }
        // np.arange(a, b[, step]) / range(a, b[, step])
        val ar = Regex("""^(?:np\.arange|range)\s*\(\s*([^,]+)(?:,\s*([^,]+))?(?:,\s*([^)]+))?\s*\)$""").matchEntire(rhs)
        if (ar != null) {
            val g1 = evalConst(ar.groupValues[1]) ?: return null
            val g2 = ar.groupValues[2].takeIf { it.isNotBlank() }?.let { evalConst(it) }
            val g3 = ar.groupValues[3].takeIf { it.isNotBlank() }?.let { evalConst(it) } ?: 1f
            val start = if (g2 == null) 0f else g1
            val stop = g2 ?: g1
            if (g3 == 0f) return null
            val out = ArrayList<Float>()
            var cur = start
            var guard = 0
            while (((g3 > 0f && cur < stop - 1e-6f) || (g3 < 0f && cur > stop + 1e-6f)) && guard < 120) {
                out += cur
                cur += g3
                guard++
            }
            return out.ifEmpty { null }
        }
        // 含单一已知向量变量的初等函数表达式（如 y = np.sin(x), y = x**2 + 1）
        for ((varName, xs) in env) {
            if (!Regex("""\b${Regex.escape(varName)}\b""").containsMatchIn(rhs)) continue
            val normalized = Regex("""\b${Regex.escape(varName)}\b""").replace(rhs, "x")
            val fn = PgfPlot.compileExpr(normalized) ?: continue
            val ys = xs.map { fn(it) }
            if (ys.all { it.isFinite() }) return ys
        }
        return null
    }

    private fun parseStrVector(rhs: String): List<String>? {
        val m = Regex("""^\[([^\]]+)\]$""").matchEntire(rhs) ?: return null
        val items = splitCallArgs(m.groupValues[1])
        if (items.isEmpty()) return null
        if (!items.all { (it.startsWith("'") && it.endsWith("'")) || (it.startsWith("\"") && it.endsWith("\"")) }) {
            return null
        }
        return items.map { unquote(it) }
    }

    private fun resolveNums(expr: String, env: Map<String, List<Float>>): List<Float>? {
        val t = expr.trim()
        env[t]?.let { return it }
        return parseNumVector(t, env)
    }

    private fun resolveStrs(expr: String, env: Map<String, List<String>>): List<String>? {
        val t = expr.trim()
        env[t]?.let { return it }
        return parseStrVector(t)
    }

    private fun evalConst(expr: String): Float? {
        val fn = PgfPlot.compileExpr(expr.trim()) ?: return null
        val v = fn(0f)
        return if (v.isFinite()) v else null
    }

    private fun extractSingleStrCall(code: String, method: String): String {
        val m = Regex("""\b(?:plt|ax)\.(?:set_)?$method\s*\(\s*(['"])([^'"\n]+)\1""").find(code)
        return m?.groupValues?.get(2)?.trim().orEmpty()
    }

    private fun stripComment(line: String): String {
        var inSingle = false
        var inDouble = false
        for (i in line.indices) {
            when (line[i]) {
                '\'' -> if (!inDouble) inSingle = !inSingle
                '"' -> if (!inSingle) inDouble = !inDouble
                '#' -> if (!inSingle && !inDouble) return line.substring(0, i)
            }
        }
        return line
    }

    private fun splitCallArgs(raw: String): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var bracket = 0
        var paren = 0
        var inSingle = false
        var inDouble = false
        for (ch in raw) {
            when {
                ch == '\'' && !inDouble -> { inSingle = !inSingle; cur.append(ch) }
                ch == '"' && !inSingle -> { inDouble = !inDouble; cur.append(ch) }
                !inSingle && !inDouble && ch == '[' -> { bracket++; cur.append(ch) }
                !inSingle && !inDouble && ch == ']' -> { if (bracket > 0) bracket--; cur.append(ch) }
                !inSingle && !inDouble && ch == '(' -> { paren++; cur.append(ch) }
                !inSingle && !inDouble && ch == ')' -> { if (paren > 0) paren--; cur.append(ch) }
                !inSingle && !inDouble && bracket == 0 && paren == 0 && ch == ',' -> {
                    val item = cur.toString().trim()
                    if (item.isNotEmpty()) out += item
                    cur.clear()
                }
                else -> cur.append(ch)
            }
        }
        val tail = cur.toString().trim()
        if (tail.isNotEmpty()) out += tail
        return out
    }

    private fun unquote(s: String): String = s.trim().removePrefix("'").removeSuffix("'").removePrefix("\"").removeSuffix("\"")
}
