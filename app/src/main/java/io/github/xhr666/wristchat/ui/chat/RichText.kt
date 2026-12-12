package io.github.xhr666.wristchat.ui.chat

import android.os.Build
import android.text.SpannableStringBuilder
import android.text.method.LinkMovementMethod
import android.text.style.ImageSpan
import android.util.LruCache
import android.widget.TextView
import io.github.xhr666.wristchat.data.FormulaText
import io.github.xhr666.wristchat.data.LatexBodies
import io.github.xhr666.wristchat.data.StreamRender
import io.noties.markwon.Markwon
import ru.noties.jlatexmath.JLatexMathAndroid
import ru.noties.jlatexmath.JLatexMathDrawable

/**
 * 气泡文字:Markwon 排 Markdown,JLatexMath 把闭合公式画成图嵌进去。
 * 流式输出时未闭合的符号留在末尾,原样显示。
 */
object RichText {
    private val images = LruCache<String, JLatexMathDrawable>(24)
    @Volatile private var inited = false

    fun bind(tv: TextView, markwon: Markwon, source: String, color: Int) {
        val text = LatexBodies.forDisplay(source)
        val parts = StreamRender.split(text)
        val spanned = SpannableStringBuilder()
        for (seg in segments(parts.ready)) {
            when (seg) {
                is Seg.Md -> if (seg.text.isNotEmpty()) spanned.append(markwon.toMarkdown(seg.text))
                is Seg.Math -> appendFormula(tv, spanned, seg.body, color)
            }
        }
        if (parts.pending.isNotEmpty()) {
            if (spanned.isNotEmpty() && spanned.last() != '\n') spanned.append('\n')
            spanned.append(parts.pending)
        }
        tv.setTextColor(color)
        tv.text = if (spanned.isEmpty()) source else spanned
        tv.movementMethod = LinkMovementMethod.getInstance()
    }

