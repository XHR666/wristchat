package io.github.xhr666.wristchat.ui.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ImageSpan
import android.util.LruCache
import io.github.xhr666.wristchat.data.ChemFig
import io.github.xhr666.wristchat.data.CircuitDiagram
import io.github.xhr666.wristchat.data.LatexBodies
import io.github.xhr666.wristchat.data.PgfPlot
import io.github.xhr666.wristchat.data.RichDoc
import io.github.xhr666.wristchat.data.TikzCd
import io.github.xhr666.wristchat.data.TikzSketch
import io.noties.markwon.Markwon
import ru.noties.jlatexmath.JLatexMathAndroid
import ru.noties.jlatexmath.JLatexMathDrawable

/**
 * 气泡富文本：Markwon 排 Markdown，JLatexMath / 原生 Canvas 把公式与多格式图表画成位图并缓存。
 * 不超出气泡宽度的公式以 ImageSpan 嵌在段落内与文字同行显示，超宽公式与图表单独成横向滚动块。
 */
object RichText {
    private val images = LruCache<String, JLatexMathDrawable>(48)
    private val bitmaps = LruCache<String, Bitmap>(96)
    private val layouts = LruCache<String, Pair<List<RichDoc.RenderBlock>, String>>(96)
    private val paragraphs = LruCache<String, CharSequence>(128)
    @Volatile private var inited = false
    @Volatile private var sharedMarkwon: Markwon? = null

    /** 进程级复用 Markwon 实例，避免每次进入聊天页在主线程重建插件链。 */
    fun markwon(ctx: Context): Markwon {
        sharedMarkwon?.let { return it }
        return synchronized(this) {
            sharedMarkwon ?: Markwon.create(ctx.applicationContext).also { sharedMarkwon = it }
        }
    }

    /** 后台预热 Markwon 与 JLatexMath 字体索引，降低冷启动后首条富文本渲染延迟。 */
    fun warmUp(ctx: Context) {
        val app = ctx.applicationContext
        runCatching { markwon(app) }
        if (!inited) {
            synchronized(this) {
                if (!inited) {
                    runCatching {
                        JLatexMathAndroid.init(app)
                        inited = true
                    }
                }
            }
        }
    }

    fun layoutKey(text: String, color: Int, textSizePx: Float, inlineMaxPx: Int): String =
        "${text.hashCode()}#${text.length}#${color}#${textSizePx.toInt()}#${inlineMaxPx}"

    fun cachedLayout(key: String): Pair<List<RichDoc.RenderBlock>, String>? = layouts.get(key)

    fun computeLayout(
        ctx: Context,
        text: String,
        color: Int,
        textSizePx: Float,
        inlineMaxPx: Int,
    ): Pair<List<RichDoc.RenderBlock>, String> {
        val key = layoutKey(text, color, textSizePx, inlineMaxPx)
        layouts.get(key)?.let { return it }
        val doc = RichDoc.parse(text, streaming = false)
        val blocks = RichDoc.layoutForWidth(doc.nodes, inlineMaxPx) { body ->
            image(ctx, body, color, textSizePx)?.width
        }
        val res = blocks to doc.pending
        layouts.put(key, res)
        return res
    }

    fun paragraphKey(paragraph: RichDoc.RenderBlock.Paragraph, color: Int, textSizePx: Float): String =
        "${paragraph.markdown.hashCode()}#${paragraph.markdown.length}#${paragraph.inlineFormulas.size}#${color}#${textSizePx.toInt()}"

    fun cachedParagraph(key: String): CharSequence? = paragraphs.get(key)

    /** 同步缓存快读（滚动进入视口时命中即免切换异步占位）。 */
    fun cachedImage(body: String, color: Int, textSizePx: Float): Bitmap? {
        val paintPx = io.github.xhr666.wristchat.ui.FormulaInk.paintPx(textSizePx)
        return bitmaps.get("${body}#${color}#${paintPx.toInt()}")
    }

    fun cachedDiagram(kind: RichDoc.DiagramKind, source: String, color: Int): Bitmap? =
        bitmaps.get("diag:${kind.name}#${color}#${source.hashCode()}#${source.length}")

