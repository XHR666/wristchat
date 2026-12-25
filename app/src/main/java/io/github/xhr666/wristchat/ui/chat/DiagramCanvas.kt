package io.github.xhr666.wristchat.ui.chat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.graphics.PathParser
import io.github.xhr666.wristchat.data.ChemFig
import io.github.xhr666.wristchat.data.CircuitDiagram
import io.github.xhr666.wristchat.data.GraphDiagram
import io.github.xhr666.wristchat.data.PgfPlot
import io.github.xhr666.wristchat.data.PythonPlot
import io.github.xhr666.wristchat.data.RichDoc
import io.github.xhr666.wristchat.data.SvgGraph
import io.github.xhr666.wristchat.data.TikzCd
import io.github.xhr666.wristchat.data.TikzSketch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * 纯原生 Android Canvas 离线矢量图表渲染器（本地矢量绘制、安全限幅防 OOM）：
 * 覆盖 PGFPlots、TikZ、ChemFig、TikZ-cd、CircuiTikZ、SVG、Mermaid、Graphviz DOT 与 Python 静态绘图预览。
 */
object DiagramCanvas {
    private const val MAX_W = 720
    private const val MAX_H = 560

    private val seriesPalette = intArrayOf(
        0xFF4D9FFF.toInt(),
        0xFF2ECC71.toInt(),
        0xFFF39C12.toInt(),
        0xFFE74C3C.toInt(),
        0xFFAB47BC.toInt(),
        0xFF26C6DA.toInt(),
    )

    private fun safeBitmap(w: Int, h: Int): Bitmap =
        Bitmap.createBitmap(w.coerceIn(48, MAX_W), h.coerceIn(48, MAX_H), Bitmap.Config.ARGB_8888)

    private fun isLightInk(color: Int): Boolean {
        val r = (color shr 16) and 0xFF
        val g = (color shr 8) and 0xFF
        val b = color and 0xFF
        return (r * 299 + g * 587 + b * 114) / 1000 > 128
    }

    private fun namedColor(name: String?, fallback: Int): Int {
        if (name.isNullOrBlank()) return fallback
        return SvgGraph.parseColor(name) ?: fallback
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        (alpha.coerceIn(0, 255) shl 24) or (color and 0x00FFFFFF)

    private fun drawArrowHead(canvas: Canvas, tipX: Float, tipY: Float, angleRad: Double, size: Float, paint: Paint) {
        val fill = Paint(paint).apply {
            style = Paint.Style.FILL
            pathEffect = null
        }
        val a1 = angleRad + PI * 0.82
        val a2 = angleRad - PI * 0.82
        val p = Path().apply {
            moveTo(tipX, tipY)
            lineTo(tipX + (cos(a1) * size).toFloat(), tipY + (sin(a1) * size).toFloat())
            lineTo(tipX + (cos(a2) * size).toFloat(), tipY + (sin(a2) * size).toFloat())
            close()
        }
        canvas.drawPath(p, fill)
    }

    /** 统一渲染 RichDoc.Diagram 节点。失败返回 null 交由调用方回退展示源码。 */
    fun renderDiagram(kind: RichDoc.DiagramKind, source: String, color: Int, viewportPx: Int): Bitmap? = try {
        when (kind) {
            RichDoc.DiagramKind.TIKZ_CD -> TikzCd.parse(source)?.let { renderTikzCd(it, color) }
            RichDoc.DiagramKind.CIRCUIT -> CircuitDiagram.parse(source)?.let { renderCircuit(it, color) }
            RichDoc.DiagramKind.SVG -> SvgGraph.parse(source)?.let { renderSvg(it, color, viewportPx) }
            RichDoc.DiagramKind.MERMAID -> GraphDiagram.parseMermaid(source)?.let { renderGraph(it, color) }
            RichDoc.DiagramKind.DOT -> GraphDiagram.parseDot(source)?.let { renderGraph(it, color) }
            RichDoc.DiagramKind.PYTHON_PLOT -> PythonPlot.parse(source)?.let { preview ->
                when (preview) {
                    is PythonPlot.Preview.Chart -> renderChart(preview.chart, color, viewportPx)
                    is PythonPlot.Preview.Pie -> renderPie(preview.title, preview.slices, color)
                }
            }
        }
    } catch (_: Throwable) {
        null
    }

    /** 1. 多系列 PGFPlots / Python 折线、柱状、散点图 */
    fun renderChart(chart: PgfPlot.Chart, color: Int, viewportPx: Int): Bitmap? {
        val allPts = chart.series.flatMap { it.points }
        if (allPts.isEmpty()) return null
        val baseW = io.github.xhr666.wristchat.ui.FormulaLayout.plotWidth(viewportPx.coerceAtLeast(320))
        val w = baseW.coerceIn(260, MAX_W)
        val hasTitle = chart.title.isNotBlank()
        val hasLegend = chart.series.any { it.legend.isNotBlank() }
        val h = ((w * 0.72f).toInt() + (if (hasTitle) 26 else 0) + (if (hasLegend) 24 else 0)).coerceIn(180, MAX_H)
        val bmp = safeBitmap(w, h)
        val canvas = Canvas(bmp)

        val padL = if (chart.ylabel.isEmpty()) 36f else 48f
        val padR = 18f
        val padT = 18f + (if (hasTitle) 24f else 0f) + (if (hasLegend) 22f else 0f)
        val padB = if (chart.xlabel.isEmpty() && chart.xLabels.isEmpty()) 28f else 44f
        val plotW = (w - padL - padR).coerceAtLeast(40f)
        val plotH = (h - padT - padB).coerceAtLeast(40f)

        val xs = allPts.map { it.first }
        val ys = allPts.map { it.second }
        val hasBar = chart.series.any { it.style == PgfPlot.PlotStyle.BAR }
        var minX = xs.min()
        var maxX = xs.max()
        if (hasBar) {
            minX -= 0.6f
            maxX += 0.6f
        }
        val minY = if (hasBar) minOf(0f, ys.min()) else ys.min()
        val maxY = ys.max().let { if (it <= minY) minY + 1f else it }
        val dx = (maxX - minX).let { if (it < 1e-4f) 1f else it }
        val dy = (maxY - minY).let { if (it < 1e-4f) 1f else it }
        fun mx(x: Float) = padL + (x - minX) / dx * plotW
        fun my(y: Float) = h - padB - (y - minY) / dy * plotH

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = 15f
        }
        // 标题
        if (hasTitle) {
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.isFakeBoldText = true
            textPaint.textSize = 17f
            canvas.drawText(chart.title, w / 2f, 20f, textPaint)
            textPaint.isFakeBoldText = false
            textPaint.textSize = 14f
        }
        // 图例
        if (hasLegend) {
            val legY = if (hasTitle) 42f else 20f
            var lx = padL
            textPaint.textAlign = Paint.Align.LEFT
            textPaint.textSize = 13f
            chart.series.forEachIndexed { idx, s ->
                if (s.legend.isBlank()) return@forEachIndexed
                val sc = namedColor(s.color, if (idx == 0 && chart.series.size == 1) color else seriesPalette[idx % seriesPalette.size])
                val sw = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = sc; strokeWidth = 4f }
                canvas.drawLine(lx, legY - 4f, lx + 14f, legY - 4f, sw)
                canvas.drawText(s.legend, lx + 18f, legY, textPaint)
                lx += 28f + textPaint.measureText(s.legend)
            }
        }

