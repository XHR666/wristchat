package io.github.xhr666.wristchat.data

import kotlin.math.abs

/**
 * 纯 Kotlin 轻量级 SVG 离线解析器：
 * 支持 `<svg viewBox>`、`<g transform>` 继承、`<path d>`、`<rect>`、`<circle>`、`<ellipse>`、
 * `<line>`、`<polyline>`、`<polygon>`、`<text>` 以及十六进制 / rgb / 命名颜色。
 */
object SvgGraph {
    data class PaintStyle(
        val fill: Int? = null,          // null = 未指定, 0 = none, 非零 = ARGB
        val fillCurrent: Boolean = false,
        val stroke: Int? = null,        // null = 未指定, 0 = none, 非零 = ARGB
        val strokeCurrent: Boolean = false,
        val strokeWidth: Float = 2f,
        val opacity: Float = 1f,
        val dashed: Boolean = false,
        val markerEnd: Boolean = false,
    )

    data class Transform(
        val tx: Float = 0f,
        val ty: Float = 0f,
        val sx: Float = 1f,
        val sy: Float = 1f,
        val rotDeg: Float = 0f,
        val rotCx: Float = 0f,
        val rotCy: Float = 0f,
    ) {
        fun combine(other: Transform): Transform =
            Transform(
                tx = tx + other.tx * sx,
                ty = ty + other.ty * sy,
                sx = sx * other.sx,
                sy = sy * other.sy,
                rotDeg = if (other.rotDeg != 0f) other.rotDeg else rotDeg,
                rotCx = if (other.rotDeg != 0f) other.rotCx else rotCx,
                rotCy = if (other.rotDeg != 0f) other.rotCy else rotCy,
            )
        fun x(v: Float): Float = tx + v * sx
        fun y(v: Float): Float = ty + v * sy
    }

    sealed class Shape {
        abstract val style: PaintStyle
        abstract val transform: Transform

        data class PathShape(val d: String, override val style: PaintStyle, override val transform: Transform) : Shape()
        data class RectShape(
            val x: Float, val y: Float, val w: Float, val h: Float, val rx: Float, val ry: Float,
            override val style: PaintStyle, override val transform: Transform,
        ) : Shape()
        data class CircleShape(
            val cx: Float, val cy: Float, val r: Float,
            override val style: PaintStyle, override val transform: Transform,
        ) : Shape()
        data class EllipseShape(
            val cx: Float, val cy: Float, val rx: Float, val ry: Float,
            override val style: PaintStyle, override val transform: Transform,
        ) : Shape()
        data class LineShape(
            val x1: Float, val y1: Float, val x2: Float, val y2: Float,
            override val style: PaintStyle, override val transform: Transform,
        ) : Shape()
        data class PolyShape(
            val pts: List<Pair<Float, Float>>, val closed: Boolean,
            override val style: PaintStyle, override val transform: Transform,
        ) : Shape()
        data class TextShape(
            val x: Float, val y: Float, val text: String, val fontSize: Float, val anchor: String,
            override val style: PaintStyle, override val transform: Transform,
        ) : Shape()
    }

    data class SvgDoc(
        val viewBoxX: Float,
        val viewBoxY: Float,
        val width: Float,
        val height: Float,
        val shapes: List<Shape>,
    )

    private val tagRegex = Regex("""<(/?)([A-Za-z][A-Za-z0-9:_-]*)([^>]*?)(/?)>""")
    private val attrRegex = Regex("""([A-Za-z_:][A-Za-z0-9_.:-]*)\s*=\s*(?:"([^"]*)"|'([^']*)')""")

