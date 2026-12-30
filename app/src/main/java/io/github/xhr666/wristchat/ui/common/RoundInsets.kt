package io.github.xhr666.wristchat.ui.common

import android.view.View
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

object PinInput {
    fun clamp(raw: String, digits: Int = 4): String =
        raw.filter { it.isDigit() }.take(digits.coerceAtLeast(0))
}

/**
 * 圆屏安全区计算：
 * 圆方程 x² + y² = r²，在离圆心 dy 处可见半宽 = sqrt(r² - dy²)，
 * 水平安全缩进 = r - halfW。同一高度的内容缩进 inset 后即不被圆边裁切。
 */
object RoundInsets {

    data class RoundDialogMetrics(
        val topPad: Float,
        val titleInset: Float,
        val bodyInset: Float,
        val bottomPad: Float,
        val actionInset: Float,
    )

    /** 圆屏内容顶边：直径的 12%。 */
    fun topPad(diameter: Float): Float = diameter * 0.12f

    /** 圆屏内容底边：直径的 8%。 */
    fun bottomPad(diameter: Float): Float = diameter * 0.08f

    /**
     * 在距顶部 y 处，内容左右要收进圆里的距离。
     * 半径按宽高里较小的一边，和手表的圆屏一致。
     */
    fun chordInset(containerW: Float, containerH: Float, yFromTop: Float): Float {
        val r = min(containerW, containerH) / 2f
        if (r <= 0f) return 0f
        val dy = abs(yFromTop - containerH / 2f)
        if (dy >= r) return r
        val halfW = sqrt(r * r - dy * dy)
        return (r - halfW).coerceAtLeast(0f)
    }

    /**
     * 键盘把输入框压矮之后，底部留白不能超过「还能放下一行」的空间。
     * 高度还是 0 时先用想要的留白，等测量完再收。
     */
    fun editorBottomPad(viewHeightPx: Int, topPx: Int, wantedBottomPx: Int, linePx: Int): Int {
        if (viewHeightPx <= 0) return wantedBottomPx
        val room = viewHeightPx - topPx - linePx.coerceAtLeast(1)
        return wantedBottomPx.coerceAtMost(room.coerceAtLeast(0))
    }

    /**
     * 长条在某一高度上的左右留白。
     * 宽度由更靠近圆边的那一条边决定，两端才落在圆内，而不是整页缩成一个内接矩形。
     */
    fun barInset(diameter: Float, itemTop: Float, itemBottom: Float): Float {
        if (diameter <= 0f) return 0f
        val top = chordInset(diameter, diameter, itemTop.coerceIn(0f, diameter))
        val bottom = chordInset(diameter, diameter, itemBottom.coerceIn(0f, diameter))
        return maxOf(top, bottom)
    }

    /** 顶栏安全水平内缩：同时覆盖顶栏上沿与下沿，避免标题和返回按钮被上圆弧裁切。 */
    fun headerInset(diameter: Float, topPad: Float, headerHeight: Float): Float {
        if (diameter <= 0f) return 0f
        val yTop = (topPad + 4f).coerceIn(0f, diameter)
        val yBottom = (topPad + headerHeight - 4f).coerceIn(yTop, diameter)
        return barInset(diameter, yTop, yBottom)
    }

    /** 底栏安全水平内缩：按底栏下沿圆弧计算，确保输入条与底部按钮不被下圆弧切角。 */
    fun bottomBarInset(diameter: Float, bottomMargin: Float, barHeight: Float): Float {
        if (diameter <= 0f) return 0f
        val yBottom = (diameter - bottomMargin - 4f).coerceIn(0f, diameter)
        val yTop = (diameter - bottomMargin - barHeight).coerceIn(0f, yBottom)
        return barInset(diameter, yTop, yBottom) + 2f
    }

    /**
     * 底部悬浮圆角胶囊的最大安全宽度：按圆方程精确保证胶囊左右半圆端帽最远点落在 (R - safetyMargin) 内，
     * 避免圆屏底弧切掉胶囊两端圆角。
     */
    fun floatingPillWidth(
        diameter: Float,
        pillHeight: Float,
        bottomMargin: Float,
        safetyMargin: Float = 5f,
    ): Float {
        if (diameter <= 0f) return 0f
        val r = diameter / 2f
        val capR = (pillHeight / 2f).coerceAtLeast(1f)
        val dy = r - bottomMargin - capR
        val safeR = (r - safetyMargin - capR).coerceAtLeast(0f)
        if (dy >= safeR) return (capR * 2f).coerceAtMost(diameter * 0.55f)
        val halfStraight = sqrt((safeR * safeR - dy * dy).coerceAtLeast(0f))
        return ((halfStraight + capR) * 2f).coerceIn(capR * 2f, diameter - safetyMargin * 2f)
    }

    /** 全圆弹窗几何：标题贴上弧、正文充分利用中段弦宽、操作按钮贴下弧，不再在圆屏里套方块。 */
    fun roundDialogLayout(diameter: Float): RoundDialogMetrics {
        if (diameter <= 0f) return RoundDialogMetrics(0f, 0f, 0f, 0f, 0f)
        val top = diameter * 0.085f
        val titleInset = barInset(diameter, top + 2f, top + 30f) + 4f
        val bodyInset = barInset(diameter, diameter * 0.24f, diameter * 0.76f) + 4f
        val bottom = diameter * 0.065f
        val actionInset = barInset(diameter, diameter - bottom - 36f, diameter - bottom - 4f) + 4f
        return RoundDialogMetrics(top, titleInset, bodyInset, bottom, actionInset)
    }

    /** 弹窗卡片的宽和高。卡片四角落在圆上，不再把矩形伸出圆外再靠圆角藏起来。 */
    fun dialogBox(diameter: Float, maxHeight: Float, widthCap: Float): Pair<Float, Float> {
        if (diameter <= 0f) return 0f to 0f
        val height = maxHeight.coerceIn(0f, diameter)
        val edge = ((diameter - height) / 2f).coerceAtLeast(0f)
        val inset = chordInset(diameter, diameter, edge)
        val width = (diameter - 2f * inset).coerceAtMost(widthCap).coerceAtLeast(0f)
        return width to height
    }

    /** 最后一行要能再往上滑进圆的宽处，不能停在和圆相切的那一行。 */
    fun bottomSlack(diameter: Float, viewBottomFromTop: Float): Float {
        val r = diameter / 2f
        val safe = r + r * 0.42f
        return (viewBottomFromTop - safe).coerceAtLeast(0f)
    }

    /** 计算某个垂直位置(距容器顶部的像素)所需的水平缩进(px) */
    fun horizontalInsetPx(container: View, centerYFromTopPx: Float): Int {
        val r = min(container.width, container.height) / 2f
        if (r <= 0f) return 0
        val dy = abs(centerYFromTopPx - container.height / 2f)
        if (dy >= r) return r.toInt()
        val halfW = sqrt(r * r - dy * dy)
        return (r - halfW).toInt()
    }
}
