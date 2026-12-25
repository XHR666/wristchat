package io.github.xhr666.wristchat.data

import kotlin.math.cos
import kotlin.math.sin

/**
 * chemfig 分子结构解析器：支持原子与上下标/电荷、单/双/三键、立体楔形键（实/虚）、
 * 括号支链、绝对角度 `[:deg]`、相对角度 `[::deg]`、45° 整数角 `[0..7]`、键长倍数、
 * 普通环 `*n(...)` 与芳香环 `**n(...)`（含环上支链）。
 */
object ChemFig {
    class Atom(val text: String, val x: Float, val y: Float)
    /** order: 1=单键, 2=双键, 3=三键, 4=实楔形键, 5=虚楔形键 */
    class Bond(val a: Int, val b: Int, val order: Int)
    class Piece(val text: String, val script: Int)
    data class Ring(val cx: Float, val cy: Float, val radius: Float, val sides: Int, val aromatic: Boolean)
    class Fig(val atoms: List<Atom>, val bonds: List<Bond>, val rings: List<Ring> = emptyList())

    /** `H_3C`、`O^-` 拆成基线与上下标片段，供画布分段绘制。 */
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

    /** 按键长估画布。水平小分子避免出现多余竖向空白。 */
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
        val expectsBond = body.any { it == '-' || it == '=' || it == '~' || it == '*' || it == '<' || it == '>' }
        return !expectsBond || bonds.isNotEmpty()
    }

    private fun layout(body: String): Fig {
        val p = Parser(body)
        p.chain(0f, 0f, 0.0, -1)
        return Fig(p.atoms, p.bonds, p.rings)
    }

    private data class BondMod(val angle: Double, val length: Float)

    private class Parser(val s: String) {
        var i = 0
        val atoms = ArrayList<Atom>()
        val bonds = ArrayList<Bond>()
        val rings = ArrayList<Ring>()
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
                    val placed = ring(cx, cy, ang, prevI)
                    if (!placed) return
                    prevI = atoms.lastIndex
                    cx = atoms[prevI].x
                    cy = atoms[prevI].y
                    first = false
                    continue
                }
                var mod = takeAngleMod(ang)
                ang = mod.angle
                val order = when {
                    i < s.length && isBondChar(s[i]) -> takeBond()
                    first -> 0
                    else -> return
                }
                val afterMod = takeAngleMod(ang)
                ang = afterMod.angle
                val len = if (afterMod.length != 1f) afterMod.length else mod.length
                skip()
                // 键后紧接环，如 HO-*6(-=-=-=)
                if (i < s.length && s[i] == '*') {
                    val rad = Math.toRadians(ang)
                    val nx = if (prevI >= 0) cx + cos(rad).toFloat() * len else cx
                    val ny = if (prevI >= 0) cy + sin(rad).toFloat() * len else cy
                    val attachIdx = atoms.size
                    val placed = ring(nx, ny, ang, -1)
                    if (!placed) return
                    if (prevI >= 0 && attachIdx < atoms.size) {
                        bonds += Bond(prevI, attachIdx, if (order == 0) 1 else order)
                    }
                    prevI = attachIdx
                    cx = atoms[prevI].x
                    cy = atoms[prevI].y
                    first = false
                    continue
                }
                val text = takeAtom() ?: return
                val nx: Float
                val ny: Float
                if (prevI < 0) {
                    nx = cx
                    ny = cy
                } else {
                    val rad = Math.toRadians(ang)
                    nx = cx + cos(rad).toFloat() * len
                    ny = cy + sin(rad).toFloat() * len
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

        private fun isBondChar(ch: Char): Boolean = ch == '-' || ch == '=' || ch == '~' || ch == '<' || ch == '>'

        /** 解析键参数 `[angle, length, ...]`：支持 `[:60]`、`[::60]`、`[1]`..`[7]` 与长度倍率。 */
        fun takeAngleMod(fallback: Double): BondMod {
            skip()
            if (i >= s.length || s[i] != '[') return BondMod(fallback, 1f)
            val end = s.indexOf(']', i + 1)
            if (end < 0) return BondMod(fallback, 1f)
            val content = s.substring(i + 1, end).trim()
            i = end + 1
            val parts = content.split(',')
            val first = parts.getOrNull(0)?.trim().orEmpty()
            val ang = when {
                first.startsWith("::") -> first.substring(2).toDoubleOrNull()?.let { fallback + it } ?: fallback
                first.startsWith(":") -> first.substring(1).toDoubleOrNull() ?: fallback
                first.isNotEmpty() -> first.toDoubleOrNull()?.let { it * 45.0 } ?: fallback
                else -> fallback
            }
            val len = parts.getOrNull(1)?.trim()?.toFloatOrNull()?.coerceIn(0.4f, 2.5f) ?: 1f
            return BondMod(ang, len)
        }

        fun takeBond(): Int {
            val ch = s[i]
            i++
            return when (ch) {
                '=' -> 2
                '~' -> 3
                '<', '>' -> {
                    if (i < s.length && (s[i] == ':' || s[i] == '|')) {
                        val mod = s[i]
                        i++
                        if (mod == ':') 5 else 4
                    } else 4
                }
                else -> 1
            }
        }

        fun ring(cx: Float, cy: Float, entryAngle: Double, prevI: Int): Boolean {
            var aromatic = false
            if (s.startsWith("**", i)) {
                aromatic = true
                i += 2
            } else if (i < s.length && s[i] == '*') {
                i++
            } else {
                return false
            }
            val start = i
            while (i < s.length && s[i].isDigit()) i++
            val n = s.substring(start, i).toIntOrNull() ?: return false
            if (n < 3 || n > 12) return false
            skip()
            if (i >= s.length || s[i] != '(') return false
            i++

            // 先记录各顶点的键级、原子标签和环上支链切片
            val orders = IntArray(n) { 1 }
            val labels = Array(n) { "" }
            val branches = Array(n) { ArrayList<String>() }
            var edgeIdx = 0
            var labelIdx = 0
            while (i < s.length && s[i] != ')') {
                skip()
                if (i >= s.length || s[i] == ')') break
                when {
                    s[i] == '(' -> {
                        val br = readParen(s, i) ?: return false
                        val targetVertex = edgeIdx.coerceIn(0, n - 1)
                        branches[targetVertex] += br.first
                        i = br.second
                    }
                    isBondChar(s[i]) -> {
                        val ord = takeBond()
                        if (edgeIdx < n) orders[edgeIdx] = ord
                        edgeIdx++
                    }
                    s[i] == '[' -> takeAngleMod(0.0)
                    s[i].isLetter() || s[i] == '\\' || s[i] == '{' -> {
                        val text = takeAtom() ?: return false
                        if (labelIdx < n) labels[labelIdx] = text
                        labelIdx++
                    }
                    else -> return false
                }
            }
            if (i < s.length && s[i] == ')') i++

            val radius = (0.5f / sin(Math.PI / n)).toFloat().coerceIn(0.85f, 1.8f)
            val centerX = if (prevI >= 0) cx + cos(Math.toRadians(entryAngle)).toFloat() * radius else cx
            val centerY = if (prevI >= 0) cy + sin(Math.toRadians(entryAngle)).toFloat() * radius else cy
            val startDeg = if (prevI >= 0) entryAngle + 180.0 else -90.0

            val base = atoms.size
            for (k in 0 until n) {
                val deg = startDeg + 360.0 * k / n
                val rad = Math.toRadians(deg)
                atoms += Atom(
                    labels[k],
                    centerX + cos(rad).toFloat() * radius,
                    centerY + sin(rad).toFloat() * radius,
                )
            }
            if (prevI >= 0) {
                bonds += Bond(prevI, base, 1)
            }
            for (k in 0 until n) {
                bonds += Bond(base + k, base + (k + 1) % n, orders[k])
            }
            rings += Ring(centerX, centerY, radius, n, aromatic)

            // 展开环上支链，沿对应顶点径向向外伸出
            for (k in 0 until n) {
                if (branches[k].isEmpty()) continue
                val deg = startDeg + 360.0 * k / n
                val vIdx = base + k
                for (brText in branches[k]) {
                    val sub = Parser(brText)
                    // 借用同一个原子/键列表，以环顶点为起点继续挂载支链
                    sub.atoms.addAll(atoms)
                    sub.bonds.addAll(bonds)
                    sub.rings.addAll(rings)
                    val beforeAtoms = atoms.size
                    val beforeBonds = bonds.size
                    val beforeRings = rings.size
                    sub.chain(atoms[vIdx].x, atoms[vIdx].y, deg, vIdx)
                    for (ai in beforeAtoms until sub.atoms.size) atoms += sub.atoms[ai]
                    for (bi in beforeBonds until sub.bonds.size) bonds += sub.bonds[bi]
                    for (ri in beforeRings until sub.rings.size) rings += sub.rings[ri]
                }
            }
            return true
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
                        } else if (i < s.length && (s[i].isLetterOrDigit() || s[i] == '+' || s[i] == '-')) {
                            i++
                        }
                    }
                    else -> break
                }
            }
            return s.substring(start, i).ifBlank { null }
        }
    }

    private fun readParen(src: String, open: Int): Pair<String, Int>? {
        if (open >= src.length || src[open] != '(') return null
        var depth = 0
        val inner = StringBuilder()
        var j = open
        while (j < src.length) {
            when (src[j]) {
                '(' -> {
                    depth++
                    if (depth > 1) inner.append('(')
                }
                ')' -> {
                    depth--
                    if (depth == 0) return inner.toString() to (j + 1)
                    inner.append(')')
                }
                else -> inner.append(src[j])
            }
            j++
        }
        return null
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