        // 网格与坐标框
        val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = withAlpha(color, 180)
            strokeWidth = 2f
            style = Paint.Style.STROKE
        }
        if (chart.grid) {
            val gridPaint = Paint(axisPaint).apply {
                this.color = withAlpha(color, 65)
                strokeWidth = 1.2f
                pathEffect = DashPathEffect(floatArrayOf(5f, 5f), 0f)
            }
            for (k in 1..3) {
                val gx = padL + plotW * k / 4f
                val gy = padT + plotH * k / 4f
                canvas.drawLine(gx, padT, gx, h - padB, gridPaint)
                canvas.drawLine(padL, gy, w - padR, gy, gridPaint)
            }
        }
        canvas.drawRect(padL, padT, w - padR, h - padB, axisPaint)
        if (minY < 0f && maxY > 0f) canvas.drawLine(padL, my(0f), w - padR, my(0f), axisPaint)
        if (minX < 0f && maxX > 0f) canvas.drawLine(mx(0f), padT, mx(0f), h - padB, axisPaint)

        // Y 轴极值刻度
        val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = withAlpha(color, 180)
            textSize = 11f
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText(shortNum(maxY), padL - 4f, padT + 10f, tickPaint)
        canvas.drawText(shortNum(minY), padL - 4f, h - padB, tickPaint)

        // 绘制各数据系列
        val barSeriesCount = chart.series.count { it.style == PgfPlot.PlotStyle.BAR }.coerceAtLeast(1)
        var barIdx = 0
        chart.series.forEachIndexed { idx, s ->
            val sc = namedColor(s.color, if (idx == 0 && chart.series.size == 1) color else seriesPalette[idx % seriesPalette.size])
            val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = sc
                strokeWidth = 3f
                style = Paint.Style.STROKE
            }
            when (s.style) {
                PgfPlot.PlotStyle.BAR -> {
                    val slotW = (plotW / (s.points.size.coerceAtLeast(1) * 1.4f)).coerceIn(8f, 36f)
                    val eachW = (slotW / barSeriesCount).coerceAtLeast(6f)
                    val offset = (barIdx - (barSeriesCount - 1) / 2f) * (eachW + 2f)
                    barIdx++
                    val fillP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        this.color = withAlpha(sc, 210)
                        style = Paint.Style.FILL
                    }
                    val zeroY = my(0f).coerceIn(padT, h - padB)
                    s.points.forEach { (px, py) ->
                        val cx = mx(px) + offset
                        val topY = minOf(my(py), zeroY)
                        val botY = maxOf(my(py), zeroY)
                        canvas.drawRoundRect(cx - eachW / 2f, topY, cx + eachW / 2f, botY, 3f, 3f, fillP)
                    }
                }
                PgfPlot.PlotStyle.SCATTER -> {
                    val dotP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        this.color = sc
                        style = Paint.Style.FILL
                    }
                    s.points.forEach { (px, py) -> canvas.drawCircle(mx(px), my(py), 4.5f, dotP) }
                }
                PgfPlot.PlotStyle.LINE -> {
                    if (s.points.size >= 2) {
                        val path = Path()
                        if (s.smooth && s.points.size >= 3) {
                            path.moveTo(mx(s.points[0].first), my(s.points[0].second))
                            for (i in 1 until s.points.size - 1) {
                                val x1 = mx(s.points[i].first)
                                val y1 = my(s.points[i].second)
                                val x2 = mx(s.points[i + 1].first)
                                val y2 = my(s.points[i + 1].second)
                                path.quadTo(x1, y1, (x1 + x2) / 2f, (y1 + y2) / 2f)
                            }
                            path.lineTo(mx(s.points.last().first), my(s.points.last().second))
                        } else {
                            s.points.forEachIndexed { i, p ->
                                if (i == 0) path.moveTo(mx(p.first), my(p.second)) else path.lineTo(mx(p.first), my(p.second))
                            }
                        }
                        canvas.drawPath(path, sp)
                    }
                }
            }
        }

        // X 轴分类标签或轴名
        textPaint.textSize = 13f
        textPaint.textAlign = Paint.Align.CENTER
        if (chart.xLabels.isNotEmpty()) {
            chart.xLabels.forEachIndexed { i, lbl ->
                val xPos = chart.series.firstOrNull()?.points?.getOrNull(i)?.first ?: i.toFloat()
                canvas.drawText(lbl.take(8), mx(xPos), h - padB + 15f, textPaint)
            }
        }
        if (chart.xlabel.isNotEmpty()) {
            canvas.drawText(chart.xlabel, padL + plotW / 2f, h - 6f, textPaint)
        }
        if (chart.ylabel.isNotEmpty()) {
            textPaint.textAlign = Paint.Align.LEFT
            canvas.drawText(chart.ylabel, 4f, padT - 4f, textPaint)
        }
        return bmp
    }

    /** 2. 升级版 TikZ 矢量草图（箭头、虚线、填充、椭圆、圆弧、贝塞尔） */
    fun renderTikz(ops: List<TikzSketch.Op>, color: Int): Bitmap {
        val pts = ArrayList<Pair<Float, Float>>()
        ops.forEach { op ->
            when (op) {
                is TikzSketch.Op.Poly -> pts.addAll(op.pts)
                is TikzSketch.Op.Curve -> pts.addAll(op.pts)
                is TikzSketch.Op.Circle -> {
                    pts += (op.c.first - op.r) to (op.c.second - op.r)
                    pts += (op.c.first + op.r) to (op.c.second + op.r)
                }
                is TikzSketch.Op.Ellipse -> {
                    pts += (op.c.first - op.rx) to (op.c.second - op.ry)
                    pts += (op.c.first + op.rx) to (op.c.second + op.ry)
                }
                is TikzSketch.Op.Arc -> {
                    pts += (op.c.first - op.rx) to (op.c.second - op.ry)
                    pts += (op.c.first + op.rx) to (op.c.second + op.ry)
                }
                is TikzSketch.Op.Cubic -> {
                    pts += op.p0; pts += op.c1; pts += op.c2; pts += op.p1
                }
                is TikzSketch.Op.Label -> pts += op.at
            }
        }
        val w = io.github.xhr666.wristchat.ui.FormulaLayout.plotWidth(400).coerceIn(240, MAX_W)
        val h = 260
        val padTop = if (ops.any { it is TikzSketch.Op.Label }) 48f else 24f
        val bmp = safeBitmap(w, h)
        val canvas = Canvas(bmp)
        val padX = 28f
        val padB = 24f
        val xs = pts.map { it.first }
        val ys = pts.map { it.second }
        val minX = xs.minOrNull() ?: 0f
        val maxX = xs.maxOrNull() ?: 1f
        val minY = ys.minOrNull() ?: 0f
        val maxY = ys.maxOrNull() ?: 1f
        val dx = (maxX - minX).let { if (it < 1e-3f) 1f else it }
        val dy = (maxY - minY).let { if (it < 1e-3f) 1f else it }
        val scale = min((w - 2 * padX) / dx, (h - padTop - padB) / dy)
        val ox = padX + ((w - 2 * padX) - dx * scale) / 2f
        val oy = padTop + ((h - padTop - padB) - dy * scale) / 2f
        fun mapX(x: Float) = ox + (x - minX) * scale
        fun mapY(y: Float) = oy + (maxY - y) * scale

        fun makePaint(dashed: Boolean, fill: Boolean, col: String?): Paint {
            val c = namedColor(col, color)
            return Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = if (fill) withAlpha(c, 80) else c
                strokeWidth = 3f
                style = if (fill) Paint.Style.FILL else Paint.Style.STROKE
                if (dashed && !fill) pathEffect = DashPathEffect(floatArrayOf(8f, 6f), 0f)
            }
        }

        ops.forEach { op ->
            when (op) {
                is TikzSketch.Op.Poly -> {
                    val path = Path()
                    op.pts.forEachIndexed { i, p ->
                        if (i == 0) path.moveTo(mapX(p.first), mapY(p.second)) else path.lineTo(mapX(p.first), mapY(p.second))
                    }
                    if (op.closed) path.close()
                    if (op.fill) canvas.drawPath(path, makePaint(false, true, op.strokeColor))
                    val stroke = makePaint(op.dashed, false, op.strokeColor)
                    canvas.drawPath(path, stroke)
                    if (op.pts.size >= 2) {
                        if (op.arrowEnd) {
                            val a = op.pts[op.pts.size - 2]; val b = op.pts.last()
                            drawArrowHead(canvas, mapX(b.first), mapY(b.second),
                                atan2((mapY(b.second) - mapY(a.second)).toDouble(), (mapX(b.first) - mapX(a.first)).toDouble()), 11f, stroke)
                        }
                        if (op.arrowStart) {
                            val a = op.pts[1]; val b = op.pts[0]
                            drawArrowHead(canvas, mapX(b.first), mapY(b.second),
                                atan2((mapY(b.second) - mapY(a.second)).toDouble(), (mapX(b.first) - mapX(a.first)).toDouble()), 11f, stroke)
                        }
                    }
                }
                is TikzSketch.Op.Curve -> {
                    val path = Path()
                    op.pts.forEachIndexed { i, p ->
                        if (i == 0) path.moveTo(mapX(p.first), mapY(p.second)) else path.lineTo(mapX(p.first), mapY(p.second))
                    }
                    canvas.drawPath(path, makePaint(false, false, null))
                }
                is TikzSketch.Op.Circle -> {
                    val cx = mapX(op.c.first); val cy = mapY(op.c.second); val r = abs(op.r * scale)
                    if (op.fill) canvas.drawCircle(cx, cy, r, makePaint(false, true, op.strokeColor))
                    canvas.drawCircle(cx, cy, r, makePaint(op.dashed, false, op.strokeColor))
                }
                is TikzSketch.Op.Ellipse -> {
                    val cx = mapX(op.c.first); val cy = mapY(op.c.second)
                    val rx = abs(op.rx * scale); val ry = abs(op.ry * scale)
                    val rect = RectF(cx - rx, cy - ry, cx + rx, cy + ry)
                    if (op.fill) canvas.drawOval(rect, makePaint(false, true, op.strokeColor))
                    canvas.drawOval(rect, makePaint(op.dashed, false, op.strokeColor))
                }
                is TikzSketch.Op.Arc -> {
                    val cx = mapX(op.c.first); val cy = mapY(op.c.second)
                    val rx = abs(op.rx * scale); val ry = abs(op.ry * scale)
                    val rect = RectF(cx - rx, cy - ry, cx + rx, cy + ry)
                    // 屏幕 y 轴向下，数学角度取负
                    canvas.drawArc(rect, -op.startDeg, -(op.endDeg - op.startDeg), false, makePaint(op.dashed, false, op.strokeColor))
                }
                is TikzSketch.Op.Cubic -> {
                    val path = Path().apply {
                        moveTo(mapX(op.p0.first), mapY(op.p0.second))
                        cubicTo(
                            mapX(op.c1.first), mapY(op.c1.second),
                            mapX(op.c2.first), mapY(op.c2.second),
                            mapX(op.p1.first), mapY(op.p1.second),
                        )
                    }
                    val stroke = makePaint(op.dashed, false, op.strokeColor)
                    canvas.drawPath(path, stroke)
                    if (op.arrowEnd) {
                        drawArrowHead(canvas, mapX(op.p1.first), mapY(op.p1.second),
                            atan2((mapY(op.p1.second) - mapY(op.c2.second)).toDouble(), (mapX(op.p1.first) - mapX(op.c2.first)).toDouble()), 11f, stroke)
                    }
                }
                is TikzSketch.Op.Label -> {
                    val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        this.color = color
                        textSize = 22f
                        textAlign = Paint.Align.CENTER
                    }
                    canvas.drawText(op.text, mapX(op.at.first), mapY(op.at.second) - 10f, tp)
                }
            }
        }
        return bmp
    }

    /** 3. 升级版 ChemFig（支持芳香环内接圆、立体楔形键） */
    fun renderChemFig(fig: ChemFig.Fig, color: Int): Bitmap {
        val (rawW, rawH) = ChemFig.canvas(fig)
        val w = rawW.coerceIn(88, MAX_W)
        val h = rawH.coerceIn(64, MAX_H)
        val bmp = safeBitmap(w, h)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            strokeWidth = 3f
            style = Paint.Style.STROKE
        }
        val xs = fig.atoms.map { it.x }
        val ys = fig.atoms.map { it.y }
        val minX = xs.minOrNull() ?: 0f
        val maxX = xs.maxOrNull() ?: 1f
        val minY = ys.minOrNull() ?: 0f
        val maxY = ys.maxOrNull() ?: 1f
        val pad = 34f
        val dx = maxX - minX
        val dy = maxY - minY
        val scale = when {
            dx < 1e-3f && dy < 1e-3f -> 60f
            dx < 1e-3f -> (h - 2 * pad) / dy
            dy < 1e-3f -> (w - 2 * pad) / dx
            else -> min((w - 2 * pad) / dx, (h - 2 * pad) / dy)
        }
        val ox = (w - dx * scale) / 2f
        val oy = (h - dy * scale) / 2f
        fun mapX(x: Float) = ox + (x - minX) * scale
        fun mapY(y: Float) = oy + (maxY - y) * scale

        // 芳香环内接圆
        fig.rings.filter { it.aromatic }.forEach { ring ->
            val rPx = ring.radius * scale * 0.62f
            canvas.drawCircle(mapX(ring.cx), mapY(ring.cy), rPx, paint)
        }

        // 化学键
        fig.bonds.forEach { b ->
            val a = fig.atoms[b.a]
            val c = fig.atoms[b.b]
            val x1 = mapX(a.x); val y1 = mapY(a.y)
            val x2 = mapX(c.x); val y2 = mapY(c.y)
            val ux = x2 - x1; val uy = y2 - y1
            val len = hypot(ux.toDouble(), uy.toDouble()).toFloat().coerceAtLeast(1f)
            val insetA = if (a.text.isBlank()) 0f else 15f
            val insetB = if (c.text.isBlank()) 0f else 15f
            val sx = x1 + ux / len * insetA
            val sy = y1 + uy / len * insetA
            val ex = x2 - ux / len * insetB
            val ey = y2 - uy / len * insetB
            val nx = -(ey - sy) / hypot((ex - sx).toDouble(), (ey - sy).toDouble()).toFloat().coerceAtLeast(1f)
            val ny = (ex - sx) / hypot((ex - sx).toDouble(), (ey - sy).toDouble()).toFloat().coerceAtLeast(1f)

            when (b.order) {
                4 -> { // 实楔形键
                    val wedge = Path().apply {
                        moveTo(sx, sy)
                        lineTo(ex + nx * 5f, ey + ny * 5f)
                        lineTo(ex - nx * 5f, ey - ny * 5f)
                        close()
                    }
                    canvas.drawPath(wedge, Paint(paint).apply { style = Paint.Style.FILL })
                }
                5 -> { // 虚楔形键
                    for (k in 1..5) {
                        val t = k / 5f
                        val mx = sx + (ex - sx) * t
                        val my = sy + (ey - sy) * t
                        val hw = 5f * t
                        canvas.drawLine(mx - nx * hw, my - ny * hw, mx + nx * hw, my + ny * hw, paint)
                    }
                }
                else -> {
                    val offsets = when (b.order) {
                        3 -> listOf(-3.5f, 0f, 3.5f)
                        2 -> listOf(-2.4f, 2.4f)
                        else -> listOf(0f)
                    }
                    offsets.forEach { k ->
                        canvas.drawLine(sx + nx * k, sy + ny * k, ex + nx * k, ey + ny * k, paint)
                    }
                }
            }
        }

        // 原子文本（含上下标）
        fig.atoms.forEach { a ->
            if (a.text.isNotBlank()) {
                drawChemPieces(canvas, ChemFig.pieces(a.text), mapX(a.x), mapY(a.y), color)
            }
        }
        return bmp
    }

    private fun drawChemPieces(canvas: Canvas, parts: List<ChemFig.Piece>, cx: Float, cy: Float, color: Int) {
        if (parts.isEmpty()) return
        val base = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; textSize = 21f; textAlign = Paint.Align.LEFT }
        val sub = Paint(base).apply { textSize = 14f }
        var width = 0f
        parts.forEach { width += if (it.script == 0) base.measureText(it.text) else sub.measureText(it.text) }
        var x = cx - width / 2f
        val mid = (base.ascent() + base.descent()) / 2f
        parts.forEach { p ->
            val pt = if (p.script == 0) base else sub
            val y = when (p.script) {
                -1 -> cy - mid + 7f
                1 -> cy - mid - 7f
                else -> cy - mid
            }
            canvas.drawText(p.text, x, y, pt)
            x += pt.measureText(p.text)
        }
    }

    /** 4. TikZ-cd 交换图 */
    fun renderTikzCd(diag: TikzCd.Diagram, color: Int): Bitmap {
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = 22f
            textAlign = Paint.Align.CENTER
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = withAlpha(color, 220)
            textSize = 16f
            textAlign = Paint.Align.CENTER
        }
        val maxCellW = diag.cells.maxOfOrNull { textPaint.measureText(it.text) } ?: 32f
        val colStep = (maxCellW + 78f).coerceIn(96f, 165f)
        val rowStep = 86f
        val padX = (maxCellW / 2f + 26f).coerceAtLeast(40f)
        val padY = 38f
        val w = ((diag.cols - 1).coerceAtLeast(0) * colStep + padX * 2).toInt().coerceIn(140, MAX_W)
        val h = ((diag.rows - 1).coerceAtLeast(0) * rowStep + padY * 2).toInt().coerceIn(110, MAX_H)
        val bmp = safeBitmap(w, h)
        val canvas = Canvas(bmp)

        fun cx(col: Int) = padX + col * colStep
        fun cy(row: Int) = padY + row * rowStep

        // 先画节点文本
        val midOffset = (textPaint.ascent() + textPaint.descent()) / 2f
        diag.cells.forEach { cell ->
            canvas.drawText(cell.text, cx(cell.col), cy(cell.row) - midOffset, textPaint)
        }

        // 画箭头与标注
        diag.arrows.forEach { ar ->
            val x1 = cx(ar.fromCol); val y1 = cy(ar.fromRow)
            val x2 = cx(ar.toCol); val y2 = cy(ar.toRow)
            val dx = x2 - x1; val dy = y2 - y1
            val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(1f)
            val ux = dx / dist; val uy = dy / dist
            val margin = 22f
            val sx = x1 + ux * margin; val sy = y1 + uy * margin
            val ex = x2 - ux * margin; val ey = y2 - uy * margin
            val nx = -uy; val ny = ux

            val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                strokeWidth = 2.4f
                style = Paint.Style.STROKE
                if (ar.dashed) pathEffect = DashPathEffect(floatArrayOf(7f, 5f), 0f)
            }

            if (ar.bend != 0) {
                val bendDist = 22f * ar.bend
                val ctrlX = (sx + ex) / 2f + nx * bendDist
                val ctrlY = (sy + ey) / 2f + ny * bendDist
                val path = Path().apply { moveTo(sx, sy); quadTo(ctrlX, ctrlY, ex, ey) }
                canvas.drawPath(path, stroke)
                if (!ar.noHead) {
                    val ang = atan2((ey - ctrlY).toDouble(), (ex - ctrlX).toDouble())
                    drawArrowHead(canvas, ex, ey, ang, 10f, stroke)
                }
                if (ar.label.isNotEmpty()) {
                    val side = if (ar.swapSide) -1f else 1f
                    canvas.drawText(ar.label, (sx + ex) / 2f + nx * (bendDist * 0.6f + 16f * side), (sy + ey) / 2f + ny * (bendDist * 0.6f + 16f * side), labelPaint)
                }
            } else {
                if (ar.doubleLine) {
                    canvas.drawLine(sx + nx * 2.5f, sy + ny * 2.5f, ex + nx * 2.5f, ey + ny * 2.5f, stroke)
                    canvas.drawLine(sx - nx * 2.5f, sy - ny * 2.5f, ex - nx * 2.5f, ey - ny * 2.5f, stroke)
                } else {
                    canvas.drawLine(sx, sy, ex, ey, stroke)
                }
                if (!ar.noHead) {
                    val ang = atan2(dy.toDouble(), dx.toDouble())
                    drawArrowHead(canvas, ex, ey, ang, 10f, stroke)
                    if (ar.twoHeads) {
                        drawArrowHead(canvas, ex - ux * 7f, ey - uy * 7f, ang, 10f, stroke)
                    }
                }
                if (ar.label.isNotEmpty()) {
                    val side = if (ar.swapSide) -1f else 1f
                    val lx = (sx + ex) / 2f + nx * 16f * side
                    val ly = (sy + ey) / 2f + ny * 16f * side - (labelPaint.ascent() + labelPaint.descent()) / 2f
                    canvas.drawText(ar.label, lx, ly, labelPaint)
                }
            }
        }
        return bmp
    }

    /** 5. CircuiTikZ 原理图 */
    fun renderCircuit(cir: CircuitDiagram.Circuit, color: Int): Bitmap {
        val pts = ArrayList<Pair<Float, Float>>()
        cir.elements.forEach { pts += it.a; pts += it.b }
        pts.addAll(cir.grounds)
        cir.labels.forEach { pts += it.first }
        val xs = pts.map { it.first }
        val ys = pts.map { it.second }
        val minX = xs.minOrNull() ?: 0f
        val maxX = xs.maxOrNull() ?: 2f
        val minY = ys.minOrNull() ?: 0f
        val maxY = ys.maxOrNull() ?: 2f
        val dx = (maxX - minX).coerceAtLeast(1f)
        val dy = (maxY - minY).coerceAtLeast(1f)
        val unit = 82f
        val pad = 42f
        val w = (dx * unit + pad * 2).toInt().coerceIn(200, MAX_W)
        val h = (dy * unit + pad * 2).toInt().coerceIn(160, MAX_H)
        val scale = min((w - 2 * pad) / dx, (h - 2 * pad) / dy)
        val ox = (w - dx * scale) / 2f
        val oy = (h - dy * scale) / 2f
        fun mx(x: Float) = ox + (x - minX) * scale
        fun my(y: Float) = oy + (maxY - y) * scale

        val bmp = safeBitmap(w, h)
        val canvas = Canvas(bmp)
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            strokeWidth = 2.6f
            style = Paint.Style.STROKE
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.FILL
        }
        val lblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = 15f
            textAlign = Paint.Align.CENTER
        }

        cir.elements.forEach { el ->
            val x1 = mx(el.a.first); val y1 = my(el.a.second)
            val x2 = mx(el.b.first); val y2 = my(el.b.second)
            val segLen = hypot((x2 - x1).toDouble(), (y2 - y1).toDouble()).toFloat().coerceAtLeast(1f)
            val ux = (x2 - x1) / segLen; val uy = (y2 - y1) / segLen
            val nx = -uy; val ny = ux
            val midX = (x1 + x2) / 2f; val midY = (y1 + y2) / 2f

            if (el.kind == CircuitDiagram.Kind.WIRE) {
                canvas.drawLine(x1, y1, x2, y2, stroke)
            } else {
                val halfBody = (segLen * 0.28f).coerceIn(14f, 28f)
                val bx1 = midX - ux * halfBody; val by1 = midY - uy * halfBody
                val bx2 = midX + ux * halfBody; val by2 = midY + uy * halfBody
                canvas.drawLine(x1, y1, bx1, by1, stroke)
                canvas.drawLine(bx2, by2, x2, y2, stroke)

                when (el.kind) {
                    CircuitDiagram.Kind.RESISTOR -> {
                        val p = Path().apply {
                            moveTo(bx1, by1)
                            val zig = 6
                            for (k in 1..zig) {
                                val t = (k - 0.5f) / zig
                                val side = if (k % 2 == 1) 8f else -8f
                                lineTo(bx1 + (bx2 - bx1) * t + nx * side, by1 + (by2 - by1) * t + ny * side)
                            }
                            lineTo(bx2, by2)
                        }
                        canvas.drawPath(p, stroke)
                    }
                    CircuitDiagram.Kind.CAPACITOR -> {
                        val gap = 4.5f
                        val p1x = midX - ux * gap; val p1y = midY - uy * gap
                        val p2x = midX + ux * gap; val p2y = midY + uy * gap
                        canvas.drawLine(bx1, by1, p1x, p1y, stroke)
                        canvas.drawLine(p2x, p2y, bx2, by2, stroke)
                        canvas.drawLine(p1x - nx * 12f, p1y - ny * 12f, p1x + nx * 12f, p1y + ny * 12f, stroke)
                        canvas.drawLine(p2x - nx * 12f, p2y - ny * 12f, p2x + nx * 12f, p2y + ny * 12f, stroke)
                    }
                    CircuitDiagram.Kind.INDUCTOR -> {
                        val coils = 4
                        val step = (halfBody * 2f) / coils
                        for (k in 0 until coils) {
                            val cx = bx1 + ux * (step * (k + 0.5f))
                            val cy = by1 + uy * (step * (k + 0.5f))
                            val r = step * 0.52f
                            val ang = Math.toDegrees(atan2(uy.toDouble(), ux.toDouble())).toFloat()
                            canvas.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), ang + 180f, 180f, false, stroke)
                        }
                    }
                    CircuitDiagram.Kind.V_SOURCE, CircuitDiagram.Kind.I_SOURCE,
                    CircuitDiagram.Kind.AMMETER, CircuitDiagram.Kind.VOLTMETER, CircuitDiagram.Kind.LAMP -> {
                        val r = halfBody.coerceIn(13f, 20f)
                        canvas.drawCircle(midX, midY, r, stroke)
                        when (el.kind) {
                            CircuitDiagram.Kind.V_SOURCE -> {
                                val sym = Paint(lblPaint).apply { textSize = 14f; isFakeBoldText = true }
                                canvas.drawText("+", midX + ux * (r * 0.42f), midY + uy * (r * 0.42f) + 5f, sym)
                                canvas.drawText("−", midX - ux * (r * 0.42f), midY - uy * (r * 0.42f) + 5f, sym)
                            }
                            CircuitDiagram.Kind.I_SOURCE -> {
                                val ax1 = midX - ux * (r * 0.5f); val ay1 = midY - uy * (r * 0.5f)
                                val ax2 = midX + ux * (r * 0.5f); val ay2 = midY + uy * (r * 0.5f)
                                canvas.drawLine(ax1, ay1, ax2, ay2, stroke)
                                drawArrowHead(canvas, ax2, ay2, atan2(uy.toDouble(), ux.toDouble()), 8f, stroke)
                            }
                            CircuitDiagram.Kind.AMMETER -> canvas.drawText("A", midX, midY + 5f, lblPaint)
                            CircuitDiagram.Kind.VOLTMETER -> canvas.drawText("V", midX, midY + 5f, lblPaint)
                            CircuitDiagram.Kind.LAMP -> {
                                val d = r * 0.68f
                                canvas.drawLine(midX - d, midY - d, midX + d, midY + d, stroke)
                                canvas.drawLine(midX - d, midY + d, midX + d, midY - d, stroke)
                            }
                            else -> Unit
                        }
                    }
                    CircuitDiagram.Kind.DIODE, CircuitDiagram.Kind.LED -> {
                        val tri = Path().apply {
                            moveTo(bx2, by2)
                            lineTo(bx1 + nx * 9f, by1 + ny * 9f)
                            lineTo(bx1 - nx * 9f, by1 - ny * 9f)
                            close()
                        }
                        canvas.drawPath(tri, stroke)
                        canvas.drawLine(bx2 - nx * 9f, by2 - ny * 9f, bx2 + nx * 9f, by2 + ny * 9f, stroke)
                        if (el.kind == CircuitDiagram.Kind.LED) {
                            val lx = midX + nx * 13f; val ly = midY + ny * 13f
                            canvas.drawLine(lx, ly, lx + nx * 7f + ux * 5f, ly + ny * 7f + uy * 5f, stroke)
                        }
                    }
                    CircuitDiagram.Kind.SWITCH -> {
                        canvas.drawCircle(bx1, by1, 3.5f, fill)
                        canvas.drawCircle(bx2, by2, 3.5f, fill)
                        canvas.drawLine(bx1, by1, bx2 + nx * 11f, by2 + ny * 11f, stroke)
                    }
                    CircuitDiagram.Kind.WIRE -> Unit
                }
            }

            if (el.dotStart) canvas.drawCircle(x1, y1, 4f, fill)
            if (el.dotEnd) canvas.drawCircle(x2, y2, 4f, fill)
            if (el.openStart) canvas.drawCircle(x1, y1, 4f, stroke)
            if (el.openEnd) canvas.drawCircle(x2, y2, 4f, stroke)

            if (el.label.isNotEmpty()) {
                val off = if (el.kind == CircuitDiagram.Kind.V_SOURCE || el.kind == CircuitDiagram.Kind.AMMETER || el.kind == CircuitDiagram.Kind.VOLTMETER) 28f else 20f
                val lx = midX + nx * off
                val ly = midY + ny * off + 5f
                canvas.drawText(el.label, lx, ly, lblPaint)
            }
        }

        // 接地符号
        cir.grounds.forEach { g ->
            val gx = mx(g.first); val gy = my(g.second)
            canvas.drawLine(gx, gy, gx, gy + 12f, stroke)
            canvas.drawLine(gx - 12f, gy + 12f, gx + 12f, gy + 12f, stroke)
            canvas.drawLine(gx - 8f, gy + 17f, gx + 8f, gy + 17f, stroke)
            canvas.drawLine(gx - 4f, gy + 22f, gx + 4f, gy + 22f, stroke)
        }
        cir.labels.forEach { (pt, txt) ->
            canvas.drawText(txt, mx(pt.first), my(pt.second) - 8f, lblPaint)
        }
        return bmp
    }

    /** 6. 原生 SVG 矢量渲染（借助 androidx.core.graphics.PathParser 解析 <path d>） */
    fun renderSvg(doc: SvgGraph.SvgDoc, color: Int, viewportPx: Int): Bitmap {
        val targetW = io.github.xhr666.wristchat.ui.FormulaLayout.plotWidth(viewportPx.coerceAtLeast(320)).coerceIn(180, MAX_W)
        val aspect = (doc.height / doc.width.coerceAtLeast(1f)).coerceIn(0.25f, 2.2f)
        val pad = 16f
        val w = targetW
        val h = (targetW * aspect).toInt().coerceIn(80, MAX_H)
        val scale = min((w - pad * 2) / doc.width.coerceAtLeast(1f), (h - pad * 2) / doc.height.coerceAtLeast(1f))
        val ox = (w - doc.width * scale) / 2f - doc.viewBoxX * scale
        val oy = (h - doc.height * scale) / 2f - doc.viewBoxY * scale

        val bmp = safeBitmap(w, h)
        val canvas = Canvas(bmp)
        val darkBg = isLightInk(color)

        fun adaptColor(c: Int): Int {
            if (!darkBg) return c
            // 深色主题下纯黑线条/填充自动转为主色，避免黑底黑字不可见
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            return if (r < 32 && g < 32 && b < 32) color else c
        }

        fun resolveFill(st: SvgGraph.PaintStyle, defaultFill: Boolean): Paint? {
            val raw = when {
                st.fillCurrent -> color
                st.fill == 0 -> return null
                st.fill != null -> adaptColor(st.fill)
                defaultFill && st.stroke == null && !st.strokeCurrent -> color
                else -> return null
            }
            return Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = withAlpha(raw, ((raw ushr 24) * st.opacity).toInt())
                style = Paint.Style.FILL
            }
        }

        fun resolveStroke(st: SvgGraph.PaintStyle, defaultStroke: Boolean): Paint? {
            val raw = when {
                st.strokeCurrent -> color
                st.stroke == 0 -> return null
                st.stroke != null -> adaptColor(st.stroke)
                defaultStroke -> color
                else -> return null
            }
            return Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = withAlpha(raw, ((raw ushr 24) * st.opacity).toInt())
                style = Paint.Style.STROKE
                strokeWidth = (st.strokeWidth * scale).coerceIn(1.5f, 10f)
            }
        }

        doc.shapes.forEach { shape ->
            canvas.save()
            canvas.translate(ox, oy)
            canvas.scale(scale, scale)
            canvas.translate(shape.transform.tx, shape.transform.ty)
            canvas.scale(shape.transform.sx, shape.transform.sy)
            when (shape) {
                is SvgGraph.Shape.RectShape -> {
                    val rect = RectF(shape.x, shape.y, shape.x + shape.w, shape.y + shape.h)
                    resolveFill(shape.style, true)?.let { canvas.drawRoundRect(rect, shape.rx, shape.ry, it) }
                    resolveStroke(shape.style, false)?.let {
                        it.strokeWidth = shape.style.strokeWidth.coerceAtLeast(1f)
                        canvas.drawRoundRect(rect, shape.rx, shape.ry, it)
                    }
                }
                is SvgGraph.Shape.CircleShape -> {
                    resolveFill(shape.style, true)?.let { canvas.drawCircle(shape.cx, shape.cy, shape.r, it) }
                    resolveStroke(shape.style, false)?.let {
                        it.strokeWidth = shape.style.strokeWidth.coerceAtLeast(1f)
                        canvas.drawCircle(shape.cx, shape.cy, shape.r, it)
                    }
                }
                is SvgGraph.Shape.EllipseShape -> {
                    val rect = RectF(shape.cx - shape.rx, shape.cy - shape.ry, shape.cx + shape.rx, shape.cy + shape.ry)
                    resolveFill(shape.style, true)?.let { canvas.drawOval(rect, it) }
                    resolveStroke(shape.style, false)?.let {
                        it.strokeWidth = shape.style.strokeWidth.coerceAtLeast(1f)
                        canvas.drawOval(rect, it)
                    }
                }
                is SvgGraph.Shape.LineShape -> {
                    resolveStroke(shape.style, true)?.let {
                        it.strokeWidth = shape.style.strokeWidth.coerceAtLeast(1.2f)
                        canvas.drawLine(shape.x1, shape.y1, shape.x2, shape.y2, it)
                    }
                }
                is SvgGraph.Shape.PolyShape -> {
                    val path = Path()
                    shape.pts.forEachIndexed { idx, p ->
                        if (idx == 0) path.moveTo(p.first, p.second) else path.lineTo(p.first, p.second)
                    }
                    if (shape.closed) path.close()
                    if (shape.closed) resolveFill(shape.style, false)?.let { canvas.drawPath(path, it) }
                    resolveStroke(shape.style, true)?.let {
                        it.strokeWidth = shape.style.strokeWidth.coerceAtLeast(1.2f)
                        canvas.drawPath(path, it)
                    }
                }
                is SvgGraph.Shape.PathShape -> {
                    val path = runCatching { PathParser.createPathFromPathData(shape.d) }.getOrNull()
                    if (path != null) {
                        resolveFill(shape.style, false)?.let { canvas.drawPath(path, it) }
                        resolveStroke(shape.style, shape.style.fill == null)?.let {
                            it.strokeWidth = shape.style.strokeWidth.coerceAtLeast(1.2f)
                            canvas.drawPath(path, it)
                        }
                    }
                }
                is SvgGraph.Shape.TextShape -> {
                    val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        val c = shape.style.fill?.takeIf { it != 0 }?.let { adaptColor(it) } ?: color
                        this.color = withAlpha(c, ((c ushr 24) * shape.style.opacity).toInt())
                        textSize = shape.fontSize.coerceIn(8f, 36f)
                        textAlign = when (shape.anchor) {
                            "middle" -> Paint.Align.CENTER
                            "end" -> Paint.Align.RIGHT
                            else -> Paint.Align.LEFT
                        }
                    }
                    canvas.drawText(shape.text, shape.x, shape.y, tp)
                }
            }
            canvas.restore()
        }
        return bmp
    }

    /** 7. Mermaid / Graphviz DOT 渲染（流程图、时序图、状态图、饼图） */
    fun renderGraph(res: GraphDiagram.Result, color: Int): Bitmap = when (res) {
        is GraphDiagram.Result.Flow -> renderFlow(res, color)
        is GraphDiagram.Result.Sequence -> renderSequence(res, color)
        is GraphDiagram.Result.Pie -> renderPie(res.title, res.slices, color)
    }

    private fun renderFlow(flow: GraphDiagram.Result.Flow, color: Int): Bitmap {
        val scale = if (flow.canvasW > MAX_W || flow.canvasH > MAX_H) {
            min(MAX_W / flow.canvasW, MAX_H / flow.canvasH)
        } else 1f
        val w = (flow.canvasW * scale).toInt().coerceIn(140, MAX_W)
        val h = (flow.canvasH * scale).toInt().coerceIn(100, MAX_H)
        val bmp = safeBitmap(w, h)
        val canvas = Canvas(bmp)
        canvas.scale(scale, scale)

        val nodeById = flow.nodes.associateBy { it.id }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            strokeWidth = 2.2f
            style = Paint.Style.STROKE
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = withAlpha(seriesPalette[0], if (isLightInk(color)) 45 else 30)
            style = Paint.Style.FILL
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = 15f
            textAlign = Paint.Align.CENTER
        }
        val edgeLblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = withAlpha(color, 210)
            textSize = 13f
            textAlign = Paint.Align.CENTER
        }

        // Subgraph 分组虚线框
        val subPaint = Paint(stroke).apply {
            this.color = withAlpha(color, 130)
            strokeWidth = 1.6f
            pathEffect = DashPathEffect(floatArrayOf(6f, 5f), 0f)
        }
        flow.subgraphs.forEach { sg ->
            val members = sg.nodeIds.mapNotNull { nodeById[it] }
            if (members.isEmpty()) return@forEach
            val l = members.minOf { it.x - it.w / 2f } - 12f
            val t = members.minOf { it.y - it.h / 2f } - 22f
            val r = members.maxOf { it.x + it.w / 2f } + 12f
            val b = members.maxOf { it.y + it.h / 2f } + 10f
            canvas.drawRoundRect(l, t, r, b, 10f, 10f, subPaint)
            if (sg.title.isNotEmpty()) {
                val tp = Paint(edgeLblPaint).apply { textAlign = Paint.Align.LEFT; textSize = 12f }
                canvas.drawText(sg.title, l + 8f, t + 14f, tp)
            }
        }

        // 先画连线
        flow.edges.forEach { e ->
            val a = nodeById[e.from] ?: return@forEach
            val b = nodeById[e.to] ?: return@forEach
            val dx = b.x - a.x; val dy = b.y - a.y
            val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(1f)
            val ux = dx / dist; val uy = dy / dist
            val startOff = boundaryOffset(a, ux, uy)
            val endOff = boundaryOffset(b, -ux, -uy)
            val sx = a.x + ux * startOff; val sy = a.y + uy * startOff
            val ex = b.x - ux * endOff; val ey = b.y - uy * endOff
            val ep = Paint(stroke).apply {
                if (e.dashed) pathEffect = DashPathEffect(floatArrayOf(7f, 5f), 0f)
            }
            canvas.drawLine(sx, sy, ex, ey, ep)
            if (e.directed) {
                drawArrowHead(canvas, ex, ey, atan2(dy.toDouble(), dx.toDouble()), 9f, ep)
            }
            if (e.label.isNotEmpty()) {
                val mx = (sx + ex) / 2f
                val my = (sy + ey) / 2f
                val tw = edgeLblPaint.measureText(e.label) + 10f
                val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = if (isLightInk(color)) 0xDD11161A.toInt() else 0xEEFFFFFF.toInt()
                    style = Paint.Style.FILL
                }
                canvas.drawRoundRect(mx - tw / 2f, my - 11f, mx + tw / 2f, my + 6f, 4f, 4f, bg)
                canvas.drawText(e.label, mx, my + 2f, edgeLblPaint)
            }
        }

        // 再画节点
        val textMid = (textPaint.ascent() + textPaint.descent()) / 2f
        flow.nodes.forEach { n ->
            val l = n.x - n.w / 2f; val t = n.y - n.h / 2f
            val r = n.x + n.w / 2f; val b = n.y + n.h / 2f
            when (n.shape) {
                GraphDiagram.NodeShape.DOT -> {
                    canvas.drawCircle(n.x, n.y, 9f, Paint(stroke).apply { style = Paint.Style.FILL })
                }
                GraphDiagram.NodeShape.CIRCLE -> {
                    val rad = min(n.w, n.h) / 2f
                    canvas.drawCircle(n.x, n.y, rad, fill)
                    canvas.drawCircle(n.x, n.y, rad, stroke)
                }
                GraphDiagram.NodeShape.DIAMOND -> {
                    val p = Path().apply {
                        moveTo(n.x, t); lineTo(r, n.y); lineTo(n.x, b); lineTo(l, n.y); close()
                    }
                    canvas.drawPath(p, fill)
                    canvas.drawPath(p, stroke)
                }
                GraphDiagram.NodeShape.ROUND, GraphDiagram.NodeShape.STADIUM -> {
                    val rad = if (n.shape == GraphDiagram.NodeShape.STADIUM) n.h / 2f else 10f
                    canvas.drawRoundRect(l, t, r, b, rad, rad, fill)
                    canvas.drawRoundRect(l, t, r, b, rad, rad, stroke)
                }
                GraphDiagram.NodeShape.RECT -> {
                    canvas.drawRoundRect(l, t, r, b, 4f, 4f, fill)
                    canvas.drawRoundRect(l, t, r, b, 4f, 4f, stroke)
                }
            }
            if (n.shape != GraphDiagram.NodeShape.DOT) {
                val maxLabelW = (n.w - 12f).coerceAtLeast(24f)
                val shown = ellipsize(n.label, textPaint, maxLabelW)
                canvas.drawText(shown, n.x, n.y - textMid, textPaint)
            }
        }
        return bmp
    }

    private fun boundaryOffset(n: GraphDiagram.GNode, ux: Float, uy: Float): Float {
        if (n.shape == GraphDiagram.NodeShape.DOT) return 10f
        if (n.shape == GraphDiagram.NodeShape.CIRCLE) return min(n.w, n.h) / 2f
        val hw = n.w / 2f; val hh = n.h / 2f
        val tx = if (abs(ux) > 1e-4f) hw / abs(ux) else Float.POSITIVE_INFINITY
        val ty = if (abs(uy) > 1e-4f) hh / abs(uy) else Float.POSITIVE_INFINITY
        return min(tx, ty)
    }

    private fun renderSequence(seq: GraphDiagram.Result.Sequence, color: Int): Bitmap {
        val count = seq.participants.size.coerceAtLeast(1)
        val colStep = 112f
        val rowStep = 44f
        val padX = 56f
        val topBoxY = 18f
        val boxH = 30f
        val w = ((count - 1) * colStep + padX * 2).toInt().coerceIn(180, MAX_W)
        val h = (topBoxY + boxH + 24f + seq.messages.size * rowStep + 22f).toInt().coerceIn(140, MAX_H)
        val bmp = safeBitmap(w, h)
        val canvas = Canvas(bmp)

        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; strokeWidth = 2f; style = Paint.Style.STROKE }
        val lifePaint = Paint(stroke).apply {
            this.color = withAlpha(color, 110)
            pathEffect = DashPathEffect(floatArrayOf(6f, 5f), 0f)
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = withAlpha(seriesPalette[0], if (isLightInk(color)) 45 else 30)
            style = Paint.Style.FILL
        }
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; textSize = 14f; textAlign = Paint.Align.CENTER }

        val xs = LinkedHashMap<String, Float>()
        seq.participants.forEachIndexed { idx, p ->
            val x = padX + idx * colStep
            xs[p.id] = x
            val bw = (tp.measureText(p.label) + 20f).coerceIn(54f, colStep - 12f)
            canvas.drawRoundRect(x - bw / 2f, topBoxY, x + bw / 2f, topBoxY + boxH, 6f, 6f, fill)
            canvas.drawRoundRect(x - bw / 2f, topBoxY, x + bw / 2f, topBoxY + boxH, 6f, 6f, stroke)
            canvas.drawText(ellipsize(p.label, tp, bw - 8f), x, topBoxY + 20f, tp)
            canvas.drawLine(x, topBoxY + boxH, x, h - 14f, lifePaint)
        }

        val msgPaint = Paint(tp).apply { textSize = 13f }
        seq.messages.forEachIndexed { idx, m ->
            val x1 = xs[m.from] ?: return@forEachIndexed
            val x2 = xs[m.to] ?: return@forEachIndexed
            val y = topBoxY + boxH + 28f + idx * rowStep
            val ep = Paint(stroke).apply {
                if (m.dashed) pathEffect = DashPathEffect(floatArrayOf(6f, 5f), 0f)
            }
            if (abs(x1 - x2) < 1f) {
                val loop = Path().apply {
                    moveTo(x1, y - 6f); lineTo(x1 + 26f, y - 6f); lineTo(x1 + 26f, y + 10f); lineTo(x1, y + 10f)
                }
                canvas.drawPath(loop, ep)
                drawArrowHead(canvas, x1, y + 10f, PI, 8f, ep)
                canvas.drawText(m.text, x1 + 32f, y - 10f, msgPaint)
            } else {
                canvas.drawLine(x1, y, x2, y, ep)
                val ang = if (x2 > x1) 0.0 else PI
                drawArrowHead(canvas, x2, y, ang, 8f, ep)
                canvas.drawText(ellipsize(m.text, msgPaint, abs(x2 - x1) - 10f), (x1 + x2) / 2f, y - 7f, msgPaint)
            }
        }
        return bmp
    }

    /** 8. 饼图（Mermaid pie / Python plt.pie） */
    fun renderPie(title: String, slices: List<Pair<String, Float>>, color: Int): Bitmap {
        val total = slices.sumOf { it.second.toDouble() }.toFloat().coerceAtLeast(1e-4f)
        val hasTitle = title.isNotBlank()
        val w = 310
        val h = (160 + (if (hasTitle) 24 else 0) + (slices.size * 16 - 90).coerceAtLeast(0)).coerceIn(160, MAX_H)
        val bmp = safeBitmap(w, h)
        val canvas = Canvas(bmp)
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; textSize = 15f }
        if (hasTitle) {
            tp.textAlign = Paint.Align.CENTER
            tp.isFakeBoldText = true
            canvas.drawText(title, w / 2f, 20f, tp)
            tp.isFakeBoldText = false
        }
        val topOff = if (hasTitle) 32f else 12f
        val r = 58f
        val cx = 78f
        val cy = topOff + r + 8f
        val oval = RectF(cx - r, cy - r, cx + r, cy + r)
        var start = -90f
        val slicePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        tp.textAlign = Paint.Align.LEFT
        tp.textSize = 13f
        slices.forEachIndexed { idx, (name, v) ->
            val sweep = v / total * 360f
            val sc = seriesPalette[idx % seriesPalette.size]
            slicePaint.color = sc
            canvas.drawArc(oval, start, sweep, true, slicePaint)
            start += sweep

            val ly = topOff + 20f + idx * 20f
            canvas.drawRoundRect(156f, ly - 10f, 168f, ly + 2f, 3f, 3f, slicePaint)
            val pct = (v / total * 100f).toInt()
            canvas.drawText("${name.take(9)} $pct%", 174f, ly, tp)
        }
        return bmp
    }

    private fun ellipsize(text: String, paint: Paint, maxW: Float): String {
        if (paint.measureText(text) <= maxW) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxW) end--
        return text.substring(0, end) + "…"
    }

    private fun shortNum(v: Float): String =
        if (abs(v - v.toInt()) < 1e-3f) v.toInt().toString() else "%.1f".format(v)
}
