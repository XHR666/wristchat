package io.github.xhr666.wristchat.data

/**
 * CircuiTikZ 电路原理图离线解析器：
 * 支持常见串联/并联回路、电阻 R、电容 C、电感 L、电压源 V/battery、电流源 I、
 * 二极管/LED、开关、电流表/电压表、灯泡、接地符号与节点连线。
 */
object CircuitDiagram {
    enum class Kind {
        WIRE, RESISTOR, CAPACITOR, INDUCTOR,
        V_SOURCE, I_SOURCE, DIODE, LED,
        SWITCH, AMMETER, VOLTMETER, LAMP,
    }

    data class Element(
        val a: Pair<Float, Float>,
        val b: Pair<Float, Float>,
        val kind: Kind,
        val label: String = "",
        val dotStart: Boolean = false,
        val dotEnd: Boolean = false,
        val openStart: Boolean = false,
        val openEnd: Boolean = false,
    )

    data class Circuit(
        val elements: List<Element>,
        val grounds: List<Pair<Float, Float>>,
        val labels: List<Pair<Pair<Float, Float>, String>>,
    )

    private val ptRegex = Regex("""^\s*([+-]?\d+(?:\.\d+)?)\s*,\s*([+-]?\d+(?:\.\d+)?)\s*$""")

    fun looksLikeCircuit(src: String): Boolean {
        val lower = src.lowercase()
        if (lower.contains("\\begin{circuitikz}")) return true
        return lower.contains("tikzpicture") &&
            Regex("""\bto\s*\[\s*(?:[rclvid]\b|battery|vsource|isource|sv|led|switch|cspst|ospst|short|ammeter|voltmeter|lamp|american|european)""").containsMatchIn(lower)
    }

    fun parse(src: String): Circuit? {
        if (!looksLikeCircuit(src)) return null
        val elements = ArrayList<Element>()
        val grounds = ArrayList<Pair<Float, Float>>()
        val labels = ArrayList<Pair<Pair<Float, Float>, String>>()

        Regex("""\\(?:draw|path)\b([^;]*);""").findAll(src).forEach { m ->
            val stmt = m.groupValues[1].trim()
            parseStatement(stmt, elements, grounds, labels)
        }
        Regex("""\\node\b([^;]*);""").findAll(src).forEach { m ->
            val stmt = m.groupValues[1]
            val pt = firstPoint(stmt) ?: return@forEach
            if (Regex("""\[\s*(?:ground|tlground|rground|sground)\b""").containsMatchIn(stmt.lowercase())) {
                grounds += pt
            } else {
                val braceIdx = stmt.lastIndexOf('{')
                val openIdx = findLastTopLevelBrace(stmt)
                val txt = if (openIdx >= 0) LatexBodies.readBrace(stmt, openIdx)?.first?.trim().orEmpty()
                    else if (braceIdx >= 0) stmt.substring(braceIdx + 1).substringBefore('}').trim()
                    else ""
                if (txt.isNotEmpty()) labels += pt to TikzSketch.plainLabel(txt)
            }
        }
        if (elements.isEmpty() && grounds.isEmpty()) return null
        return Circuit(elements, grounds, labels)
    }

    private fun parseStatement(
        stmt: String,
        elements: MutableList<Element>,
        grounds: MutableList<Pair<Float, Float>>,
        labels: MutableList<Pair<Pair<Float, Float>, String>>,
    ) {
        var i = 0
        val n = stmt.length
        // 跳过开头的全局选项 [...]
        while (i < n && stmt[i].isWhitespace()) i++
        if (i < n && stmt[i] == '[') {
            val end = stmt.indexOf(']', i + 1)
            if (end > i) i = end + 1
        }
        var curPt: Pair<Float, Float>? = null
        var pendingOp: String? = null // "--", "to", "|-" , "-|"
        var pendingOpt = ""

        while (i < n) {
            while (i < n && stmt[i].isWhitespace()) i++
            if (i >= n) break
            when {
                stmt[i] == '(' -> {
                    val close = stmt.indexOf(')', i + 1)
                    if (close < 0) break
                    val pt = parsePoint(stmt.substring(i + 1, close))
                    i = close + 1
                    if (pt != null) {
                        val prev = curPt
                        if (prev != null && pendingOp != null) {
                            when (pendingOp) {
                                "|-" -> {
                                    val mid = prev.first to pt.second
                                    elements += Element(prev, mid, Kind.WIRE)
                                    elements += Element(mid, pt, Kind.WIRE)
                                }
                                "-|" -> {
                                    val mid = pt.first to prev.second
                                    elements += Element(prev, mid, Kind.WIRE)
                                    elements += Element(mid, pt, Kind.WIRE)
                                }
                                "to" -> elements += buildElement(prev, pt, pendingOpt)
                                else -> elements += Element(prev, pt, Kind.WIRE)
                            }
                        }
                        curPt = pt
                        pendingOp = null
                        pendingOpt = ""
                    }
                }
                stmt.startsWith("to", i) && (i + 2 >= n || !stmt[i + 2].isLetter()) -> {
                    i += 2
                    while (i < n && stmt[i].isWhitespace()) i++
                    var opt = ""
                    if (i < n && stmt[i] == '[') {
                        val end = findMatchingBracket(stmt, i)
                        if (end > i) {
                            opt = stmt.substring(i + 1, end)
                            i = end + 1
                        }
                    }
                    pendingOp = "to"
                    pendingOpt = opt
                }
                stmt.startsWith("--", i) -> {
                    pendingOp = "--"
                    pendingOpt = ""
                    i += 2
                }
                stmt.startsWith("|-", i) -> {
                    pendingOp = "|-"
                    pendingOpt = ""
                    i += 2
                }
                stmt.startsWith("-|", i) -> {
                    pendingOp = "-|"
                    pendingOpt = ""
                    i += 2
                }
                stmt.startsWith("node", i) && (i + 4 >= n || !stmt[i + 4].isLetter()) -> {
                    i += 4
                    while (i < n && stmt[i].isWhitespace()) i++
                    var opt = ""
                    if (i < n && stmt[i] == '[') {
                        val end = findMatchingBracket(stmt, i)
                        if (end > i) {
                            opt = stmt.substring(i + 1, end)
                            i = end + 1
                        }
                    }
                    while (i < n && stmt[i].isWhitespace()) i++
                    var text = ""
                    if (i < n && stmt[i] == '{') {
                        val br = LatexBodies.readBrace(stmt, i)
                        if (br != null) {
                            text = br.first
                            i = br.second
                        }
                    }
                    val p = curPt
                    if (p != null) {
                        val ol = opt.lowercase()
                        if (ol.contains("ground")) grounds += p
                        else if (text.isNotBlank()) labels += p to TikzSketch.plainLabel(text)
                    }
                }
                else -> i++
            }
        }
    }