    fun parse(src: String): SvgDoc? {
        val startIdx = src.indexOf("<svg", ignoreCase = true)
        if (startIdx < 0) return null
        val endIdx = src.lastIndexOf("</svg>", ignoreCase = true).let { if (it > startIdx) it + 6 else src.length }
        val xml = src.substring(startIdx, endIdx)
            .replace(Regex("""<!--[\s\S]*?-->"""), "")

        var vbX = 0f
        var vbY = 0f
        var vbW = 0f
        var vbH = 0f
        var hasViewBox = false
        val shapes = ArrayList<Shape>()
        val styleStack = ArrayDeque<PaintStyle>()
        val tfStack = ArrayDeque<Transform>()
        styleStack.addLast(PaintStyle())
        tfStack.addLast(Transform())

        val skipTags = setOf("defs", "clippath", "mask", "marker", "symbol", "style", "title", "desc")
        var skipDepth = 0
        val matches = tagRegex.findAll(xml).toList()
        var idx = 0
        while (idx < matches.size) {
            val m = matches[idx]
            val closing = m.groupValues[1] == "/"
            val tag = m.groupValues[2].lowercase()
            val attrStr = m.groupValues[3]
            val selfClose = m.groupValues[4] == "/"

            if (closing) {
                if (tag in skipTags && skipDepth > 0) {
                    skipDepth--
                } else if (skipDepth == 0 && tag == "g" && styleStack.size > 1) {
                    styleStack.removeLast()
                    tfStack.removeLast()
                }
                idx++
                continue
            }
            if (tag in skipTags) {
                if (!selfClose) skipDepth++
                idx++
                continue
            }
            if (skipDepth > 0) {
                idx++
                continue
            }

            val attrs = parseAttrs(attrStr)
            val curStyle = mergeStyle(styleStack.last(), attrs)
            val curTf = tfStack.last().combine(parseTransform(attrs["transform"]))

            when (tag) {
                "svg" -> {
                    val vb = attrs["viewbox"]?.trim()?.split(Regex("""[\s,]+"""))?.mapNotNull { it.toFloatOrNull() }
                    if (vb != null && vb.size >= 4 && vb[2] > 0f && vb[3] > 0f) {
                        vbX = vb[0]; vbY = vb[1]; vbW = vb[2]; vbH = vb[3]
                        hasViewBox = true
                    } else {
                        vbW = numAttr(attrs["width"]) ?: 0f
                        vbH = numAttr(attrs["height"]) ?: 0f
                        if (vbW > 0f && vbH > 0f) hasViewBox = true
                    }
                    styleStack[styleStack.lastIndex] = curStyle
                }
                "g" -> {
                    if (!selfClose) {
                        styleStack.addLast(curStyle)
                        tfStack.addLast(curTf)
                    }
                }
                "path" -> {
                    val d = attrs["d"]?.trim().orEmpty()
                    if (d.isNotEmpty()) shapes += Shape.PathShape(d, curStyle, curTf)
                }
                "rect" -> {
                    val x = numAttr(attrs["x"]) ?: 0f
                    val y = numAttr(attrs["y"]) ?: 0f
                    val w = numAttr(attrs["width"]) ?: 0f
                    val h = numAttr(attrs["height"]) ?: 0f
                    val rx = numAttr(attrs["rx"]) ?: 0f
                    val ry = numAttr(attrs["ry"]) ?: rx
                    if (w > 0f && h > 0f) shapes += Shape.RectShape(x, y, w, h, rx, ry, curStyle, curTf)
                }
                "circle" -> {
                    val cx = numAttr(attrs["cx"]) ?: 0f
                    val cy = numAttr(attrs["cy"]) ?: 0f
                    val r = numAttr(attrs["r"]) ?: 0f
                    if (r > 0f) shapes += Shape.CircleShape(cx, cy, r, curStyle, curTf)
                }
                "ellipse" -> {
                    val cx = numAttr(attrs["cx"]) ?: 0f
                    val cy = numAttr(attrs["cy"]) ?: 0f
                    val rx = numAttr(attrs["rx"]) ?: 0f
                    val ry = numAttr(attrs["ry"]) ?: 0f
                    if (rx > 0f && ry > 0f) shapes += Shape.EllipseShape(cx, cy, rx, ry, curStyle, curTf)
                }
                "line" -> {
                    val x1 = numAttr(attrs["x1"]) ?: 0f
                    val y1 = numAttr(attrs["y1"]) ?: 0f
                    val x2 = numAttr(attrs["x2"]) ?: 0f
                    val y2 = numAttr(attrs["y2"]) ?: 0f
                    shapes += Shape.LineShape(x1, y1, x2, y2, curStyle, curTf)
                }
                "polyline", "polygon" -> {
                    val pts = parsePoints(attrs["points"].orEmpty())
                    if (pts.size >= 2) shapes += Shape.PolyShape(pts, closed = tag == "polygon", curStyle, curTf)
                }
                "text" -> {
                    val x = numAttr(attrs["x"]) ?: 0f
                    val y = numAttr(attrs["y"]) ?: 0f
                    val fs = numAttr(attrs["font-size"]) ?: 14f
                    val anchor = attrs["text-anchor"]?.lowercase() ?: "start"
                    if (!selfClose && idx + 1 < matches.size) {
                        val contentStart = m.range.last + 1
                        var closeIdx = idx + 1
                        while (closeIdx < matches.size && !(matches[closeIdx].groupValues[1] == "/" && matches[closeIdx].groupValues[2].equals("text", true))) {
                            closeIdx++
                        }
                        if (closeIdx < matches.size) {
                            val rawText = xml.substring(contentStart, matches[closeIdx].range.first)
                                .replace(Regex("<[^>]+>"), "")
                                .let { unescapeXml(it) }
                                .trim()
                            if (rawText.isNotEmpty()) {
                                shapes += Shape.TextShape(x, y, rawText, fs, anchor, curStyle, curTf)
                            }
                            idx = closeIdx
                        }
                    }
                }
            }
            idx++
        }

        if (shapes.isEmpty()) return null
        if (!hasViewBox) {
            val bounds = estimateBounds(shapes)
            vbX = bounds[0]
            vbY = bounds[1]
            vbW = (bounds[2] - bounds[0]).coerceAtLeast(40f)
            vbH = (bounds[3] - bounds[1]).coerceAtLeast(40f)
        }
        return SvgDoc(vbX, vbY, vbW, vbH, shapes)
    }

