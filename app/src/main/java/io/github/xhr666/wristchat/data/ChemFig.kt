package io.github.xhr666.wristchat.data

/**
 * chemfig 的常见骨架：原子、单/双/三键、括号支链、`[:角度]`。
 * 环、电荷和键的修饰不在这里。
 */
object ChemFig {
    class Atom(val text: String, val x: Float, val y: Float)
    class Bond(val a: Int, val b: Int, val order: Int)
    class Piece(val text: String, val script: Int)
    class Fig(val atoms: List<Atom>, val bonds: List<Bond>)

    /** `H_3C` 拆成基线、下标、再基线，供界面把下标画低一截。 */
    fun pieces(label: String): List<Piece> {
        val out = ArrayList<Piece>()
        var i = 0
        val buf = StringBuilder()
        fun flush(script: Int) {
            if (buf.isNotEmpty()) {
                out += Piece(buf.toString(), script)
                buf.clear()
            }
        }
        while (i < label.length) {
            val ch = label[i]
            if (ch == '_' || ch == '^') {
                flush(0)
                val script = if (ch == '_') -1 else 1
                i++
                if (i < label.length && label[i] == '{') {
                    val end = label.indexOf('}', i + 1)
                    if (end > i) {
                        out += Piece(label.substring(i + 1, end), script)
                        i = end + 1
                        continue
                    }
                }
                if (i < label.length) {
                    out += Piece(label[i].toString(), script)
                    i++
                }
            } else {
                buf.append(ch)
                i++
            }
        }
        flush(0)
        return out
    }

    private val call = Regex("""\\chemfig\s*(?:\[[^\]]*\])?\s*\{""")

    fun parse(src: String): Fig? {
        val m = call.find(src) ?: return null
        val open = m.range.last
        if (open >= src.length || src[open] != '{') return null
        val body = readBrace(src, open) ?: return null
        val rest = src.removeRange(m.range.first, body.second).trim()
        if (rest.isNotEmpty()) return null
        val fig = layout(body.first)
        return if (fig.atoms.isEmpty() || !fig.usable(body.first)) null else fig
    }

    /** 按键长估画布。水平的小分子不要再铺成一块高空白。 */
    fun canvas(fig: Fig): Pair<Int, Int> {
        val xs = fig.atoms.map { it.x }
        val ys = fig.atoms.map { it.y }
        val spanX = (xs.max() - xs.min()).coerceAtLeast(0f)
        val spanY = (ys.max() - ys.min()).coerceAtLeast(0f)
        val scale = 70f
        val w = (spanX * scale + 100f).toInt().coerceAtLeast(88)
        val h = (spanY * scale + 88f).toInt().coerceAtLeast(64)
        return w to h
    }

    private fun Fig.usable(body: String): Boolean {
        val expectsBond = body.any { it == '-' || it == '=' || it == '~' || it == '*' }
        return !expectsBond || bonds.isNotEmpty()
    }

    private fun layout(body: String): Fig {
        val p = Parser(body)
        p.chain(0f, 0f, 0.0, -1)
        return Fig(p.atoms, p.bonds)
    }

    private class Parser(val s: String) {
        var i = 0
        val atoms = ArrayList<Atom>()
        val bonds = ArrayList<Bond>()
        var branchSign = 1

        fun chain(x: Float, y: Float, angle: Double, prev: Int) {
            var cx = x
            var cy = y
            var ang = angle
            var prevI = prev
            var first = prev < 0
            while (i < s.length) {
                skip()
                if (i >= s.length) return
                if (s[i] == ')') return
                if (s[i] == '(') {
                    i++
                    val sign = branchSign
                    branchSign = -branchSign
                    val from = if (prevI >= 0) prevI else atoms.lastIndex
                    if (from >= 0) chain(atoms[from].x, atoms[from].y, ang + sign * 60.0, from)
                    skip()
                    if (i < s.length && s[i] == ')') i++
                    continue
                }
                if (s[i] == '*') {
                    val placed = ring(cx, cy)
                    if (!placed) return
                    prevI = atoms.lastIndex
                    cx = atoms[prevI].x
                    cy = atoms[prevI].y
                    first = false
                    continue
                }
                ang = takeAngle(ang)
                val order = when {
                    i < s.length && s[i] in "-=~" -> takeBond()
                    first -> 0
                    else -> return
                }
                skipBracket()
                ang = takeAngle(ang)
                val text = takeAtom() ?: return
                val nx: Float
                val ny: Float
                if (prevI < 0) {
                    nx = cx
                    ny = cy
                } else {
                    val rad = Math.toRadians(ang)
                    nx = cx + kotlin.math.cos(rad).toFloat()
                    ny = cy + kotlin.math.sin(rad).toFloat()
                    bonds += Bond(prevI, atoms.size, if (order == 0) 1 else order)
                }
                atoms += Atom(text, nx, ny)
                prevI = atoms.lastIndex
                cx = nx
                cy = ny
                first = false
            }
        }

