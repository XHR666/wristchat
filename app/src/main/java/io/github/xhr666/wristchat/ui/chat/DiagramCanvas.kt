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
    private const val MAX_W = 960
    private const val MAX_H = 640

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
            RichDoc.DiagramKind.MERMAID -> GraphDiagram.parseMermaid(source)?.let { renderGraph(it, color, viewportPx) }
            RichDoc.DiagramKind.DOT -> GraphDiagram.parseDot(source)?.let { renderGraph(it, color, viewportPx) }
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

    /** 1.5 PGFPlots 3D 曲面/网格投影渲染（支持视角 view={az}{el}、深度排序与高度伪彩） */
    fun renderSurface3D(surf: PgfPlot.Surface3D, color: Int, viewportPx: Int): Bitmap? {
        val ny = surf.gridZ.size
        val nx = surf.gridZ.firstOrNull()?.size ?: 0
        if (ny < 2 || nx < 2) return null
        val w = io.github.xhr666.wristchat.ui.FormulaLayout.plotWidth(viewportPx.coerceAtLeast(320)).coerceIn(280, MAX_W)
        val hasTitle = surf.title.isNotBlank()
        val h = ((w * 0.82f).toInt() + if (hasTitle) 24 else 0).coerceIn(220, MAX_H)
        val bmp = safeBitmap(w, h)
        val canvas = Canvas(bmp)

        val minX = surf.gridX.min(); val maxX = surf.gridX.max()
        val minY = surf.gridY.min(); val maxY = surf.gridY.max()
        var minZ = Float.POSITIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        for (row in surf.gridZ) for (z in row) {
            if (z < minZ) minZ = z
            if (z > maxZ) maxZ = z
        }
        val dx = (maxX - minX).let { if (it < 1e-4f) 1f else it }
        val dy = (maxY - minY).let { if (it < 1e-4f) 1f else it }
        val dz = (maxZ - minZ).let { if (it < 1e-4f) 1f else it }

        // 归一化到 [-1, 1]^3 再按 pgfplots 方位角 az 与仰角 el 做正交投影
        val az = Math.toRadians((surf.azDeg - 90f).toDouble())
        val el = Math.toRadians(surf.elDeg.coerceIn(5f, 85f).toDouble())
        val cosAz = cos(az).toFloat(); val sinAz = sin(az).toFloat()
        val cosEl = cos(el).toFloat(); val sinEl = sin(el).toFloat()

        fun projNorm(nxv: Float, nyv: Float, nzv: Float): Triple<Float, Float, Float> {
            val rx = nxv * cosAz - nyv * sinAz
            val ry = nxv * sinAz + nyv * cosAz
            val sx = rx
            val sy = ry * sinEl - nzv * cosEl
            val depth = ry * cosEl + nzv * sinEl // 越大越远离观察者
            return Triple(sx, sy, depth)
        }

        // 先计算投影包围盒以居中自适应缩放
        var pMinX = Float.POSITIVE_INFINITY; var pMaxX = Float.NEGATIVE_INFINITY
        var pMinY = Float.POSITIVE_INFINITY; var pMaxY = Float.NEGATIVE_INFINITY
        val corners = listOf(-1f, 1f)
        for (cx in corners) for (cy in corners) for (cz in corners) {
            val (px, py, _) = projNorm(cx, cy, cz)
            if (px < pMinX) pMinX = px; if (px > pMaxX) pMaxX = px
            if (py < pMinY) pMinY = py; if (py > pMaxY) pMaxY = py
        }
        val padL = 26f; val padR = 26f
        val padT = if (hasTitle) 42f else 22f
        val padB = 26f
        val scale = min((w - padL - padR) / (pMaxX - pMinX).coerceAtLeast(0.1f), (h - padT - padB) / (pMaxY - pMinY).coerceAtLeast(0.1f))
        val ox = padL + ((w - padL - padR) - (pMaxX - pMinX) * scale) / 2f - pMinX * scale
        val oy = padT + ((h - padT - padB) - (pMaxY - pMinY) * scale) / 2f - pMinY * scale

        fun toScreen(nxv: Float, nyv: Float, nzv: Float): Triple<Float, Float, Float> {
            val (px, py, depth) = projNorm(nxv, nyv, nzv)
            return Triple(ox + px * scale, oy + py * scale, depth)
        }

        fun normX(x: Float) = ((x - minX) / dx) * 2f - 1f
        fun normY(y: Float) = ((y - minY) / dy) * 2f - 1f
        fun normZ(z: Float) = ((z - minZ) / dz) * 1.6f - 0.8f

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = 14f
            textAlign = Paint.Align.CENTER
        }
        if (hasTitle) {
            textPaint.isFakeBoldText = true
            textPaint.textSize = 16f
            canvas.drawText(surf.title, w / 2f, 20f, textPaint)
            textPaint.isFakeBoldText = false
            textPaint.textSize = 14f
        }

        // 先画 3D 底面框与三根坐标轴
        val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = withAlpha(color, 130)
            strokeWidth = 1.6f
            style = Paint.Style.STROKE
        }
        val basePts = listOf(
            toScreen(-1f, -1f, -0.8f),
            toScreen(1f, -1f, -0.8f),
            toScreen(1f, 1f, -0.8f),
            toScreen(-1f, 1f, -0.8f),
        )
        for (k in 0 until 4) {
            val a = basePts[k]; val b = basePts[(k + 1) % 4]
            canvas.drawLine(a.first, a.second, b.first, b.second, axisPaint)
        }
        val zBot = toScreen(-1f, -1f, -0.8f)
        val zTop = toScreen(-1f, -1f, 0.8f)
        canvas.drawLine(zBot.first, zBot.second, zTop.first, zTop.second, axisPaint)

        // 生成网格投影点并按平均深度从远到近绘制面片（画家算法）
        val projected = Array(ny) { iy ->
            Array(nx) { ix ->
                toScreen(normX(surf.gridX[ix]), normY(surf.gridY[iy]), normZ(surf.gridZ[iy][ix]))
            }
        }
        data class Quad(val p00: Triple<Float, Float, Float>, val p10: Triple<Float, Float, Float>, val p11: Triple<Float, Float, Float>, val p01: Triple<Float, Float, Float>, val avgDepth: Float, val tZ: Float)
        val quads = ArrayList<Quad>((ny - 1) * (nx - 1))
        for (iy in 0 until ny - 1) {
            for (ix in 0 until nx - 1) {
                val p00 = projected[iy][ix]
                val p10 = projected[iy][ix + 1]
                val p11 = projected[iy + 1][ix + 1]
                val p01 = projected[iy + 1][ix]
                val avgD = (p00.third + p10.third + p11.third + p01.third) / 4f
                val avgZ = (surf.gridZ[iy][ix] + surf.gridZ[iy][ix + 1] + surf.gridZ[iy + 1][ix + 1] + surf.gridZ[iy + 1][ix]) / 4f
                val tZ = ((avgZ - minZ) / dz).coerceIn(0f, 1f)
                quads += Quad(p00, p10, p11, p01, avgD, tZ)
            }
        }
        quads.sortByDescending { it.avgDepth }

        fun heightColor(t: Float): Int {
            // 蓝 -> 青 -> 绿 -> 黄 -> 珊瑚红 伪彩梯度
            val stops = intArrayOf(
                0xFF2B6CB0.toInt(),
                0xFF26C6DA.toInt(),
                0xFF2ECC71.toInt(),
                0xFFF6C945.toInt(),
                0xFFE75A4D.toInt(),
            )
            val scaled = t.coerceIn(0f, 1f) * (stops.size - 1)
            val idx = scaled.toInt().coerceIn(0, stops.size - 2)
            val f = scaled - idx
            val c0 = stops[idx]; val c1 = stops[idx + 1]
            val r = (((c0 shr 16) and 0xFF) * (1f - f) + ((c1 shr 16) and 0xFF) * f).toInt()
            val g = (((c0 shr 8) and 0xFF) * (1f - f) + ((c1 shr 8) and 0xFF) * f).toInt()
            val b = ((c0 and 0xFF) * (1f - f) + (c1 and 0xFF) * f).toInt()
            return (0xCC shl 24) or (r shl 16) or (g shl 8) or b
        }

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val wirePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = withAlpha(color, if (surf.wireframeOnly) 220 else 100)
            strokeWidth = if (surf.wireframeOnly) 1.6f else 1.0f
            style = Paint.Style.STROKE
        }
        for (q in quads) {
            val path = Path().apply {
                moveTo(q.p00.first, q.p00.second)
                lineTo(q.p10.first, q.p10.second)
                lineTo(q.p11.first, q.p11.second)
                lineTo(q.p01.first, q.p01.second)
                close()
            }
            if (!surf.wireframeOnly) {
                fillPaint.color = heightColor(q.tZ)
                canvas.drawPath(path, fillPaint)
            }
            canvas.drawPath(path, wirePaint)
        }

        // 标注三根轴名
        val xMid = toScreen(0f, -1.2f, -0.85f)
        val yMid = toScreen(1.2f, 0f, -0.85f)
        val zLbl = toScreen(-1.15f, -1.15f, 0.85f)
        canvas.drawText(surf.xlabel, xMid.first, xMid.second + 8f, textPaint)
        canvas.drawText(surf.ylabel, yMid.first, yMid.second + 8f, textPaint)
        canvas.drawText(surf.zlabel, zLbl.first, zLbl.second, textPaint)
        return bmp
    }

    /** 2. 升级版 TikZ 矢量草图（动态宽高与文字感知留白、多段平滑曲线、锚点与旋转标签） */
    fun renderTikz(ops: List<TikzSketch.Op>, color: Int): Bitmap {
        val pts = ArrayList<Pair<Float, Float>>()
        ops.forEach { op ->
            when (op) {
                is TikzSketch.Op.Poly -> pts.addAll(op.pts)
                is TikzSketch.Op.SmoothCurve -> pts.addAll(op.pts)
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
        val xs = pts.map { it.first }
        val ys = pts.map { it.second }
        val minX = xs.minOrNull() ?: 0f
        val maxX = xs.maxOrNull() ?: 1f
        val minY = ys.minOrNull() ?: 0f
        val maxY = ys.maxOrNull() ?: 1f
        val dx = (maxX - minX).let { if (it < 1e-3f) 1f else it }
        val dy = (maxY - minY).let { if (it < 1e-3f) 1f else it }

        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = 16f
            textAlign = Paint.Align.CENTER
        }
        // 根据边界附近标签实测宽度动态扩展四周留白，杜绝文字被画布边缘裁切
        var padL = 32f
        var padR = 32f
        var padT = 30f
        var padB = 30f
        ops.filterIsInstance<TikzSketch.Op.Label>().forEach { lb ->
            val tw = labelPaint.measureText(lb.text) + if (lb.boxed) 16f else 6f
            val nearL = (lb.at.first - minX) / dx < 0.25f
            val nearR = (maxX - lb.at.first) / dx < 0.25f
            val nearT = (maxY - lb.at.second) / dy < 0.25f
            val nearB = (lb.at.second - minY) / dy < 0.25f
            if (nearL) padL = maxOf(padL, (if (lb.anchor == TikzSketch.Anchor.LEFT) tw + 14f else tw * 0.6f + 12f).coerceAtMost(120f))
            if (nearR) padR = maxOf(padR, (if (lb.anchor == TikzSketch.Anchor.RIGHT) tw + 14f else tw * 0.6f + 12f).coerceAtMost(120f))
            if (nearT) padT = maxOf(padT, 42f)
            if (nearB) padB = maxOf(padB, 42f)
        }

        val targetScale = (if (dx > 8f) 42f else 54f).coerceIn(28f, 64f)
        val rawW = (dx * targetScale + padL + padR).toInt()
        val rawH = (dy * targetScale + padT + padB).toInt()
        val w = rawW.coerceIn(260, MAX_W)
        val h = rawH.coerceIn(190, MAX_H)
        val bmp = safeBitmap(w, h)
        val canvas = Canvas(bmp)
        val scale = min((w - padL - padR) / dx, (h - padT - padB) / dy)
        val ox = padL + ((w - padL - padR) - dx * scale) / 2f
        val oy = padT + ((h - padT - padB) - dy * scale) / 2f
        fun mapX(x: Float) = ox + (x - minX) * scale
        fun mapY(y: Float) = oy + (maxY - y) * scale

        fun makePaint(dashed: Boolean, fill: Boolean, col: String?): Paint {
            val darkBg = isLightInk(color)
            val resolved = namedColor(col, color).let { c ->
                if (!darkBg) c else {
                    val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
                    if (r < 32 && g < 32 && b < 32) color else c
                }
            }
            return Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = if (fill) withAlpha(resolved, 75) else resolved
                strokeWidth = 2.6f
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
                                atan2((mapY(b.second) - mapY(a.second)).toDouble(), (mapX(b.first) - mapX(a.first)).toDouble()), 10f, stroke)
                        }
                        if (op.arrowStart) {
                            val a = op.pts[1]; val b = op.pts[0]
                            drawArrowHead(canvas, mapX(b.first), mapY(b.second),
                                atan2((mapY(b.second) - mapY(a.second)).toDouble(), (mapX(b.first) - mapX(a.first)).toDouble()), 10f, stroke)
                        }
                    }
                }
                is TikzSketch.Op.SmoothCurve -> {
                    if (op.pts.size >= 2) {
                        val path = Path()
                        val mpts = op.pts.map { mapX(it.first) to mapY(it.second) }
                        path.moveTo(mpts[0].first, mpts[0].second)
                        if (mpts.size == 2) {
                            path.lineTo(mpts[1].first, mpts[1].second)
                        } else {
                            // Catmull-Rom 转三次贝塞尔，精确经过所有采样点并保持曲线平滑
                            for (k in 0 until mpts.lastIndex) {
                                val p0 = mpts[(k - 1).coerceAtLeast(0)]
                                val p1 = mpts[k]
                                val p2 = mpts[k + 1]
                                val p3 = mpts[(k + 2).coerceAtMost(mpts.lastIndex)]
                                val c1x = p1.first + (p2.first - p0.first) / 6f
                                val c1y = p1.second + (p2.second - p0.second) / 6f
                                val c2x = p2.first - (p3.first - p1.first) / 6f
                                val c2y = p2.second - (p3.second - p1.second) / 6f
                                path.cubicTo(c1x, c1y, c2x, c2y, p2.first, p2.second)
                            }
                        }
                        val stroke = makePaint(op.dashed, false, op.strokeColor)
                        canvas.drawPath(path, stroke)
                        if (op.arrowEnd) {
                            val a = mpts[mpts.size - 2]; val b = mpts.last()
                            drawArrowHead(canvas, b.first, b.second, atan2((b.second - a.second).toDouble(), (b.first - a.first).toDouble()), 10f, stroke)
                        }
                        if (op.arrowStart) {
                            val a = mpts[1]; val b = mpts[0]
                            drawArrowHead(canvas, b.first, b.second, atan2((b.second - a.second).toDouble(), (b.first - a.first).toDouble()), 10f, stroke)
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
                    val cx = mapX(op.c.first); val cy = mapY(op.c.second); val r = abs(op.r * scale).coerceAtLeast(10f)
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
                            atan2((mapY(op.p1.second) - mapY(op.c2.second)).toDouble(), (mapX(op.p1.first) - mapX(op.c2.first)).toDouble()), 10f, stroke)
                    }
                    if (op.arrowStart) {
                        drawArrowHead(canvas, mapX(op.p0.first), mapY(op.p0.second),
                            atan2((mapY(op.p0.second) - mapY(op.c1.second)).toDouble(), (mapX(op.p0.first) - mapX(op.c1.first)).toDouble()), 10f, stroke)
                    }
                }
                is TikzSketch.Op.Label -> {
                    val tp = Paint(labelPaint).apply {
                        val c = namedColor(op.color, color)
                        val darkBg = isLightInk(color)
                        val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
                        this.color = if (darkBg && r < 32 && g < 32 && b < 32) color else c
                    }
                    val px = mapX(op.at.first)
                    val py = mapY(op.at.second)
                    val midY = (tp.ascent() + tp.descent()) / 2f
                    val gap = 8f
                    val (dxOff, dyOff, align) = when (op.anchor) {
                        TikzSketch.Anchor.CENTER -> Triple(0f, -midY, Paint.Align.CENTER)
                        TikzSketch.Anchor.ABOVE -> Triple(0f, -gap - tp.descent(), Paint.Align.CENTER)
                        TikzSketch.Anchor.BELOW -> Triple(0f, gap - tp.ascent(), Paint.Align.CENTER)
                        TikzSketch.Anchor.LEFT -> Triple(-gap, -midY, Paint.Align.RIGHT)
                        TikzSketch.Anchor.RIGHT -> Triple(gap, -midY, Paint.Align.LEFT)
                        TikzSketch.Anchor.ABOVE_LEFT -> Triple(-gap, -gap, Paint.Align.RIGHT)
                        TikzSketch.Anchor.ABOVE_RIGHT -> Triple(gap, -gap, Paint.Align.LEFT)
                        TikzSketch.Anchor.BELOW_LEFT -> Triple(-gap, gap - tp.ascent(), Paint.Align.RIGHT)
                        TikzSketch.Anchor.BELOW_RIGHT -> Triple(gap, gap - tp.ascent(), Paint.Align.LEFT)
                    }
                    tp.textAlign = align
                    val tw = tp.measureText(op.text)
                    val drawX = if (op.rotateDeg == 0f) {
                        val rawX = px + dxOff
                        when (align) {
                            Paint.Align.CENTER -> rawX.coerceIn(tw / 2f + 4f, w - tw / 2f - 4f)
                            Paint.Align.LEFT -> rawX.coerceIn(4f, (w - tw - 4f).coerceAtLeast(4f))
                            Paint.Align.RIGHT -> rawX.coerceIn(tw + 4f, w - 4f)
                        }
                    } else px + dxOff
                    val drawY = (py + dyOff).coerceIn(16f, h - 6f)
                    canvas.save()
                    if (op.rotateDeg != 0f) {
                        canvas.rotate(-op.rotateDeg, px, py)
                    }
                    if (op.boxed) {
                        val bx = when (align) {
                            Paint.Align.CENTER -> drawX - tw / 2f - 6f
                            Paint.Align.LEFT -> drawX - 6f
                            Paint.Align.RIGHT -> drawX - tw - 6f
                        }
                        val rect = RectF(bx, drawY + tp.ascent() - 4f, bx + tw + 12f, drawY + tp.descent() + 4f)
                        canvas.drawRoundRect(rect, 5f, 5f, makePaint(false, false, op.color))
                    }
                    canvas.drawText(op.text, drawX, drawY, tp)
                    canvas.restore()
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

    /** 4. TikZ-cd 交换图（按列自适应宽度、按文字边界收箭头端点，避免长化学式互相挤压或裁切） */
    fun renderTikzCd(diag: TikzCd.Diagram, color: Int): Bitmap {
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = 18f
            textAlign = Paint.Align.CENTER
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = withAlpha(color, 230)
            textSize = 14f
            textAlign = Paint.Align.CENTER
        }
        val cellMap = diag.cells.associateBy { it.row to it.col }
        val colWidths = FloatArray(diag.cols.coerceAtLeast(1)) { 44f }
        diag.cells.forEach { cell ->
            if (cell.col in colWidths.indices) {
                colWidths[cell.col] = maxOf(colWidths[cell.col], textPaint.measureText(cell.text) + 16f)
            }
        }
        val gapX = 68f
        val colCenters = FloatArray(colWidths.size)
        var cursorX = 24f
        for (c in colWidths.indices) {
            colCenters[c] = cursorX + colWidths[c] / 2f
            cursorX += colWidths[c] + gapX
        }
        val rowStep = 92f
        val padY = 40f
        val rawW = (cursorX - gapX + 24f).toInt()
        val rawH = ((diag.rows - 1).coerceAtLeast(0) * rowStep + padY * 2).toInt()
        val scale = if (rawW > MAX_W || rawH > MAX_H) min(MAX_W.toFloat() / rawW, MAX_H.toFloat() / rawH) else 1f
        val w = (rawW * scale).toInt().coerceIn(160, MAX_W)
        val h = (rawH * scale).toInt().coerceIn(110, MAX_H)
        val bmp = safeBitmap(w, h)
        val canvas = Canvas(bmp)
        if (scale < 1f) canvas.scale(scale, scale)

        fun cx(col: Int) = colCenters[col.coerceIn(0, colCenters.lastIndex)]
        fun cy(row: Int) = padY + row * rowStep

        fun cellInset(r: Int, c: Int, ux: Float, uy: Float): Float {
            val txt = cellMap[r to c]?.text ?: return 12f
            val hw = textPaint.measureText(txt) / 2f + 10f
            val hh = 15f
            val tx = if (abs(ux) > 1e-4f) hw / abs(ux) else Float.POSITIVE_INFINITY
            val ty = if (abs(uy) > 1e-4f) hh / abs(uy) else Float.POSITIVE_INFINITY
            return min(tx, ty).coerceIn(14f, 120f)
        }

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
            val m1 = cellInset(ar.fromRow, ar.fromCol, ux, uy).coerceAtMost(dist * 0.42f)
            val m2 = cellInset(ar.toRow, ar.toCol, -ux, -uy).coerceAtMost(dist * 0.42f)
            val sx = x1 + ux * m1; val sy = y1 + uy * m1
            val ex = x2 - ux * m2; val ey = y2 - uy * m2
            val nx = -uy; val ny = ux

            val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                strokeWidth = 2.2f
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
                    drawArrowHead(canvas, ex, ey, ang, 9f, stroke)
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
                    drawArrowHead(canvas, ex, ey, ang, 9f, stroke)
                    if (ar.twoHeads) {
                        drawArrowHead(canvas, ex - ux * 7f, ey - uy * 7f, ang, 9f, stroke)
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
                if (st.dashed) pathEffect = DashPathEffect(floatArrayOf(6f, 4f), 0f)
            }
        }

        doc.shapes.forEach { shape ->
            canvas.save()
            canvas.translate(ox, oy)
            canvas.scale(scale, scale)
            canvas.translate(shape.transform.tx, shape.transform.ty)
            canvas.scale(shape.transform.sx, shape.transform.sy)
            if (shape.transform.rotDeg != 0f) {
                canvas.rotate(shape.transform.rotDeg, shape.transform.rotCx, shape.transform.rotCy)
            }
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
                        if (shape.style.markerEnd) {
                            drawArrowHead(canvas, shape.x2, shape.y2, atan2((shape.y2 - shape.y1).toDouble(), (shape.x2 - shape.x1).toDouble()), 8f, it)
                        }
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

    /** 7. Mermaid / Graphviz DOT 渲染（流程图、时序图、状态图、饼图、甘特图、类图/ER、思维导图、时间线、XY 图） */
    fun renderGraph(res: GraphDiagram.Result, color: Int, viewportPx: Int = 360): Bitmap = when (res) {
        is GraphDiagram.Result.Flow -> renderFlow(res, color)
        is GraphDiagram.Result.Sequence -> renderSequence(res, color)
        is GraphDiagram.Result.Pie -> renderPie(res.title, res.slices, color)
        is GraphDiagram.Result.Gantt -> renderGantt(res, color)
        is GraphDiagram.Result.ClassGraph -> renderClassGraph(res, color)
        is GraphDiagram.Result.Mindmap -> renderMindmap(res, color)
        is GraphDiagram.Result.Timeline -> renderTimeline(res, color)
        is GraphDiagram.Result.Chart -> renderChart(res.chart, color, viewportPx) ?: safeBitmap(160, 120)
    }

    private fun renderGantt(g: GraphDiagram.Result.Gantt, color: Int): Bitmap {
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; textSize = 13f }
        val maxLblW = g.tasks.maxOfOrNull { labelPaint.measureText(it.label) }?.coerceIn(72f, 150f) ?: 96f
        val leftCol = maxLblW + 16f
        val chartW = 240f
        val padR = 20f
        val hasTitle = g.title.isNotBlank()
        var rows = 0
        var lastSec = ""
        for (t in g.tasks) {
            if (t.section.isNotBlank() && t.section != lastSec) { rows++; lastSec = t.section }
            rows++
        }
        val rowH = 28f
        val topY = (if (hasTitle) 28f else 8f) + 22f
        val w = (leftCol + chartW + padR).toInt().coerceIn(280, MAX_W)
        val h = (topY + rows * rowH + 18f).toInt().coerceIn(130, MAX_H)
        val bmp = safeBitmap(w, h)
        val canvas = Canvas(bmp)

        val titlePaint = Paint(labelPaint).apply { textSize = 15f; isFakeBoldText = true; textAlign = Paint.Align.CENTER }
        if (hasTitle) canvas.drawText(g.title, w / 2f, 20f, titlePaint)

        val maxDay = g.tasks.maxOf { it.endDay }.coerceAtLeast(1f)
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = withAlpha(color, 55)
            strokeWidth = 1f
        }
        val tickPaint = Paint(labelPaint).apply { this.color = withAlpha(color, 180); textSize = 11f; textAlign = Paint.Align.CENTER }
        val ticks = 4
        for (k in 0..ticks) {
            val gx = leftCol + chartW * k / ticks
            canvas.drawLine(gx, topY - 4f, gx, h - 10f, gridPaint)
            val d = (maxDay * k / ticks)
            val lbl = if (k == 0 && g.baseDateLabel.isNotBlank()) g.baseDateLabel.takeLast(5) else "+${shortNum(d)}d"
            canvas.drawText(lbl, gx, topY - 8f, tickPaint)
        }

        val secPaint = Paint(labelPaint).apply { this.color = seriesPalette[0]; isFakeBoldText = true; textSize = 12f }
        val barFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        var curY = topY
        lastSec = ""
        g.tasks.forEachIndexed { idx, t ->
            if (t.section.isNotBlank() && t.section != lastSec) {
                lastSec = t.section
                canvas.drawText("▪ ${t.section}", 8f, curY + 18f, secPaint)
                curY += rowH
            }
            canvas.drawText(ellipsize(t.label, labelPaint, leftCol - 12f), 8f, curY + 18f, labelPaint)
            val sx = leftCol + (t.startDay / maxDay) * chartW
            val ex = leftCol + (t.endDay / maxDay) * chartW
            barFill.color = when (t.status) {
                "done" -> 0xFF2ECC71.toInt()
                "crit" -> 0xFFE74C3C.toInt()
                "active" -> 0xFFF39C12.toInt()
                else -> seriesPalette[idx % seriesPalette.size]
            }
            if (t.status == "milestone") {
                val cy = curY + 13f
                val d = Path().apply {
                    moveTo(sx, cy - 7f); lineTo(sx + 7f, cy); lineTo(sx, cy + 7f); lineTo(sx - 7f, cy); close()
                }
                canvas.drawPath(d, barFill)
            } else {
                canvas.drawRoundRect(sx, curY + 5f, maxOf(ex, sx + 10f), curY + 21f, 5f, 5f, barFill)
            }
            curY += rowH
        }
        return bmp
    }

    private fun renderClassGraph(cg: GraphDiagram.Result.ClassGraph, color: Int): Bitmap {
        val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; textSize = 14f; isFakeBoldText = true; textAlign = Paint.Align.CENTER }
        val itemPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = withAlpha(color, 230); textSize = 12f; textAlign = Paint.Align.LEFT }
        val stereoPaint = Paint(itemPaint).apply { textSize = 10.5f; textAlign = Paint.Align.CENTER; this.color = withAlpha(color, 175) }

        data class Box(val cls: GraphDiagram.UmlClass, val x: Float, val y: Float, val w: Float, val h: Float)

        // 先测每个类框尺寸
        val lineH = 17f
        val sizes = cg.classes.associate { cls ->
            val maxTextW = maxOf(
                headPaint.measureText(cls.name),
                if (cls.stereotype.isNotEmpty()) stereoPaint.measureText(cls.stereotype) else 0f,
                cls.fields.maxOfOrNull { itemPaint.measureText(it) } ?: 0f,
                cls.methods.maxOfOrNull { itemPaint.measureText(it) } ?: 0f,
            )
            val bw = (maxTextW + 24f).coerceIn(96f, 220f)
            val headerH = if (cls.stereotype.isNotEmpty()) 36f else 26f
            val fieldH = if (cls.fields.isEmpty()) 0f else cls.fields.size * lineH + 10f
            val methodH = if (cls.methods.isEmpty()) 0f else cls.methods.size * lineH + 10f
            cls.name to (bw to (headerH + fieldH + methodH).coerceAtLeast(36f))
        }

        // 每行最多排 2 个类（或有继承关系时按拓扑分层）
        val colsPerRow = if (cg.classes.size <= 2) cg.classes.size.coerceAtLeast(1) else 2
        val gapX = 36f; val gapY = 44f; val pad = 20f
        val boxes = LinkedHashMap<String, Box>()
        var curY = pad
        var maxRowW = 0f
        cg.classes.chunked(colsPerRow).forEach { row ->
            val rowW = row.sumOf { sizes[it.name]!!.first.toDouble() }.toFloat() + gapX * (row.size - 1)
            if (rowW > maxRowW) maxRowW = rowW
        }
        cg.classes.chunked(colsPerRow).forEach { row ->
            val rowW = row.sumOf { sizes[it.name]!!.first.toDouble() }.toFloat() + gapX * (row.size - 1)
            val rowH = row.maxOf { sizes[it.name]!!.second }
            var curX = pad + (maxRowW - rowW) / 2f
            row.forEach { cls ->
                val (bw, bh) = sizes[cls.name]!!
                boxes[cls.name] = Box(cls, curX + bw / 2f, curY + bh / 2f, bw, bh)
                curX += bw + gapX
            }
            curY += rowH + gapY
        }

        val rawW = (maxRowW + pad * 2).coerceAtLeast(180f)
        val rawH = (curY - gapY + pad).coerceAtLeast(120f)
        val scale = if (rawW > MAX_W || rawH > MAX_H) min(MAX_W / rawW, MAX_H / rawH) else 1f
        val bmp = safeBitmap((rawW * scale).toInt(), (rawH * scale).toInt())
        val canvas = Canvas(bmp)
        if (scale < 1f) canvas.scale(scale, scale)

        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; strokeWidth = 2f; style = Paint.Style.STROKE }
        val headFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = withAlpha(seriesPalette[0], if (isLightInk(color)) 55 else 35)
            style = Paint.Style.FILL
        }
        val boxFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = if (isLightInk(color)) 0xFF161D24.toInt() else 0xFFF4F7FA.toInt()
            style = Paint.Style.FILL
        }

        // 先画关系连线
        cg.relations.forEach { rel ->
            val a = boxes[rel.from] ?: return@forEach
            val b = boxes[rel.to] ?: return@forEach
            val dx = b.x - a.x; val dy = b.y - a.y
            val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(1f)
            val ux = dx / dist; val uy = dy / dist
            val offA = min(if (abs(ux) > 1e-4f) (a.w / 2f) / abs(ux) else 1e6f, if (abs(uy) > 1e-4f) (a.h / 2f) / abs(uy) else 1e6f)
            val offB = min(if (abs(ux) > 1e-4f) (b.w / 2f) / abs(ux) else 1e6f, if (abs(uy) > 1e-4f) (b.h / 2f) / abs(uy) else 1e6f)
            val sx = a.x + ux * offA; val sy = a.y + uy * offA
            val ex = b.x - ux * offB; val ey = b.y - uy * offB
            val ep = Paint(stroke).apply {
                if (rel.dashed) pathEffect = DashPathEffect(floatArrayOf(6f, 5f), 0f)
            }
            canvas.drawLine(sx, sy, ex, ey, ep)
            if (rel.symbol.startsWith("<")) {
                drawArrowHead(canvas, sx, sy, atan2((-dy).toDouble(), (-dx).toDouble()), 9f, ep)
            } else if (rel.symbol.endsWith(">")) {
                drawArrowHead(canvas, ex, ey, atan2(dy.toDouble(), dx.toDouble()), 9f, ep)
            }
            if (rel.label.isNotEmpty()) {
                val lblP = Paint(stereoPaint).apply { this.color = color }
                canvas.drawText(rel.label, (sx + ex) / 2f, (sy + ey) / 2f - 4f, lblP)
            }
        }

        // 再画每个类框
        boxes.values.forEach { b ->
            val l = b.x - b.w / 2f; val t = b.y - b.h / 2f
            val r = b.x + b.w / 2f; val bt = b.y + b.h / 2f
            val headerH = if (b.cls.stereotype.isNotEmpty()) 36f else 26f
            canvas.drawRoundRect(l, t, r, bt, 6f, 6f, boxFill)
            canvas.drawRoundRect(l, t, r, t + headerH, 6f, 6f, headFill)
            canvas.drawRoundRect(l, t, r, bt, 6f, 6f, stroke)
            if (b.cls.stereotype.isNotEmpty()) {
                canvas.drawText(b.cls.stereotype, b.x, t + 13f, stereoPaint)
                canvas.drawText(ellipsize(b.cls.name, headPaint, b.w - 10f), b.x, t + 29f, headPaint)
            } else {
                canvas.drawText(ellipsize(b.cls.name, headPaint, b.w - 10f), b.x, t + 18f, headPaint)
            }
            var y = t + headerH
            if (b.cls.fields.isNotEmpty()) {
                canvas.drawLine(l, y, r, y, stroke)
                y += 4f
                b.cls.fields.forEach { f ->
                    y += lineH
                    canvas.drawText(ellipsize(f, itemPaint, b.w - 14f), l + 8f, y - 3f, itemPaint)
                }
                y += 6f
            }
            if (b.cls.methods.isNotEmpty()) {
                canvas.drawLine(l, y, r, y, stroke)
                y += 4f
                b.cls.methods.forEach { m ->
                    y += lineH
                    canvas.drawText(ellipsize(m, itemPaint, b.w - 14f), l + 8f, y - 3f, itemPaint)
                }
            }
        }
        return bmp
    }

    private fun renderMindmap(mm: GraphDiagram.Result.Mindmap, color: Int): Bitmap {
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; textSize = 13f; textAlign = Paint.Align.CENTER }
        data class Placed(val text: String, val depth: Int, val x: Float, val y: Float, val w: Float, val h: Float, val parent: Placed?)
        val placed = ArrayList<Placed>()
        var leafRow = 0
        val rowH = 34f
        val colW = 128f

        fun visit(node: GraphDiagram.MindNode, depth: Int, parent: Placed?): Placed {
            val bw = (tp.measureText(node.text) + 20f).coerceIn(58f, 114f)
            val bh = 24f
            val x = 22f + depth * colW + bw / 2f
            val myY: Float
            val cur: Placed
            if (node.children.isEmpty()) {
                myY = 24f + leafRow * rowH
                leafRow++
                cur = Placed(node.text, depth, x, myY, bw, bh, parent)
                placed += cur
            } else {
                val startIdx = placed.size
                val placeholder = Placed(node.text, depth, x, 0f, bw, bh, parent)
                placed += placeholder
                val kids = node.children.map { visit(it, depth + 1, placeholder) }
                myY = (kids.first().y + kids.last().y) / 2f
                cur = placeholder.copy(y = myY)
                placed[startIdx] = cur
                // 更新子节点的父坐标引用
                for (idx in startIdx + 1 until placed.size) {
                    if (placed[idx].parent === placeholder) placed[idx] = placed[idx].copy(parent = cur)
                }
            }
            return cur
        }

        visit(mm.root, 0, null)
        val rawW = (placed.maxOf { it.x + it.w / 2f } + 24f).coerceAtLeast(180f)
        val rawH = (placed.maxOf { it.y + it.h / 2f } + 24f).coerceAtLeast(100f)
        val scale = if (rawW > MAX_W || rawH > MAX_H) min(MAX_W / rawW, MAX_H / rawH) else 1f
        val bmp = safeBitmap((rawW * scale).toInt(), (rawH * scale).toInt())
        val canvas = Canvas(bmp)
        if (scale < 1f) canvas.scale(scale, scale)

        val branchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f }
        val pillFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val pillStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.8f }
        val midY = (tp.ascent() + tp.descent()) / 2f

        placed.forEach { n ->
            val p = n.parent ?: return@forEach
            val sc = seriesPalette[n.depth % seriesPalette.size]
            branchPaint.color = withAlpha(sc, 190)
            val sx = p.x + p.w / 2f; val sy = p.y
            val ex = n.x - n.w / 2f; val ey = n.y
            val mx = (sx + ex) / 2f
            val path = Path().apply { moveTo(sx, sy); cubicTo(mx, sy, mx, ey, ex, ey) }
            canvas.drawPath(path, branchPaint)
        }
        placed.forEach { n ->
            val sc = seriesPalette[n.depth % seriesPalette.size]
            pillFill.color = withAlpha(sc, if (n.depth == 0) 85 else 45)
            pillStroke.color = sc
            canvas.drawRoundRect(n.x - n.w / 2f, n.y - n.h / 2f, n.x + n.w / 2f, n.y + n.h / 2f, 12f, 12f, pillFill)
            canvas.drawRoundRect(n.x - n.w / 2f, n.y - n.h / 2f, n.x + n.w / 2f, n.y + n.h / 2f, 12f, 12f, pillStroke)
            canvas.drawText(ellipsize(n.text, tp, n.w - 10f), n.x, n.y - midY, tp)
        }
        return bmp
    }

    private fun renderTimeline(tl: GraphDiagram.Result.Timeline, color: Int): Bitmap {
        val count = tl.periods.size.coerceAtLeast(1)
        val colW = 118f
        val maxEvents = tl.periods.maxOf { it.second.size }.coerceAtLeast(1)
        val hasTitle = tl.title.isNotBlank()
        val topY = if (hasTitle) 42f else 18f
        val w = (count * colW + 28f).toInt().coerceIn(220, MAX_W)
        val h = (topY + 46f + maxEvents * 34f + 16f).toInt().coerceIn(130, MAX_H)
        val bmp = safeBitmap(w, h)
        val canvas = Canvas(bmp)

        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; textSize = 13f; textAlign = Paint.Align.CENTER }
        if (hasTitle) {
            tp.isFakeBoldText = true; tp.textSize = 15f
            canvas.drawText(tl.title, w / 2f, 22f, tp)
            tp.isFakeBoldText = false; tp.textSize = 13f
        }
        val axisY = topY + 26f
        val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = withAlpha(color, 180); strokeWidth = 2.4f }
        canvas.drawLine(20f, axisY, w - 20f, axisY, axisPaint)
        val dotFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val cardFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val cardStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f }

        tl.periods.forEachIndexed { idx, (period, events) ->
            val cx = 14f + colW * (idx + 0.5f)
            val sc = seriesPalette[idx % seriesPalette.size]
            dotFill.color = sc
            canvas.drawCircle(cx, axisY, 6f, dotFill)
            tp.isFakeBoldText = true
            canvas.drawText(ellipsize(period, tp, colW - 8f), cx, axisY - 12f, tp)
            tp.isFakeBoldText = false
            events.forEachIndexed { ei, ev ->
                val cy = axisY + 26f + ei * 32f
                cardFill.color = withAlpha(sc, 40)
                cardStroke.color = withAlpha(sc, 180)
                canvas.drawRoundRect(cx - (colW - 14f) / 2f, cy - 12f, cx + (colW - 14f) / 2f, cy + 12f, 6f, 6f, cardFill)
                canvas.drawRoundRect(cx - (colW - 14f) / 2f, cy - 12f, cx + (colW - 14f) / 2f, cy + 12f, 6f, 6f, cardStroke)
                canvas.drawText(ellipsize(ev, tp, colW - 22f), cx, cy + 5f, tp)
            }
        }
        return bmp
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
