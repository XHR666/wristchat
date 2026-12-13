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
 * 圆屏安全区计算(233dp 圆,density 2.0):
 * 圆方程 x² + y² = r²,在离圆心 dy 处,可见半宽 = sqrt(r² - dy²),
 * 水平安全缩进 = r - halfW。同一高度的内容缩进 inset 后即不被圆边裁切。
 */
object RoundInsets {

    /** 圆屏内容顶边:直径的 12%(heybox Lite 的圆屏页边)。 */
    fun topPad(diameter: Float): Float = diameter * 0.12f

    /** 圆屏内容底边:直径的 8%。 */
    fun bottomPad(diameter: Float): Float = diameter * 0.08f

    /**
     * 在距顶部 y 处,内容左右要收进圆里的距离。
     * 半径按宽高里较小的一边,和手表的圆屏一致。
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
     * 宽度由更靠近圆边的那一条边决定，两端才落在圆上，而不是整页缩成一个内接矩形。
     * 屏幕中间的弦更宽，弧和矩形之间的区域可以显示内容。
     */
    fun barInset(diameter: Float, itemTop: Float, itemBottom: Float): Float {
        if (diameter <= 0f) return 0f
        val top = chordInset(diameter, diameter, itemTop.coerceIn(0f, diameter))
        val bottom = chordInset(diameter, diameter, itemBottom.coerceIn(0f, diameter))
        return maxOf(top, bottom)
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
