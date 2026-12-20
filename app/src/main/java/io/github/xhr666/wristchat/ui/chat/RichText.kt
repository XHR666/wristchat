package io.github.xhr666.wristchat.ui.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ImageSpan
import android.util.LruCache
import io.github.xhr666.wristchat.data.LatexBodies
import io.github.xhr666.wristchat.data.RichDoc
import io.noties.markwon.Markwon
import ru.noties.jlatexmath.JLatexMathAndroid
import ru.noties.jlatexmath.JLatexMathDrawable

/**
 * 气泡富文本：Markwon 排 Markdown，JLatexMath / 矢量画布把公式与图形画成位图。
 * 不超出气泡宽度的公式以 ImageSpan 嵌在段落内与文字同行显示，超宽公式单独成横向滚动行。
 */
object RichText {
    private val images = LruCache<String, JLatexMathDrawable>(32)
    private val bitmaps = LruCache<String, Bitmap>(48)
    @Volatile private var inited = false

    /** 渲染含行内公式占位符的 Markdown 段落。占位符会被替换为居中的公式 ImageSpan。 */
    fun renderParagraph(
        ctx: Context,
        markwon: Markwon,
        paragraph: RichDoc.RenderBlock.Paragraph,
        color: Int,
        textSizePx: Float,
    ): CharSequence {
        val md = markwon.toMarkdown(paragraph.markdown)
        if (paragraph.inlineFormulas.isEmpty()) return md
        val sb = SpannableStringBuilder(md)
        val align = if (Build.VERSION.SDK_INT >= 29) ImageSpan.ALIGN_CENTER else ImageSpan.ALIGN_BASELINE
        for (slot in paragraph.inlineFormulas) {
            var pos = sb.indexOf(slot.placeholder)
            while (pos >= 0) {
                val bmp = image(ctx, slot.body, color, textSizePx)
                if (bmp != null) {
                    val drawable = BitmapDrawable(ctx.resources, bmp)
                    drawable.setBounds(0, 0, bmp.width, bmp.height)
                    sb.replace(pos, pos + slot.placeholder.length, "\uFFFC")
                    sb.setSpan(ImageSpan(drawable, align), pos, pos + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    pos = sb.indexOf(slot.placeholder, pos + 1)
                } else {
                    sb.replace(pos, pos + slot.placeholder.length, slot.fallback)
                    pos = sb.indexOf(slot.placeholder, pos + slot.fallback.length)
                }
            }
        }
        return sb
    }

    /** 公式/图形画成原尺寸位图并缓存。 */
    fun image(ctx: Context, body: String, color: Int, textSizePx: Float): Bitmap? {
        val paintPx = io.github.xhr666.wristchat.ui.FormulaInk.paintPx(textSizePx)
        val cacheKey = "${body}#${color}#${paintPx.toInt()}"
        bitmaps.get(cacheKey)?.let { return it }
        val rendered = try {
            val bmp = io.github.xhr666.wristchat.data.ChemFig.parse(body)?.let { chemBitmap(it, color) }
                ?: LatexBodies.boxText(body)?.let { textBox(it, color) }
                ?: run {
                    val sketch = io.github.xhr666.wristchat.data.TikzSketch.parse(body)
                    val plot = io.github.xhr666.wristchat.data.PgfPlot.series(body)
                    if (plot != null && sketch?.any { it is io.github.xhr666.wristchat.data.TikzSketch.Op.Label } != true) {
                        plotBitmap(ctx.resources, plot, color)
                    } else if (sketch != null) {
                        sketchBitmap(sketch, color)
                    } else {
                        val drawable = formula(ctx, body, color, paintPx)
                        if (drawable != null) {
                            raster(drawable)
                        } else {
                            val inner = LatexBodies.unwrapBox(body)
                            val boxed = if (inner != null) formula(ctx, inner, color, paintPx) else null
                            if (boxed != null) frame(raster(boxed), color) else null
                        }
                    }
                }
            bmp
        } catch (_: Throwable) {
            null
        }
        if (rendered != null) bitmaps.put(cacheKey, rendered)
        return rendered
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

    private fun formula(ctx: Context, latex: String, color: Int, paintPx: Float): JLatexMathDrawable? {
        if (latex.isBlank() || latex.length > 4096) return null
        for (tryBody in LatexBodies.attempts(latex)) {
            build(ctx, tryBody, color, paintPx)?.let { return it }
        }
        return null
    }

    private fun build(ctx: Context, latex: String, color: Int, paintPx: Float): JLatexMathDrawable? {
        val key = latex + "#" + color + "#" + paintPx.toInt()
        images.get(key)?.let { return it }
        return try {
            if (!inited) {
                JLatexMathAndroid.init(ctx.applicationContext)
                inited = true
            }
            val drawable = JLatexMathDrawable.builder(latex)
                .textSize(paintPx)
                .color(color)
                .padding(
                    io.github.xhr666.wristchat.ui.FormulaInk.PAD,
                    io.github.xhr666.wristchat.ui.FormulaInk.PAD,
                    io.github.xhr666.wristchat.ui.FormulaInk.PAD,
                    io.github.xhr666.wristchat.ui.FormulaInk.PAD,
                )
                .build()
            val viewport = ctx.resources.displayMetrics.widthPixels.coerceAtLeast(1)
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