    private fun parseAttrs(raw: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        attrRegex.findAll(raw).forEach { m ->
            val key = m.groupValues[1].lowercase()
            val v = m.groupValues[2].ifEmpty { m.groupValues[3] }
            map[key] = v
        }
        // 展开内联 style="fill:...;stroke:..."
        map["style"]?.split(';')?.forEach { item ->
            val colon = item.indexOf(':')
            if (colon > 0) {
                val k = item.substring(0, colon).trim().lowercase()
                val v = item.substring(colon + 1).trim()
                if (k.isNotEmpty() && v.isNotEmpty()) map[k] = v
            }
        }
        return map
    }

    private fun mergeStyle(parent: PaintStyle, attrs: Map<String, String>): PaintStyle {
        var fill = parent.fill
        var fillCurrent = parent.fillCurrent
        attrs["fill"]?.let { v ->
            if (v.equals("currentcolor", true)) { fill = null; fillCurrent = true }
            else { fill = parseColor(v); fillCurrent = false }
        }
        var stroke = parent.stroke
        var strokeCurrent = parent.strokeCurrent
        attrs["stroke"]?.let { v ->
            if (v.equals("currentcolor", true)) { stroke = null; strokeCurrent = true }
            else { stroke = parseColor(v); strokeCurrent = false }
        }
        val sw = numAttr(attrs["stroke-width"]) ?: parent.strokeWidth
        val op = numAttr(attrs["opacity"])?.coerceIn(0f, 1f)?.let { parent.opacity * it } ?: parent.opacity
        val dashed = attrs["stroke-dasharray"]?.let { it.isNotBlank() && !it.equals("none", true) } ?: parent.dashed
        val markerEnd = attrs["marker-end"]?.isNotBlank() == true
        return PaintStyle(fill, fillCurrent, stroke, strokeCurrent, sw, op, dashed, markerEnd)
    }

    private fun parseTransform(raw: String?): Transform {
        if (raw.isNullOrBlank()) return Transform()
        var tf = Transform()
        Regex("""translate\(\s*([+-]?\d+(?:\.\d+)?)(?:[\s,]+([+-]?\d+(?:\.\d+)?))?\s*\)""").findAll(raw).forEach { m ->
            val tx = m.groupValues[1].toFloatOrNull() ?: 0f
            val ty = m.groupValues[2].toFloatOrNull() ?: 0f
            tf = tf.combine(Transform(tx = tx, ty = ty))
        }
        Regex("""scale\(\s*([+-]?\d+(?:\.\d+)?)(?:[\s,]+([+-]?\d+(?:\.\d+)?))?\s*\)""").findAll(raw).forEach { m ->
            val sx = m.groupValues[1].toFloatOrNull() ?: 1f
            val sy = m.groupValues[2].toFloatOrNull() ?: sx
            tf = tf.combine(Transform(sx = sx, sy = sy))
        }
        Regex("""rotate\(\s*([+-]?\d+(?:\.\d+)?)(?:[\s,]+([+-]?\d+(?:\.\d+)?)[\s,]+([+-]?\d+(?:\.\d+)?))?\s*\)""").find(raw)?.let { m ->
            val deg = m.groupValues[1].toFloatOrNull() ?: 0f
            val cx = m.groupValues[2].toFloatOrNull() ?: 0f
            val cy = m.groupValues[3].toFloatOrNull() ?: 0f
            tf = tf.copy(rotDeg = deg, rotCx = cx, rotCy = cy)
        }
        return tf
    }

