package io.github.xhr666.wristchat.data

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/** 轻量运行日志(异步单线程落盘到 filesDir/app.log,避免主线程 UI 事件写盘卡顿) */
object AppLog {
    @Volatile private var ctx: Context? = null
    private val lock = Any()
    private val writer = Executors.newSingleThreadExecutor { r ->
        Thread(r, "app-log-io").apply { isDaemon = true }
    }

    fun init(context: Context) { ctx = context.applicationContext }

    /** 写入日志前统一脱敏密钥、Bearer 令牌与同步 PIN。 */
    fun sanitize(msg: String): String = msg
        .replace(Regex("sk-[A-Za-z0-9_\\-]{6,}"), "sk-***")
        .replace(Regex("(?i)bearer\\s+\\S+"), "Bearer ***")
        .replace(Regex("(?i)(pin=)[^&\\s]+"), "$1***")
        .take(400)

    fun i(tag: String, msg: String) {
        val c = ctx ?: return
        val safe = sanitize(msg)
        val line = "${SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())} [$tag] $safe\n"
        runCatching {
            writer.execute {
                synchronized(lock) {
                    try {
                        val f = File(c.filesDir, "app.log")
                        f.appendText(line)
                        if (f.length() > 100_000) f.writeText(f.readText().takeLast(80_000))
                    } catch (_: Exception) {}
                }
            }
        }
    }

    fun read(maxChars: Int = 20_000): String {
        val c = ctx ?: return "(未初始化)"
        synchronized(lock) {
            val f = File(c.filesDir, "app.log")
            return if (f.exists()) f.readText().takeLast(maxChars.coerceAtLeast(1000)).ifBlank { "(空)" } else "(无日志)"
        }
    }
}