        fun skip() {
            while (i < s.length && s[i].isWhitespace()) i++
        }

        fun takeAngle(fallback: Double): Double {
            if (!s.startsWith("[:", i)) return fallback
            val end = s.indexOf(']', i + 2)
            if (end < 0) return fallback
            val n = s.substring(i + 2, end).toDoubleOrNull()
            i = end + 1
            return n ?: fallback
        }

        fun takeBond(): Int {
            val order = when (s[i]) {
                '=' -> 2
                '~' -> 3
                else -> 1
            }
            i++
            return order
        }

        fun ring(cx: Float, cy: Float): Boolean {
            i++
            val start = i
            while (i < s.length && s[i].isDigit()) i++
            val n = s.substring(start, i).toIntOrNull() ?: return false
            if (n < 3) return false
            skip()
            if (i >= s.length || s[i] != '(') return false
            i++
            val orders = ArrayList<Int>()
            val labels = ArrayList<String>()
            while (i < s.length && s[i] != ')') {
                skip()
                if (i >= s.length || s[i] == ')') break
                when {
                    s[i] in "-=~" -> orders += takeBond()
                    s[i] == '[' -> skipBracket()
                    s[i].isLetter() || s[i] == '\\' || s[i] == '{' -> {
                        val text = takeAtom() ?: return false
                        labels += text
                    }
                    else -> return false
                }
            }
            if (i < s.length && s[i] == ')') i++
            val base = atoms.size
            val radius = 1f
            for (k in 0 until n) {
                val deg = -90.0 + 360.0 * k / n
                val rad = Math.toRadians(deg)
                atoms += Atom(
                    labels.getOrElse(k) { "" },
                    cx + kotlin.math.cos(rad).toFloat() * radius,
                    cy + kotlin.math.sin(rad).toFloat() * radius,
                )
            }
            for (k in 0 until n) {
                bonds += Bond(base + k, base + (k + 1) % n, orders.getOrElse(k) { 1 })
            }
            return true
        }

        fun skipBracket() {
            if (i >= s.length || s[i] != '[') return
            if (s.startsWith("[:", i)) return
            val end = s.indexOf(']', i + 1)
            if (end > i) i = end + 1
        }

        fun takeAtom(): String? {
            skip()
            if (i >= s.length) return null
            if (s[i] == '{') {
                val brace = readBrace(s, i) ?: return null
                i = brace.second
                return brace.first.ifBlank { null }
            }
            if (s[i] != '\\' && !s[i].isLetter()) return null
            val start = i
            while (i < s.length) {
                when {
                    s[i] == '\\' -> {
                        i++
                        while (i < s.length && s[i].isLetter()) i++
                    }
                    s[i].isLetter() -> while (i < s.length && s[i].isLetter()) i++
                    s[i] == '_' || s[i] == '^' -> {
                        i++
                        if (i < s.length && s[i] == '{') {
                            val brace = readBrace(s, i) ?: return s.substring(start, i).ifBlank { null }
                            i = brace.second
                        } else if (i < s.length && s[i].isLetterOrDigit()) {
                            i++
                        }
                    }
                    else -> break
                }
            }
            return s.substring(start, i).ifBlank { null }
        }
    }

    private fun readBrace(src: String, open: Int): Pair<String, Int>? {
        if (open >= src.length || src[open] != '{') return null
        var depth = 0
        val inner = StringBuilder()
        var j = open
        while (j < src.length) {
            when (src[j]) {
                '{' -> {
                    depth++
                    if (depth > 1) inner.append('{')
                }
                '}' -> {
                    depth--
                    if (depth == 0) return inner.toString() to (j + 1)
                    inner.append('}')
                }
                else -> inner.append(src[j])
            }
            j++
        }
        return null
    }
}
