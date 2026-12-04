package io.github.xhr666.wristchat.data

/** 从回复里抽出公式正文，并把 JLatexMath 容易整段失败的命令收成它能画的形式。 */
object LatexBodies {
    private val math = Regex(
        """\\begin\{(?:tikzpicture|equation\*?|align\*?|aligned|gather\*?|cases|matrix|pmatrix|bmatrix)\}[\s\S]*?\\end\{(?:tikzpicture|equation\*?|align\*?|aligned|gather\*?|cases|matrix|pmatrix|bmatrix)\}|\$\$[\s\S]+?\$\$|\\\[[\s\S]+?\\\]|\\\([\s\S]+?\\\)|(?<!\$)\$(?!\$)[^\$\n]+?\$(?!\$)"""
    )

    fun extract(src: String): List<String> = ranges(src).map { it.second }

    fun ranges(src: String): List<Pair<IntRange, String>> {
        val text = normalize(src)
        val found = math.findAll(text).map { it.range to unwrap(it.value).trim() }.toList()
        if (found.isNotEmpty()) return found
        return bareLines(text)
    }

    /**
     * 模型有时把命令写成两个反斜杠。偶数个、并且后面是字母或括号时，对半收成命令。
     * 换行 `\\` 后面不是字母，必须留着，否则矩阵和 align 会画失败。
     */
    fun normalize(src: String): String {
        val sb = StringBuilder(src.length)
        var i = 0
        while (i < src.length) {
            if (src[i] == '\\') {
                var j = i
                while (j < src.length && src[j] == '\\') j++
                val count = j - i
                val next = src.getOrNull(j)
                val command = next != null && (next.isLetter() || next == '[' || next == ']' || next == '(' || next == ')')
                if (command && count >= 2 && count % 2 == 0) repeat(count / 2) { sb.append('\\') }
                else repeat(count) { sb.append('\\') }
                i = j
            } else {
                sb.append(src[i])
                i++
            }
        }
        return sb.toString().replace("\\dfrac", "\\frac").replace("\\tfrac", "\\frac")
    }

    /** 去掉文档脚手架和代码围栏。这些行不是公式，画失败后会整段源码露在气泡里。 */
    fun forDisplay(src: String): String {
        var s = normalize(src)
        s = s.replace(Regex("```(?:latex|tex)?\\n?"), "").replace("```", "")
        return s.lineSequence().filterNot { isScaffold(it.trim()) }.joinToString("\n").trim()
    }

    fun isScaffold(line: String): Boolean {
        if (line.startsWith("%")) return true
        return line.startsWith("\\documentclass") || line.startsWith("\\usepackage") ||
            line.startsWith("\\begin{document}") || line.startsWith("\\end{document}") ||
            line.startsWith("\\maketitle") || line.startsWith("\\title") ||
            line.startsWith("\\author") || line.startsWith("\\date")
    }

    /** 绘制时按这个顺序试。对齐符 `&` 和 aligned 环境是 JLatexMath 整段失败的常见原因。 */
    fun attempts(body: String): List<String> {
        val raw = body.trim()
        if (raw.isEmpty()) return emptyList()
        val noAmp = raw.replace("&", "")
        val soft = soften(noAmp)
        val flat = soft.replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
        val array = flat
            .replace("\\begin{aligned}", "\\begin{array}{l}")
            .replace("\\end{aligned}", "\\end{array}")
        return listOf(raw, noAmp, soft, flat, array).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    fun prepare(body: String): String {
        val soft = soften(body).replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
        return soft
    }

    private fun bareLines(text: String): List<Pair<IntRange, String>> {
        val out = ArrayList<Pair<IntRange, String>>()
        var at = 0
        for (line in text.split('\n')) {
            val t = line.trim()
            if (isBare(t) && !isScaffold(t)) out += (at until at + line.length) to prepare(t)
            at += line.length + 1
        }
        return out
    }

    private fun isBare(line: String): Boolean {
        if (line.length < 3 || line.any { it.code in 0x4E00..0x9FFF }) return false
        if (!line.contains('\\')) return false
        return line.contains('=') || line.contains('^') || line.contains('{') || line.contains('_')
    }

    fun soften(body: String): String = body
        .replace(Regex("""\\operatorname\{([^}]*)\}"""), "\\\\mathrm{$1}")
        .replace(Regex("""\\text\{([^}]*)\}"""), "$1")
        .replace(Regex("""\\(?:label|tag|nonumber)\{[^}]*\}"""), "")
        .replace("\\begin{align*}", "\\begin{aligned}")
        .replace("\\end{align*}", "\\end{aligned}")
        .replace("\\begin{align}", "\\begin{aligned}")
        .replace("\\end{align}", "\\end{aligned}")
        .replace(Regex("""\\begin\{equation\*?\}"""), "")
        .replace(Regex("""\\end\{equation\*?\}"""), "")
        .trim()

    private fun unwrap(raw: String): String = when {
        raw.startsWith("$$") && raw.endsWith("$$") && raw.length >= 4 -> raw.substring(2, raw.length - 2)
        raw.startsWith("\\[") && raw.endsWith("\\]") && raw.length >= 4 -> raw.substring(2, raw.length - 2)
        raw.startsWith("\\(") && raw.endsWith("\\)") && raw.length >= 4 -> raw.substring(2, raw.length - 2)
        raw.startsWith("$") && raw.endsWith("$") -> raw.substring(1, raw.length - 1)
        else -> raw
    }
}