    private fun buildElement(a: Pair<Float, Float>, b: Pair<Float, Float>, opt: String): Element {
        val parts = opt.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        var kind = Kind.WIRE
        var label = ""
        var dotStart = false
        var dotEnd = false
        var openStart = false
        var openEnd = false

        for (p in parts) {
            val eq = p.indexOf('=')
            if (eq > 0) {
                val k = p.substring(0, eq).trim().lowercase()
                val v = p.substring(eq + 1).trim().removePrefix("{").removeSuffix("}").trim()
                if (k == "l" || k == "l_" || k == "l^" || k == "v" || k == "i" || k == "a") {
                    if (label.isEmpty()) label = TikzSketch.plainLabel(v)
                }
                continue
            }
            // 端点符号：*-* / -* / *- / o-o / -o / o-
            if (p.matches(Regex("""^[*o]?-?[*o]?$""")) && p.contains('-')) {
                if (p.startsWith("*")) dotStart = true
                if (p.endsWith("*")) dotEnd = true
                if (p.startsWith("o")) openStart = true
                if (p.endsWith("o")) openEnd = true
                continue
            }
            val lower = p.lowercase()
            kind = when {
                lower == "r" || lower.contains("resistor") || lower == "pr" -> Kind.RESISTOR
                lower == "c" || lower.contains("capacitor") || lower == "ec" -> Kind.CAPACITOR
                lower == "l" || lower.contains("inductor") -> Kind.INDUCTOR
                lower == "v" || lower == "sv" || lower.contains("vsource") || lower.contains("battery") -> Kind.V_SOURCE
                lower == "i" || lower == "si" || lower.contains("isource") -> Kind.I_SOURCE
                lower == "led" || lower.contains("light emitting") -> Kind.LED
                lower == "d" || lower == "do" || lower == "zd" || lower.contains("diode") -> Kind.DIODE
                lower.contains("switch") || lower == "cspst" || lower == "ospst" || lower == "nos" || lower == "ncs" -> Kind.SWITCH
                lower == "ammeter" -> Kind.AMMETER
                lower == "voltmeter" -> Kind.VOLTMETER
                lower == "lamp" || lower == "bulb" -> Kind.LAMP
                lower == "short" -> Kind.WIRE
                else -> kind
            }
        }
        return Element(a, b, kind, label, dotStart, dotEnd, openStart, openEnd)
    }

    private fun firstPoint(s: String): Pair<Float, Float>? {
        val open = s.indexOf('(')
        val close = if (open >= 0) s.indexOf(')', open + 1) else -1
        if (close <= open) return null
        return parsePoint(s.substring(open + 1, close))
    }

    private fun parsePoint(inside: String): Pair<Float, Float>? {
        val m = ptRegex.matchEntire(inside) ?: return null
        return m.groupValues[1].toFloat() to m.groupValues[2].toFloat()
    }

    private fun findLastTopLevelBrace(src: String): Int {
        var depth = 0
        var lastOpen = -1
        for (i in src.indices) {
            when (src[i]) {
                '{' -> {
                    if (depth == 0) lastOpen = i
                    depth++
                }
                '}' -> if (depth > 0) depth--
            }
        }
        return lastOpen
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
}
