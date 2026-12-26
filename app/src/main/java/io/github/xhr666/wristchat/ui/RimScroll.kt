package io.github.xhr666.wristchat.ui

/**
 * 右侧贴圆边短弧滚动条几何：
 * 0° 在 3 点钟，顺时针为正；轨道从 -22° 扫 44°，贴着圆边。
 * 滑块长度 = 可见像素 / 内容总高，位置 = 已滚像素 / 可滚像素。
 * 内容没有高出视口就不画；不能仅用条目数判断，单条超屏消息也需要显示滑块。
 */
object RimScroll {
    const val TRACK_START = -22f
    const val TRACK_SWEEP = 44f
    const val TRACK_COLOR = 0xFF46464A
    const val THUMB_COLOR = 0xFFD7DCE1

    data class Palette(val track: Long, val thumb: Long)

    /** 按主题亮度分离轨道与滑块配色：亮色用柔和半透明浅轨 + 深灰滑块，避免浅白滑块叠深色不透明底轨产生边缘黑缝与锯齿。 */
    fun palette(isLight: Boolean): Palette = if (isLight) {
        Palette(track = 0x26101418, thumb = 0xFF475361)
    } else {
        Palette(track = 0x38D7DCE1, thumb = 0xFFD7DCE1)
    }

    fun thumb(progress: Float, visibleRatio: Float): Pair<Float, Float> {
        val p = progress.coerceIn(0f, 1f)
        val len = (visibleRatio.coerceIn(0f, 1f) * TRACK_SWEEP).coerceIn(7f, TRACK_SWEEP)
        val start = (TRACK_SWEEP - len) * p + TRACK_START
        return start to len
    }

    /**
     * extent <= 0 或 range <= extent 时不画。
     * fromEnd 用于倒序列表（聊天最新一条在下）：滚动偏移为 0 时滑块在轨道下端。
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

    /**
     * 基于已测量的逐条像素高度计算连续无跳变滚动条：
     * 已知条目累加真实像素高度，未入屏条目按已知高度均值估算，跨短/长消息交界处完全连续。
     */
    fun fromKnownSizes(
        firstIndex: Int,
        firstOffset: Int,
        total: Int,
        viewport: Int,
        spacing: Int,
        beforePad: Int,
        afterPad: Int,
        knownSizes: Map<Int, Int>,
        fromEnd: Boolean,
        canScrollBackward: Boolean = true,
        canScrollForward: Boolean = true,
    ): Pair<Float, Float>? {
        if (total <= 0 || viewport <= 0) return null
        val positiveSizes = knownSizes.values.filter { it > 0 }
        val fallback = if (positiveSizes.isNotEmpty()) positiveSizes.average().toFloat() else 80f

        val safeIndex = firstIndex.coerceIn(0, total - 1)
        var offsetPx = 0f
        var rangePx = beforePad.toFloat() + afterPad.toFloat() + (total - 1).coerceAtLeast(0) * spacing.toFloat()
        for (i in 0 until total) {
            val h = knownSizes[i]?.takeIf { it > 0 }?.toFloat() ?: fallback
            rangePx += h
            if (i < safeIndex) {
                offsetPx += h + spacing.toFloat()
            }
        }
        val curSize = knownSizes[safeIndex]?.takeIf { it > 0 }?.toFloat() ?: fallback
        offsetPx += firstOffset.toFloat().coerceIn(0f, curSize)

        val scrollable = rangePx - viewport.toFloat()
        val canScroll = canScrollBackward || canScrollForward
        if (scrollable <= 1f && !canScroll) return null
        var p = when {
            !canScrollForward && canScrollBackward -> 1f
            !canScrollBackward && canScrollForward -> 0f
            scrollable <= 1f -> 0f
            else -> (offsetPx / scrollable).coerceIn(0f, 1f)
        }
        if (fromEnd) p = 1f - p
        // 使用固定弧长避免不同高度消息入屏时滑块长度本身抖动伸缩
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
