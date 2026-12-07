package io.github.xhr666.wristchat.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 消息下方的日期和时间。0 表示这条没有时间。 */
object MessageStamp {
    fun text(ts: Long): String {
        if (ts <= 0L) return ""
        return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(ts))
    }
}
