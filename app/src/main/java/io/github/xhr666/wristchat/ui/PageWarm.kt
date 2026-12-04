package io.github.xhr666.wristchat.ui

/**
 * 冷启动后第一次左右滑时，邻页如果在手指还按着的时候创建，主线程会卡。
 * 只有已经停稳的那一页才创建内容。滑的过程中新页先空着。
 */
object PageWarm {
    fun showContent(page: Int, settled: Int): Boolean = page == settled
}
