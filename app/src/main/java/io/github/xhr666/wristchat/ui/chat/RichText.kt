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
            io.github.xhr666.wristchat.data.TikzSketch.parse(body)?.let { return sketchBitmap(it, color) }
            if (FormulaText.unsupported(body)) {
                val plot = io.github.xhr666.wristchat.data.PgfPlot.series(body) ?: return null
                return plotBitmap(ctx.resources, plot.points, color)
            }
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
            if (plot != null && appendPlot(tv, out, plot.points, color)) return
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

    private fun appendPlot(tv: TextView, out: SpannableStringBuilder, points: List<Pair<Float, Float>>, color: Int): Boolean {
        return try {
            val bmp = plotBitmap(tv.resources, points, color) ?: return false
            val drawable = android.graphics.drawable.BitmapDrawable(tv.resources, bmp)
            drawable.setBounds(0, 0, bmp.width, bmp.height)
            appendImage(out, drawable)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun plotBitmap(res: android.content.res.Resources, points: List<Pair<Float, Float>>, color: Int): android.graphics.Bitmap? {
        if (points.size < 2) return null
        val viewport = res.displayMetrics.widthPixels
        val w = io.github.xhr666.wristchat.ui.FormulaLayout.plotWidth(viewport)
        val h = (w * 0.62f).toInt().coerceAtLeast(1)
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.color = color
        paint.strokeWidth = 3f
        paint.style = android.graphics.Paint.Style.STROKE
        val pad = 16f
        val xs = points.map { it.first }
        val ys = points.map { it.second }
        val minX = xs.min(); val maxX = xs.max()
        val minY = ys.min(); val maxY = ys.max()
        val dx = (maxX - minX).let { if (it < 1e-4f) 1f else it }
        val dy = (maxY - minY).let { if (it < 1e-4f) 1f else it }
        fun mx(x: Float) = pad + (x - minX) / dx * (w - 2 * pad)
        fun my(y: Float) = h - pad - (y - minY) / dy * (h - 2 * pad)
        val axis = android.graphics.Paint(paint)
        axis.strokeWidth = 1.5f
        axis.color = (color and 0x00FFFFFF) or 0x66000000
        val zeroY = my(0f).coerceIn(pad, h - pad)
        val zeroX = mx(0f).coerceIn(pad, w - pad)
        canvas.drawLine(pad, zeroY, w - pad, zeroY, axis)
        canvas.drawLine(zeroX, pad, zeroX, h - pad, axis)
        val path = android.graphics.Path()
        points.forEachIndexed { i, p ->
            if (i == 0) path.moveTo(mx(p.first), my(p.second)) else path.lineTo(mx(p.first), my(p.second))
        }
        canvas.drawPath(path, paint)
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
                val dx = y1 - y2
                val dy = x2 - x1
                val len = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(1f)
                val ox = dx / len * 3f
                val oy = dy / len * 3f
                val lines = when (b.order) { 3 -> listOf(-1f, 0f, 1f); 2 -> listOf(-0.7f, 0.7f); else -> listOf(0f) }
                lines.forEach { k ->
                    canvas.drawLine(x1 + ox * k, y1 + oy * k, x2 + ox * k, y2 + oy * k, paint)
                }
            }
            val text = android.graphics.Paint(paint)
            text.style = android.graphics.Paint.Style.FILL
            text.textSize = 22f
            text.textAlign = android.graphics.Paint.Align.CENTER
            fig.atoms.forEach { a ->
                if (a.text.isBlank()) return@forEach
                val label = a.text.removePrefix("\\")
                val mid = (text.ascent() + text.descent()) / 2f
                canvas.drawText(label, mapX(a.x), mapY(a.y) - mid, text)
            }
        }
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
        return drawScene(pts, color, io.github.xhr666.wristchat.ui.FormulaLayout.plotWidth(400), 260) { canvas, mapX, mapY, paint ->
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
                        canvas.drawText(op.text, mapX(op.at.first), mapY(op.at.second), text)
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
        draw: (android.graphics.Canvas, (Float) -> Float, (Float) -> Float, android.graphics.Paint) -> Unit,
    ): android.graphics.Bitmap {
        val bmp = android.graphics.Bitmap.createBitmap(w.coerceAtLeast(1), h.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.color = color
        paint.strokeWidth = 3f
        paint.style = android.graphics.Paint.Style.STROKE
        val pad = 24f
        val xs = pts.map { it.first }
        val ys = pts.map { it.second }
        val minX = xs.minOrNull() ?: 0f
        val maxX = xs.maxOrNull() ?: 1f
        val minY = ys.minOrNull() ?: 0f
        val maxY = ys.maxOrNull() ?: 1f
        val dx = maxX - minX
        val dy = maxY - minY
        fun mapX(x: Float) = if (dx < 1e-3f) w / 2f else pad + (x - minX) / dx * (w - 2 * pad)
        fun mapY(y: Float) = if (dy < 1e-3f) h / 2f else h - pad - (y - minY) / dy * (h - 2 * pad)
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
