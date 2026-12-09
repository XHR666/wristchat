package io.github.xhr666.wristchat.ui

/**
 * 冷启动后的前几帧只留当前页。
 * 邻页等首帧画完再预创建，这样第一次左右滑不用在手指按着时才去 new 那一页。
 * 滑动中已经露出来的页必须有内容，不能空成黑屏。
 */
object PageWarm {
    fun neighborCount(firstFramesDone: Boolean): Int = if (firstFramesDone) 1 else 0

    /** 翻页动画不要拖太长，手指松开后页面应很快停住。 */
    fun snapMs(): Int = 180
}
