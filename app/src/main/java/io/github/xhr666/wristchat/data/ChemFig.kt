package io.github.xhr666.wristchat.data

/**
 * chemfig 的常见骨架：原子、单/双/三键、括号支链、`[:角度]`。
 * 环、电荷和键的修饰不在这里。
 */
object ChemFig {
    class Atom(val text: String, val x: Float, val y: Float)
    class Bond(val a: Int, val b: Int, val order: Int)
    class Fig(val atoms: List<Atom>, val bonds: List<Bond>)

    private val call = Regex("""\\chemfig\s*(?:\[[^\]]*\])?\s*\{""")

    fun parse(src: String): Fig? {
        val m = call.find(src) ?: return null
        val open = m.range.last
        if (open >= src.length || src[open] != '{') return null
        val body = readBrace(src, open) ?: return null
        val rest = src.removeRange(m.range.first, body.second).trim()
        if (rest.isNotEmpty()) return null
        val fig = layout(body.first)
        return if (fig.atoms.isEmpty()) null else fig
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
                ang = takeAngle(ang)
                val order = when {
                    i < s.length && s[i] in "-=~" -> takeBond()
                    first -> 0
                    else -> return
                }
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
            if (s[i] == '\\') {
                i++
                while (i < s.length && s[i].isLetter()) i++
            } else {
                while (i < s.length && s[i].isLetter()) i++
            }
            if (i < s.length && (s[i] == '_' || s[i] == '^')) {
                i++
                if (i < s.length && s[i] == '{') {
                    val brace = readBrace(s, i)
                    if (brace != null) i = brace.second else if (i < s.length) i++
                } else if (i < s.length) i++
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
