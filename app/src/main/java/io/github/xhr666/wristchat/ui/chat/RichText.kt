package io.github.xhr666.wristchat.ui.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ReplacementSpan
import android.util.LruCache
import io.github.xhr666.wristchat.data.ChemFig
import io.github.xhr666.wristchat.data.CircuitDiagram
import io.github.xhr666.wristchat.data.LatexBodies
import io.github.xhr666.wristchat.data.PgfPlot
import io.github.xhr666.wristchat.data.RichDoc
import io.github.xhr666.wristchat.data.TikzCd
import io.github.xhr666.wristchat.data.TikzSketch
import io.github.xhr666.wristchat.ui.FormulaInk
import io.github.xhr666.wristchat.ui.FormulaLayout
import io.noties.markwon.Markwon
import org.scilab.forge.jlatexmath.TeXFormula
import ru.noties.jlatexmath.JLatexMathAndroid
import ru.noties.jlatexmath.awt.AndroidGraphics2D
import ru.noties.jlatexmath.awt.Color as AwtColor
import ru.noties.jlatexmath.awt.Insets as AwtInsets

/**
 * 气泡富文本：Markwon 排 Markdown，JLatexMath / 原生 Canvas 把公式与多格式图表画成位图并缓存。
 * 不超出气泡宽度的公式以数学基线对齐的 ReplacementSpan 嵌在段落内与文字同行显示，超宽公式与图表单独成横向滚动块。
 */
object RichText {
    data class FormulaBitmap(val bitmap: Bitmap, val baselinePx: Int)

    private val formulaCache = LruCache<String, FormulaBitmap>(96)
    private val bitmaps = LruCache<String, Bitmap>(96)
    private val layouts = LruCache<String, Pair<List<RichDoc.RenderBlock>, String>>(96)
    private val paragraphs = LruCache<String, CharSequence>(128)
    @Volatile private var inited = false
    @Volatile private var sharedMarkwon: Markwon? = null