    private fun numAttr(raw: String?): Float? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim().removeSuffix("px").removeSuffix("pt").removeSuffix("em").trim()
        return cleaned.toFloatOrNull()
    }

    private fun parsePoints(raw: String): List<Pair<Float, Float>> {
        val nums = Regex("""[+-]?\d+(?:\.\d+)?""").findAll(raw).mapNotNull { it.value.toFloatOrNull() }.toList()
        val out = ArrayList<Pair<Float, Float>>(nums.size / 2)
        var i = 0
        while (i + 1 < nums.size) {
            out += nums[i] to nums[i + 1]
            i += 2
        }
        return out
    }

    private fun estimateBounds(shapes: List<Shape>): FloatArray {
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        fun add(x: Float, y: Float) {
            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
        }
        for (s in shapes) {
            val tf = s.transform
            when (s) {
                is Shape.RectShape -> { add(tf.x(s.x), tf.y(s.y)); add(tf.x(s.x + s.w), tf.y(s.y + s.h)) }
                is Shape.CircleShape -> { add(tf.x(s.cx - s.r), tf.y(s.cy - s.r)); add(tf.x(s.cx + s.r), tf.y(s.cy + s.r)) }
                is Shape.EllipseShape -> { add(tf.x(s.cx - s.rx), tf.y(s.cy - s.ry)); add(tf.x(s.cx + s.rx), tf.y(s.cy + s.ry)) }
                is Shape.LineShape -> { add(tf.x(s.x1), tf.y(s.y1)); add(tf.x(s.x2), tf.y(s.y2)) }
                is Shape.PolyShape -> s.pts.forEach { add(tf.x(it.first), tf.y(it.second)) }
                is Shape.TextShape -> { add(tf.x(s.x), tf.y(s.y - s.fontSize)); add(tf.x(s.x + s.text.length * s.fontSize * 0.6f), tf.y(s.y + 4f)) }
                is Shape.PathShape -> {
                    val nums = Regex("""[+-]?\d+(?:\.\d+)?""").findAll(s.d).mapNotNull { it.value.toFloatOrNull() }.toList()
                    var i = 0
                    while (i + 1 < nums.size) {
                        add(tf.x(nums[i]), tf.y(nums[i + 1]))
                        i += 2
                    }
                }
            }
        }
        if (!minX.isFinite()) return floatArrayOf(0f, 0f, 100f, 100f)
        val pad = 8f
        return floatArrayOf(minX - pad, minY - pad, maxX + pad, maxY + pad)
    }

    private fun unescapeXml(s: String): String = s
        .replace("&lt;", "<").replace("&gt;", ">")
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&apos;", "'")

    /** 解析常见 SVG 颜色（返回 0 表示 none，null 表示不识别）。 */
    fun parseColor(raw: String): Int? {
        val t = raw.trim().lowercase()
        if (t == "none" || t == "transparent") return 0
        if (t.startsWith("#")) {
            val hex = t.substring(1)
            return when (hex.length) {
                3 -> {
                    val r = hex[0].digitToIntOrNull(16)?.let { it * 17 } ?: return null
                    val g = hex[1].digitToIntOrNull(16)?.let { it * 17 } ?: return null
                    val b = hex[2].digitToIntOrNull(16)?.let { it * 17 } ?: return null
                    (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
                6 -> hex.toIntOrNull(16)?.let { (0xFF shl 24) or it }
                8 -> hex.toLongOrNull(16)?.toInt()
                else -> null
            }
        }
        val rgb = Regex("""rgb\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)\s*\)""").matchEntire(t)
        if (rgb != null) {
            val r = rgb.groupValues[1].toInt().coerceIn(0, 255)
            val g = rgb.groupValues[2].toInt().coerceIn(0, 255)
            val b = rgb.groupValues[3].toInt().coerceIn(0, 255)
            return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return namedColors[t]
    }

    private val namedColors = mapOf(
        "black" to 0xFF000000.toInt(),
        "white" to 0xFFFFFFFF.toInt(),
        "red" to 0xFFE53935.toInt(),
        "blue" to 0xFF1E88E5.toInt(),
        "green" to 0xFF43A047.toInt(),
        "orange" to 0xFFFB8C00.toInt(),
        "yellow" to 0xFFFDD835.toInt(),
        "purple" to 0xFF8E24AA.toInt(),
        "cyan" to 0xFF00ACC1.toInt(),
        "teal" to 0xFF00897B.toInt(),
        "pink" to 0xFFD81B60.toInt(),
        "magenta" to 0xFFD81B60.toInt(),
        "gray" to 0xFF8E97A0.toInt(),
        "grey" to 0xFF8E97A0.toInt(),
        "silver" to 0xFFB0BEC5.toInt(),
        "brown" to 0xFF6D4C41.toInt(),
    )
}