    /** 渲染多格式离线图表并缓存。 */
    fun diagramBitmap(ctx: Context, kind: RichDoc.DiagramKind, source: String, color: Int): Bitmap? {
        val key = "diag:${kind.name}#${color}#${source.hashCode()}#${source.length}"
        bitmaps.get(key)?.let { return it }
        val viewport = ctx.resources.displayMetrics.widthPixels.coerceAtLeast(320)
        val bmp = DiagramCanvas.renderDiagram(kind, source, color, viewport)
        if (bmp != null) bitmaps.put(key, bmp)
        return bmp
    }

    /** 渲染含行内公式占位符的 Markdown 段落。占位符会被替换为居中的公式 ImageSpan。 */
    fun renderParagraph(
        ctx: Context,
        markwon: Markwon,
        paragraph: RichDoc.RenderBlock.Paragraph,
        color: Int,
        textSizePx: Float,
    ): CharSequence {
        val pKey = paragraphKey(paragraph, color, textSizePx)
        paragraphs.get(pKey)?.let { return it }
        val md = markwon.toMarkdown(paragraph.markdown)
        if (paragraph.inlineFormulas.isEmpty()) {
            paragraphs.put(pKey, md)
            return md
        }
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
        paragraphs.put(pKey, sb)
        return sb
    }

    /** 公式/化学式/TikZ/PGFPlots/CircuiTikZ/TikZ-cd 画成原尺寸位图并缓存。 */
    fun image(ctx: Context, body: String, color: Int, textSizePx: Float): Bitmap? {
        val paintPx = io.github.xhr666.wristchat.ui.FormulaInk.paintPx(textSizePx)
        val cacheKey = "${body}#${color}#${paintPx.toInt()}"
        bitmaps.get(cacheKey)?.let { return it }
        val viewport = ctx.resources.displayMetrics.widthPixels.coerceAtLeast(320)
        val rendered = try {
            ChemFig.parse(body)?.let { DiagramCanvas.renderChemFig(it, color) }
                ?: TikzCd.parse(body)?.let { DiagramCanvas.renderTikzCd(it, color) }
                ?: CircuitDiagram.parse(body)?.let { DiagramCanvas.renderCircuit(it, color) }
                ?: LatexBodies.boxText(body)?.let { textBox(it, color) }
                ?: run {
                    val surf3d = PgfPlot.surface3D(body)
                    if (surf3d != null) {
                        DiagramCanvas.renderSurface3D(surf3d, color, viewport)
                    } else {
                        val sketch = TikzSketch.parse(body)
                        val chart = PgfPlot.chart(body)
                        if (chart != null && sketch?.any { it is TikzSketch.Op.Label } != true) {
                            DiagramCanvas.renderChart(chart, color, viewport)
                        } else if (sketch != null) {
                            DiagramCanvas.renderTikz(sketch, color)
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
                }
        } catch (_: Throwable) {
            null
        }
        if (rendered != null) bitmaps.put(cacheKey, rendered)
        return rendered
    }

    private fun raster(drawable: android.graphics.drawable.Drawable): Bitmap {
        val w = drawable.bounds.width().coerceAtLeast(1)
        val h = drawable.bounds.height().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        drawable.draw(Canvas(bmp))
        return bmp
    }

    private fun frame(src: Bitmap, color: Int): Bitmap {
        val pad = io.github.xhr666.wristchat.ui.FormulaInk.PAD
        val out = Bitmap.createBitmap(src.width + pad * 2, src.height + pad * 2, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawBitmap(src, pad.toFloat(), pad.toFloat(), null)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            this.color = color
        }
        canvas.drawRect(2f, 2f, out.width - 3f, out.height - 3f, paint)
        return out
    }

    private fun textBox(text: String, color: Int): Bitmap {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = 28f
        }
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
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val box = Paint(paint).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        canvas.drawRoundRect(2f, 2f, w - 3f, h - 3f, 8f, 8f, box)
        var y = 12f - paint.ascent()
        lines.forEach { line ->
            canvas.drawText(line, 14f, y, paint)
            y += lineH
        }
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