    private val g2PaintField: java.lang.reflect.Field? by lazy {
        runCatching {
            AndroidGraphics2D::class.java.getDeclaredField("paint").apply { isAccessible = true }
        }.getOrNull()
    }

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
        ensureInit(app)
    }

    private fun ensureInit(ctx: Context) {
        if (inited) return
        synchronized(this) {
            if (!inited) {
                runCatching {
                    JLatexMathAndroid.init(ctx.applicationContext)
                    inited = true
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
            formulaBitmap(ctx, body, color, textSizePx, inline = true)?.bitmap?.width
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
        val paintPx = FormulaInk.paintPx(textSizePx)
        return formulaCache.get(formulaKey(body, color, paintPx, inline = false))?.bitmap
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

    /** 渲染含行内公式占位符的 Markdown 段落。占位符会被替换为精确数学基线对齐的公式 Span。 */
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
        for (slot in paragraph.inlineFormulas) {
            var pos = sb.indexOf(slot.placeholder)
            while (pos >= 0) {
                val fb = formulaBitmap(ctx, slot.body, color, textSizePx, inline = true)
                if (fb != null) {
                    val drawable = BitmapDrawable(ctx.resources, fb.bitmap)
                    drawable.setBounds(0, 0, fb.bitmap.width, fb.bitmap.height)
                    sb.replace(pos, pos + slot.placeholder.length, "\uFFFC")
                    sb.setSpan(
                        BaselineAlignedFormulaSpan(drawable, fb.baselinePx),
                        pos,
                        pos + 1,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                    )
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

    /** 块级公式/化学式/TikZ/PGFPlots/CircuiTikZ/TikZ-cd 画成原尺寸位图并缓存。 */
    fun image(ctx: Context, body: String, color: Int, textSizePx: Float): Bitmap? =
        formulaBitmap(ctx, body, color, textSizePx, inline = false)?.bitmap

    private fun formulaKey(body: String, color: Int, paintPx: Float, inline: Boolean): String =
        "${if (inline) "in" else "blk"}#${body}#${color}#${paintPx.toInt()}"

    /** 统一渲染公式与内嵌图形，同时返回位图及用于行内混排对齐的数学基线像素位置。 */
    fun formulaBitmap(
        ctx: Context,
        body: String,
        color: Int,
        textSizePx: Float,
        inline: Boolean = false,
    ): FormulaBitmap? {
        val paintPx = FormulaInk.paintPx(textSizePx)
        val cacheKey = formulaKey(body, color, paintPx, inline)
        formulaCache.get(cacheKey)?.let { return it }
        val viewport = ctx.resources.displayMetrics.widthPixels.coerceAtLeast(320)
        val rendered: FormulaBitmap? = try {
            val diagBmp = ChemFig.parse(body)?.let { DiagramCanvas.renderChemFig(it, color) }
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
                            null
                        }
                    }
                }
            if (diagBmp != null) {
                FormulaBitmap(diagBmp, (diagBmp.height * 0.78f).toInt().coerceIn(1, diagBmp.height))
            } else {
                renderFormula(ctx, body, color, paintPx, inline) ?: run {
                    val inner = LatexBodies.unwrapBox(body)
                    val boxed = if (inner != null) renderFormula(ctx, inner, color, paintPx, inline) else null
                    if (boxed != null) {
                        val pad = FormulaInk.PAD
                        FormulaBitmap(frame(boxed.bitmap, color), boxed.baselinePx + pad)
                    } else {
                        null
                    }
                }
            }
        } catch (_: Throwable) {
            null
        }
        if (rendered != null) formulaCache.put(cacheKey, rendered)
        return rendered
    }

    private fun renderFormula(
        ctx: Context,
        latex: String,
        color: Int,
        paintPx: Float,
        inline: Boolean,
    ): FormulaBitmap? {
        if (latex.isBlank() || latex.length > 4096) return null
        ensureInit(ctx)
        for (tryBody in LatexBodies.attempts(latex)) {
            renderTeX(ctx, tryBody, color, paintPx, inline)?.let { return it }
        }
        return null
    }

    private fun renderTeX(
        ctx: Context,
        latex: String,
        color: Int,
        paintPx: Float,
        inline: Boolean,
    ): FormulaBitmap? {
        return try {
            val formula = TeXFormula(latex)
            val style = FormulaInk.texStyle(inline)
            val vPad = FormulaInk.VERTICAL_PAD
            val hPad = FormulaInk.HORIZONTAL_PAD
            val fg = AwtColor(color)
            val viewport = ctx.resources.displayMetrics.widthPixels.coerceAtLeast(1)

            val probe = formula.TeXIconBuilder()
                .setStyle(style)
                .setSize(paintPx)
                .setFGColor(fg)
                .setTrueValues(true)
                .build()
            probe.setInsets(AwtInsets(vPad, hPad, vPad, hPad), true)
            val pw = probe.iconWidth.coerceAtLeast(1)
            val ph = probe.iconHeight.coerceAtLeast(1)
            val ss = FormulaInk.supersampleScale(paintPx, pw, ph)

            if (ss > 1) {
                val hiSize = FormulaInk.renderSizePx(paintPx, ss)
                val vPadHi = vPad * ss
                val hPadHi = hPad * ss
                val hiIcon = formula.TeXIconBuilder()
                    .setStyle(style)
                    .setSize(hiSize)
                    .setFGColor(fg)
                    .setTrueValues(true)
                    .build()
                hiIcon.setInsets(AwtInsets(vPadHi, hPadHi, vPadHi, hPadHi), true)
                val hiW = hiIcon.iconWidth.coerceAtLeast(1)
                val hiH = hiIcon.iconHeight.coerceAtLeast(1)
                val logicalW = FormulaInk.downsampledDim(hiW, ss)
                val logicalH = FormulaInk.downsampledDim(hiH, ss)
                val layoutScale = FormulaLayout.scale(logicalW, viewport)
                val targetW = FormulaLayout.placedWidth(logicalW, viewport)
                val targetH = FormulaLayout.placedHeight(logicalH, layoutScale)

                val hiBmp = Bitmap.createBitmap(hiW, hiH, Bitmap.Config.ARGB_8888)
                try {
                    val g2 = createCrispGraphics2D(Canvas(hiBmp))
                    hiIcon.paintIcon(null, g2, 0, 0)
                    val outBmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                    val filterPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                    Canvas(outBmp).drawBitmap(hiBmp, Rect(0, 0, hiW, hiH), Rect(0, 0, targetW, targetH), filterPaint)
                    sharpenBitmapAlpha(outBmp)
                    val basePx = FormulaInk.baselinePx(hiIcon.box.height, hiSize, vPadHi, hiH, targetH)
                    FormulaBitmap(outBmp, basePx)
                } finally {
                    hiBmp.recycle()
                }
            } else {
                val layoutScale = FormulaLayout.scale(pw, viewport)
                val targetW = FormulaLayout.placedWidth(pw, viewport)
                val targetH = FormulaLayout.placedHeight(ph, layoutScale)
                val rawBmp = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
                val g2 = createCrispGraphics2D(Canvas(rawBmp))
                probe.paintIcon(null, g2, 0, 0)
                val outBmp = if (targetW == pw && targetH == ph) {
                    rawBmp
                } else {
                    try {
                        Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888).also { scaled ->
                            val filterPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                            Canvas(scaled).drawBitmap(rawBmp, Rect(0, 0, pw, ph), Rect(0, 0, targetW, targetH), filterPaint)
                        }
                    } finally {
                        rawBmp.recycle()
                    }
                }
                val basePx = FormulaInk.baselinePx(probe.box.height, paintPx, vPad, ph, targetH)
                FormulaBitmap(outBmp, basePx)
            }
        } catch (_: Throwable) {
            null
        }
    }

    /** 恢复 2x 双线性下采样后的笔画峰值不透明度，避免细笔画数字/字母与中括号上钩偏灰发虚。 */
    private fun sharpenBitmapAlpha(bmp: Bitmap) {
        val w = bmp.width
        val h = bmp.height
        if (w <= 0 || h <= 0) return
        val buf = IntArray(w * h)
        bmp.getPixels(buf, 0, w, 0, 0, w, h)
        FormulaInk.applyAlphaSharpen(buf)
        bmp.setPixels(buf, 0, w, 0, 0, w, h)
    }

    /** 关闭小字号 TrueType hinting 并启用亚像素与线性文本标志，避免中括号 0.04em 细横钩被吞线。 */
    private fun createCrispGraphics2D(canvas: Canvas): AndroidGraphics2D {
        val g2 = AndroidGraphics2D()
        runCatching {
            val p = g2PaintField?.get(g2) as? Paint
            if (p != null) {
                p.flags = p.flags or Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG
                p.hinting = Paint.HINTING_OFF
                p.isFilterBitmap = true
            }
        }
        g2.setCanvas(canvas)
        return g2
    }

    private fun frame(src: Bitmap, color: Int): Bitmap {
        val pad = FormulaInk.PAD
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
}

/** 按公式真实数学基线与同行文字基线对齐的 ReplacementSpan，替代会压低文字的 ImageSpan。 */
class BaselineAlignedFormulaSpan(
    private val drawable: Drawable,
    private val baselinePx: Int,
) : ReplacementSpan() {
    override fun getSize(
        paint: Paint,
        text: CharSequence?,
        start: Int,
        end: Int,
        fm: Paint.FontMetricsInt?,
    ): Int {
        val bounds = drawable.bounds
        if (fm != null) {
            val cur = paint.fontMetricsInt
            val m = FormulaInk.alignInlineMetrics(
                bitmapHeight = bounds.height().coerceAtLeast(1),
                baselinePx = baselinePx,
                fontAscent = cur.ascent,
                fontDescent = cur.descent,
                fontTop = cur.top,
                fontBottom = cur.bottom,
            )
            fm.ascent = m.ascent
            fm.descent = m.descent
            fm.top = m.top
            fm.bottom = m.bottom
        }
        return bounds.width()
    }

    override fun draw(
        canvas: Canvas,
        text: CharSequence?,
        start: Int,
        end: Int,
        x: Float,
        top: Int,
        y: Int,
        bottom: Int,
        paint: Paint,
    ) {
        canvas.save()
        val offset = FormulaInk.inlineDrawOffsetY(
            bitmapHeight = drawable.bounds.height().coerceAtLeast(1),
            baselinePx = baselinePx,
        )
        canvas.translate(x, (y + offset).toFloat())
        drawable.draw(canvas)
        canvas.restore()
    }
}