    /** 公式画成原尺寸位图。调用方放进可横向滑动的一行，不再和正文挤在一起。 */
    fun image(ctx: android.content.Context, body: String, color: Int, textSizePx: Float): android.graphics.Bitmap? {
        return try {
            io.github.xhr666.wristchat.data.ChemFig.parse(body)?.let { return chemBitmap(it, color) }
            LatexBodies.boxText(body)?.let { return textBox(it, color) }
            val sketch = io.github.xhr666.wristchat.data.TikzSketch.parse(body)
            val plot = io.github.xhr666.wristchat.data.PgfPlot.series(body)
            if (plot != null && sketch?.any { it is io.github.xhr666.wristchat.data.TikzSketch.Op.Label } != true) {
                return plotBitmap(ctx.resources, plot, color)
            }
            if (sketch != null) return sketchBitmap(sketch, color)
            val tv = TextView(ctx)
            tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, io.github.xhr666.wristchat.ui.FormulaInk.paintPx(textSizePx))
            val drawable = formula(tv, body, color)
            if (drawable != null) return raster(drawable)
            val inner = LatexBodies.unwrapBox(body) ?: return null
            val boxed = formula(tv, inner, color) ?: return null
            frame(raster(boxed), color)
        } catch (_: Throwable) {
            null
        }
    }

    private fun appendFormula(tv: TextView, out: SpannableStringBuilder, body: String, color: Int) {
        if (FormulaText.unsupported(body)) {
            val plot = io.github.xhr666.wristchat.data.PgfPlot.series(body)
            if (plot != null && appendPlot(tv, out, plot, color)) return
            if (out.isNotEmpty() && out.last() != '\n') out.append('\n')
            out.append(FormulaText.fallback(body))
            return
        }
        val drawable = formula(tv, body, color)
        if (drawable == null) {
            if (out.isNotEmpty() && out.last() != '\n') out.append('\n')
            out.append(FormulaText.fallback(body))
            return
        }
        appendImage(out, drawable)
    }

    private fun appendPlot(tv: TextView, out: SpannableStringBuilder, series: io.github.xhr666.wristchat.data.PgfPlot.Series, color: Int): Boolean {
        return try {
            val bmp = plotBitmap(tv.resources, series, color) ?: return false
            val drawable = android.graphics.drawable.BitmapDrawable(tv.resources, bmp)
            drawable.setBounds(0, 0, bmp.width, bmp.height)
            appendImage(out, drawable)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun plotBitmap(res: android.content.res.Resources, series: io.github.xhr666.wristchat.data.PgfPlot.Series, color: Int): android.graphics.Bitmap? {
        val points = series.points
        if (points.size < 2) return null
        val viewport = res.displayMetrics.widthPixels
        val w = io.github.xhr666.wristchat.ui.FormulaLayout.plotWidth(viewport)
        val h = (w * 0.72f).toInt().coerceAtLeast(1)
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.color = color
        paint.strokeWidth = 3f
        paint.style = android.graphics.Paint.Style.STROKE
        val padL = if (series.ylabel.isEmpty()) 28f else 44f
        val padB = if (series.xlabel.isEmpty()) 28f else 40f
        val padT = if (series.ylabel.isEmpty()) 16f else 36f
        val padR = 16f
        val xs = points.map { it.first }
        val ys = points.map { it.second }
        val minX = xs.min(); val maxX = xs.max()
        val minY = ys.min(); val maxY = ys.max()
        val dx = (maxX - minX).let { if (it < 1e-4f) 1f else it }
        val dy = (maxY - minY).let { if (it < 1e-4f) 1f else it }
        fun mx(x: Float) = padL + (x - minX) / dx * (w - padL - padR)
        fun my(y: Float) = h - padB - (y - minY) / dy * (h - padT - padB)
        val axis = android.graphics.Paint(paint)
        axis.strokeWidth = 2f
        canvas.drawRect(padL, padT, w - padR, h - padB, axis)
        if (minY <= 0f && maxY >= 0f) canvas.drawLine(padL, my(0f), w - padR, my(0f), axis)
        if (minX <= 0f && maxX >= 0f) canvas.drawLine(mx(0f), padT, mx(0f), h - padB, axis)
        val path = android.graphics.Path()
        if (series.smooth && points.size >= 3) {
            path.moveTo(mx(points[0].first), my(points[0].second))
            for (i in 1 until points.size - 1) {
                val x1 = mx(points[i].first)
                val y1 = my(points[i].second)
                val x2 = mx(points[i + 1].first)
                val y2 = my(points[i + 1].second)
                path.quadTo(x1, y1, (x1 + x2) / 2f, (y1 + y2) / 2f)
            }
            val last = points.last()
            path.lineTo(mx(last.first), my(last.second))
        } else {
            points.forEachIndexed { i, p ->
                if (i == 0) path.moveTo(mx(p.first), my(p.second)) else path.lineTo(mx(p.first), my(p.second))
            }
        }
        canvas.drawPath(path, paint)
        val label = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        label.color = color
        label.textSize = 16f
        label.textAlign = android.graphics.Paint.Align.CENTER
        if (series.xlabel.isNotEmpty()) canvas.drawText(series.xlabel, w / 2f, h - 6f, label)
        if (series.ylabel.isNotEmpty()) {
            label.textAlign = android.graphics.Paint.Align.LEFT
            canvas.drawText(series.ylabel, 4f, 22f, label)
        }
        return bmp
    }

    private fun appendImage(out: SpannableStringBuilder, drawable: android.graphics.drawable.Drawable) {
        val at = out.length
        out.append('\uFFFC')
        val align = if (Build.VERSION.SDK_INT >= 29) ImageSpan.ALIGN_CENTER else ImageSpan.ALIGN_BASELINE
        out.setSpan(ImageSpan(drawable, align), at, at + 1, 33)
    }

    private fun raster(drawable: android.graphics.drawable.Drawable): android.graphics.Bitmap {
        val w = drawable.bounds.width().coerceAtLeast(1)
        val h = drawable.bounds.height().coerceAtLeast(1)
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        drawable.draw(android.graphics.Canvas(bmp))
        return bmp
    }

    private fun frame(src: android.graphics.Bitmap, color: Int): android.graphics.Bitmap {
        val pad = io.github.xhr666.wristchat.ui.FormulaInk.PAD
        val out = android.graphics.Bitmap.createBitmap(src.width + pad * 2, src.height + pad * 2, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        canvas.drawBitmap(src, pad.toFloat(), pad.toFloat(), null)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.style = android.graphics.Paint.Style.STROKE
        paint.strokeWidth = 3f
        paint.color = color
        canvas.drawRect(2f, 2f, out.width - 3f, out.height - 3f, paint)
        return out
    }

    private fun chemBitmap(fig: io.github.xhr666.wristchat.data.ChemFig.Fig, color: Int): android.graphics.Bitmap {
        val (w, h) = io.github.xhr666.wristchat.data.ChemFig.canvas(fig)
        val pts = fig.atoms.map { it.x to it.y }
        return drawScene(pts, color, w, h) { canvas, mapX, mapY, paint ->
            fig.bonds.forEach { b ->
                val a = fig.atoms[b.a]
                val c = fig.atoms[b.b]
                val x1 = mapX(a.x); val y1 = mapY(a.y)
                val x2 = mapX(c.x); val y2 = mapY(c.y)
                val ux = x2 - x1
                val uy = y2 - y1
                val len = kotlin.math.hypot(ux.toDouble(), uy.toDouble()).toFloat().coerceAtLeast(1f)
                val insetA = if (a.text.isBlank()) 0f else 16f
                val insetB = if (c.text.isBlank()) 0f else 16f
                val sx = x1 + ux / len * insetA
                val sy = y1 + uy / len * insetA
                val ex = x2 - ux / len * insetB
                val ey = y2 - uy / len * insetB
                val dx = sy - ey
                val dy = ex - sx
                val span = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(1f)
                val ox = dx / span * 3f
                val oy = dy / span * 3f
                val lines = when (b.order) { 3 -> listOf(-1f, 0f, 1f); 2 -> listOf(-0.7f, 0.7f); else -> listOf(0f) }
                lines.forEach { k ->
                    canvas.drawLine(sx + ox * k, sy + oy * k, ex + ox * k, ey + oy * k, paint)
                }
            }
            fig.atoms.forEach { a ->
                if (a.text.isBlank()) return@forEach
                drawPieces(canvas, io.github.xhr666.wristchat.data.ChemFig.pieces(a.text), mapX(a.x), mapY(a.y), color)
            }
        }
    }

    private fun drawPieces(
        canvas: android.graphics.Canvas,
        parts: List<io.github.xhr666.wristchat.data.ChemFig.Piece>,
        cx: Float,
        cy: Float,
        color: Int,
    ) {
        if (parts.isEmpty()) return
        val base = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        base.color = color
        base.textSize = 22f
        base.textAlign = android.graphics.Paint.Align.LEFT
        val sub = android.graphics.Paint(base)
        sub.textSize = 14f
        var width = 0f
        parts.forEach { width += if (it.script == 0) base.measureText(it.text) else sub.measureText(it.text) }
        var x = cx - width / 2f
        val mid = (base.ascent() + base.descent()) / 2f
        parts.forEach { p ->
            val paint = if (p.script == 0) base else sub
            val y = when (p.script) {
                -1 -> cy - mid + 8f
                1 -> cy - mid - 8f
                else -> cy - mid
            }
            canvas.drawText(p.text, x, y, paint)
            x += paint.measureText(p.text)
        }
    }

    private fun textBox(text: String, color: Int): android.graphics.Bitmap {
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.color = color
        paint.textSize = 28f
        val maxW = 280f
        val lines = ArrayList<String>()
        var rest = text
        while (rest.isNotEmpty()) {
            val count = paint.breakText(rest, true, maxW, null).coerceAtLeast(1)
            lines += rest.substring(0, count)
            rest = rest.substring(count)
        }
        val lineH = (paint.fontMetrics.descent - paint.fontMetrics.ascent).toInt() + 4
        val w = (lines.maxOf { paint.measureText(it) } + 28f).toInt().coerceAtLeast(48)
        val h = lineH * lines.size + 24
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        val box = android.graphics.Paint(paint)
        box.style = android.graphics.Paint.Style.STROKE
        box.strokeWidth = 2.5f
        canvas.drawRoundRect(2f, 2f, w - 3f, h - 3f, 8f, 8f, box)
        var y = 12f - paint.ascent()
        lines.forEach { line ->
            canvas.drawText(line, 14f, y, paint)
            y += lineH
        }
        return bmp
    }

    private fun sketchBitmap(ops: List<io.github.xhr666.wristchat.data.TikzSketch.Op>, color: Int): android.graphics.Bitmap {
        val pts = ArrayList<Pair<Float, Float>>()
        ops.forEach { op ->
            when (op) {
                is io.github.xhr666.wristchat.data.TikzSketch.Op.Poly -> pts.addAll(op.pts)
                is io.github.xhr666.wristchat.data.TikzSketch.Op.Curve -> pts.addAll(op.pts)
                is io.github.xhr666.wristchat.data.TikzSketch.Op.Circle -> {
                    pts += (op.c.first - op.r) to (op.c.second - op.r)
                    pts += (op.c.first + op.r) to (op.c.second + op.r)
                }
                is io.github.xhr666.wristchat.data.TikzSketch.Op.Label -> pts += op.at
            }
        }
        return drawScene(
            pts, color,
            io.github.xhr666.wristchat.ui.FormulaLayout.plotWidth(400), 260,
            if (ops.any { it is io.github.xhr666.wristchat.data.TikzSketch.Op.Label }) 56f else 24f,
        ) { canvas, mapX, mapY, paint ->
            ops.forEach { op ->
                when (op) {
                    is io.github.xhr666.wristchat.data.TikzSketch.Op.Poly -> {
                        val path = android.graphics.Path()
                        op.pts.forEachIndexed { i, p ->
                            if (i == 0) path.moveTo(mapX(p.first), mapY(p.second)) else path.lineTo(mapX(p.first), mapY(p.second))
                        }
                        canvas.drawPath(path, paint)
                    }
                    is io.github.xhr666.wristchat.data.TikzSketch.Op.Curve -> {
                        val path = android.graphics.Path()
                        op.pts.forEachIndexed { i, p ->
                            if (i == 0) path.moveTo(mapX(p.first), mapY(p.second)) else path.lineTo(mapX(p.first), mapY(p.second))
                        }
                        canvas.drawPath(path, paint)
                    }
                    is io.github.xhr666.wristchat.data.TikzSketch.Op.Circle -> {
                        canvas.drawCircle(mapX(op.c.first), mapY(op.c.second), kotlin.math.abs(mapX(op.c.first + op.r) - mapX(op.c.first)), paint)
                    }
                    is io.github.xhr666.wristchat.data.TikzSketch.Op.Label -> {
                        val text = android.graphics.Paint(paint)
                        text.style = android.graphics.Paint.Style.FILL
                        text.textSize = 28f
                        text.textAlign = android.graphics.Paint.Align.CENTER
                        canvas.drawText(op.text, mapX(op.at.first), mapY(op.at.second) - 16f, text)
                    }
                }
            }
        }
    }

    private fun drawScene(
        pts: List<Pair<Float, Float>>,
        color: Int,
        w: Int,
        h: Int,
        padTop: Float = 24f,
        draw: (android.graphics.Canvas, (Float) -> Float, (Float) -> Float, android.graphics.Paint) -> Unit,
    ): android.graphics.Bitmap {
        val bmp = android.graphics.Bitmap.createBitmap(w.coerceAtLeast(1), h.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.color = color
        paint.strokeWidth = 3f
        paint.style = android.graphics.Paint.Style.STROKE
        val padX = 24f
        val padBottom = 24f
        val xs = pts.map { it.first }
        val ys = pts.map { it.second }
        val minX = xs.minOrNull() ?: 0f
        val maxX = xs.maxOrNull() ?: 1f
        val minY = ys.minOrNull() ?: 0f
        val maxY = ys.maxOrNull() ?: 1f
        val dx = maxX - minX
        val dy = maxY - minY
        fun mapX(x: Float) = if (dx < 1e-3f) w / 2f else padX + (x - minX) / dx * (w - 2 * padX)
        fun mapY(y: Float) = if (dy < 1e-3f) h / 2f else h - padBottom - (y - minY) / dy * (h - padTop - padBottom)
        draw(canvas, ::mapX, ::mapY, paint)
        return bmp
    }

    private sealed class Seg {
        data class Md(val text: String) : Seg()
        data class Math(val body: String) : Seg()
    }

    private fun segments(src: String): List<Seg> {
        if (src.isEmpty()) return emptyList()
        val out = ArrayList<Seg>()
        var i = 0
        for ((range, body) in LatexBodies.ranges(src)) {
            if (range.first > i) out += Seg.Md(src.substring(i, range.first))
            out += Seg.Math(body)
            i = range.last + 1
        }
        if (i < src.length) out += Seg.Md(src.substring(i))
        return out
    }

    private fun formula(tv: TextView, latex: String, color: Int): JLatexMathDrawable? {
        if (latex.isBlank() || latex.length > 4096) return null
        for (tryBody in LatexBodies.attempts(latex)) {
            build(tv, tryBody, color)?.let { return it }
        }
        return null
    }

    private fun build(tv: TextView, latex: String, color: Int): JLatexMathDrawable? {
        val key = latex + "#" + color + "#" + tv.textSize.toInt()
        images.get(key)?.let { return it }
        return try {
            if (!inited) {
                JLatexMathAndroid.init(tv.context.applicationContext)
                inited = true
            }
            val drawable = JLatexMathDrawable.builder(latex)
                .textSize(io.github.xhr666.wristchat.ui.FormulaInk.paintPx(tv.textSize))
                .color(color)
                .padding(
                    io.github.xhr666.wristchat.ui.FormulaInk.PAD,
                    io.github.xhr666.wristchat.ui.FormulaInk.PAD,
                    io.github.xhr666.wristchat.ui.FormulaInk.PAD,
                    io.github.xhr666.wristchat.ui.FormulaInk.PAD,
                )
                .build()
            val viewport = tv.resources.displayMetrics.widthPixels.coerceAtLeast(1)
            val iw = drawable.intrinsicWidth.coerceAtLeast(1)
            val ih = drawable.intrinsicHeight.coerceAtLeast(1)
            val scale = io.github.xhr666.wristchat.ui.FormulaLayout.scale(iw, viewport)
            val w = io.github.xhr666.wristchat.ui.FormulaLayout.placedWidth(iw, viewport)
            val h = io.github.xhr666.wristchat.ui.FormulaLayout.placedHeight(ih, scale)
            drawable.setBounds(0, 0, w, h)
            images.put(key, drawable)
            drawable
        } catch (_: Throwable) {
            null
        }
    }
}
