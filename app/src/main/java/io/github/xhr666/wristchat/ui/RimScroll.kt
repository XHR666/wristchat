package io.github.xhr666.wristchat.ui

/**
 * 右侧短弧。几何跟腕上星语 y.p.onDraw 一致:
 * 0° 在 3 点钟,顺时针为正;轨道从 -22° 扫 44°,贴着圆边。
 * 滑块长度 = 可见像素 / 内容总高,位置 = 已滚像素 / 可滚像素。
 * 内容没有高出视口就不画。不能用「条目数 ≤ 可见条数」来判断,一条比屏幕高的消息会被当成不用滑。
 */
object RimScroll {
    const val TRACK_START = -22f
    const val TRACK_SWEEP = 44f
    const val TRACK_COLOR = 0xFF46464A
    const val THUMB_COLOR = 0xFFD7DCE1

    fun thumb(progress: Float, visibleRatio: Float): Pair<Float, Float> {
        val p = progress.coerceIn(0f, 1f)
        val len = (visibleRatio.coerceIn(0f, 1f) * TRACK_SWEEP).coerceIn(7f, TRACK_SWEEP)
        val start = (TRACK_SWEEP - len) * p + TRACK_START
        return start to len
    }

    /**
     * 与 y.p 相同:extent≤0 或 range≤extent 时不画。
     * fromEnd 用于倒序列表(聊天最新一条在下):滚动偏移为 0 时滑块在轨道下端。
     */
    fun fromScroll(offset: Float, extent: Float, range: Float, fromEnd: Boolean = false): Pair<Float, Float>? {
        if (extent <= 0f || range <= extent) return null
        val visible = (extent / range).coerceIn(0f, 1f)
        var p = (offset / (range - extent)).coerceIn(0f, 1f)
        if (fromEnd) p = 1f - p
        return thumb(p, visible)
    }

    /**
     * 用第一条可见项的高度估算整列。滚动中不要改用「当前可见项的平均高度」,
     * 平均高度每帧都在变,滑块下半段就会闪。
     * 返回 offset, extent, range。
     */
    fun metrics(
        index: Int,
        scrollOffset: Int,
        itemSize: Int,
        total: Int,
        viewport: Int,
        beforePad: Int,
        afterPad: Int,
        spacing: Int,
    ): Triple<Float, Float, Float>? {
        if (total <= 0 || itemSize <= 0 || viewport <= 0) return null
        val stride = itemSize.toFloat() + spacing
        val range = total * itemSize.toFloat() + (total - 1).coerceAtLeast(0) * spacing + beforePad + afterPad
        val offset = index * stride + scrollOffset
        return Triple(offset.coerceAtLeast(0f), viewport.toFloat(), range)
    }

    /**
     * 用「第几条 / 一共几条」算位置，不用整列平均高度。
     * 平均高度随滚进的消息变，白条会跳，整段弧也会灭一下再出现。
     */
    fun place(
        index: Int,
        offset: Int,
        itemSize: Int,
        total: Int,
        visibleCount: Int,
        fromEnd: Boolean,
    ): Pair<Float, Float>? {
        if (total <= 0 || visibleCount < 0) return null
        // 长度固定。用「当前看见几条」当长度时，表冠一滚看见的条数就变，白条会越来越短，再一帧一帧地闪。
        val into = if (itemSize <= 0) 0f else (offset.toFloat() / itemSize).coerceIn(0f, 1f)
        val maxIndex = (total - 1).coerceAtLeast(1)
        var p = ((index.coerceAtLeast(0) + into) / maxIndex).coerceIn(0f, 1f)
        if (fromEnd) p = 1f - p
        val len = 16f
        val start = (TRACK_SWEEP - len) * p + TRACK_START
        return start to len
    }

    /** 角度变化不到 1.5° 就保持上一帧。避免下半段在两个位置之间来回闪。 */
    fun holdArc(prev: Pair<Float, Float>?, next: Pair<Float, Float>, slop: Float = 1.5f): Pair<Float, Float> {
        if (prev == null) return next
        val sameStart = kotlin.math.abs(prev.first - next.first) < slop
        val sameSweep = kotlin.math.abs(prev.second - next.second) < slop
        return if (sameStart && sameSweep) prev else next
    }
}
