package io.github.xhr666.wristchat.ui

/**
 * 弹窗高度要先扣掉标题和底部按钮。内容区写死 `dialog - 96` 时，
 * 标题换行会把「下载 / 取消」挤出圆角裁切。
 */
object DialogFit {
    fun contentMax(dialogMax: Float, titleDp: Float, actionDp: Float, padDp: Float): Float =
        (dialogMax - padDp - titleDp - actionDp).coerceAtLeast(28f)
}
