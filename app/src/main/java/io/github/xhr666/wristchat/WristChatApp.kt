package io.github.xhr666.wristchat

import android.app.Application
import io.github.xhr666.wristchat.data.SettingsStore
import io.github.xhr666.wristchat.data.UpdateApk
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class WristChatApp : Application() {
    lateinit var settings: SettingsStore
        private set

    override fun onCreate() {
        super.onCreate()
        // 延后清理旧安装包，避免冷启动与首次左右滑动时在后台解析 APK 抢占 CPU
        runCatching {
            Thread({
                try {
                    Thread.sleep(5000)
                } catch (_: InterruptedException) {
                    return@Thread
                }
                val installed = if (android.os.Build.VERSION.SDK_INT >= 28) {
                    packageManager.getPackageInfo(packageName, 0).longVersionCode
                } else {
                    @Suppress("DEPRECATION")
                    packageManager.getPackageInfo(packageName, 0).versionCode.toLong()
                }
                java.io.File(cacheDir, "updates").listFiles()?.forEach { f ->
                    if (!f.name.endsWith(".apk", true)) {
                        if (f.name.endsWith(".apk.sha256", true)) f.delete()
                        return@forEach
                    }
                    val info = packageManager.getPackageArchiveInfo(f.absolutePath, 0)
                    val code = if (info == null) Long.MAX_VALUE
                    else if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode
                    else {
                        @Suppress("DEPRECATION")
                        info.versionCode.toLong()
                    }
                    if (!UpdateApk.newerThanInstalled(code, installed)) f.delete()
                }
            }, "apk-cleanup").apply { isDaemon = true; start() }
        }
        settings = SettingsStore.newInstance(this)
        // 仅在版本变化时于后台同步写入版本号，避免每次冷启动在主线程执行 SharedPreferences.commit() 落盘卡顿
        if (settings.versionName != BuildConfig.VERSION_NAME) {
            Thread({ settings.versionName = BuildConfig.VERSION_NAME }, "ver-sync").apply {
                isDaemon = true
                start()
            }
        }
        // 旧模型名已下线(请求会被自动路由到 V4.1-Flash),统一改成新名 deepseek-flash
        if (settings.model.trim().lowercase() in setOf("deepseek-v4-flash", "deepseek-v4-flash-vision-exp")) {
            Thread({ settings.model = "deepseek-flash" }, "model-migrate").apply {
                isDaemon = true
                start()
            }
        }
        installCrashLog()
        installAnrWatchdog()
        io.github.xhr666.wristchat.data.AppLog.init(this)
    }

    /** 主线程心跳监视:卡死超过阈值时把主线程栈写入 filesDir/anr.log(诊断整表卡死) */
    @Volatile
    private var mainTick = System.currentTimeMillis()

    /** 应用是否在前台:后台/息屏时挂起看门狗线程与心跳，零后台唤醒省电 */
    @Volatile
    var appVisible = false
    private val watchLock = Object()
    private var visibleBeater: (() -> Unit)? = null
    private var hiddenStopper: (() -> Unit)? = null

    /** Activity 回到前台时调用:恢复主线程心跳与看门狗监视 */
    fun onBecameVisible() {
        mainTick = System.currentTimeMillis()
        appVisible = true
        visibleBeater?.invoke()
        synchronized(watchLock) { watchLock.notifyAll() }
    }

    /** Activity 退到后台时调用:停止主线程心跳，看门狗自然进入 wait() 不再唤醒 CPU */
    fun onBecameHidden() {
        appVisible = false
        hiddenStopper?.invoke()
    }

    private fun installAnrWatchdog() {
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        val t = Thread {
            while (true) {
                try {
                    synchronized(watchLock) {
                        while (!appVisible) {
                            watchLock.wait()
                        }
                    }
                    Thread.sleep(4000)
                    if (!appVisible) continue
                    val stuckMs = System.currentTimeMillis() - mainTick
                    if (stuckMs > 8000) {
                        mainTick = System.currentTimeMillis() // 防重复刷
                        val sb = StringBuilder()
                        sb.append("=== ANR suspected, main stuck ~").append(stuckMs).append("ms | ")
                            .append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()))
                            .append(" | v").append(BuildConfig.VERSION_NAME).append('\n')
                        Thread.getAllStackTraces().forEach { (thread, st) ->
                            if (thread.name == "main") {
                                sb.append("main stack:\n")
                                st.take(40).forEach { sb.append("    at ").append(it).append('\n') }
                            }
                        }
                        val anr = File(filesDir, "anr.log")
                        anr.appendText(sb.toString())
                        if (anr.length() > 100_000) anr.writeText(anr.readText().takeLast(90_000))
                    }
                } catch (e: InterruptedException) {
                    return@Thread
                } catch (e: Exception) {
                    // 忽略
                }
            }
        }
        t.isDaemon = true
        t.start()
        val beat = object : Runnable {
            override fun run() {
                mainTick = System.currentTimeMillis()
                if (appVisible) mainHandler.postDelayed(this, 2000)
            }
        }
        visibleBeater = {
            mainHandler.removeCallbacks(beat)
            if (appVisible) mainHandler.post(beat)
        }
        hiddenStopper = { mainHandler.removeCallbacks(beat) }
        if (appVisible) mainHandler.post(beat)
    }

    /** 未捕获异常写入 filesDir/crash.log(设置→关于→查看崩溃日志) */
    private fun installCrashLog() {
        // 关键:必须在"安装之前"捕获上一个处理器。
        // 之前写在处理器内部调 getDefaultUncaughtExceptionHandler(),拿到的就是它自己 →
        // 自己调自己无限递归(ANR 日志里 m1.c.uncaughtException 几十层),主线程被占死、整表卡顿后崩溃。
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        val handling = java.util.concurrent.atomic.AtomicBoolean(false)
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            if (!handling.compareAndSet(false, true)) return@setDefaultUncaughtExceptionHandler // 防重入
            try {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                val log = File(filesDir, "crash.log")
                val entry = buildString {
                    append("=== ")
                    append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()))
                    append(" | thread=").append(thread.name).append(" | v").append(BuildConfig.VERSION_NAME).append('\n')
                    append(sw.toString()).append('\n')
                }
                log.appendText(entry)
                if (log.length() > 100_000) {
                    log.writeText(log.readText().takeLast(90_000))
                }
            } catch (e: Throwable) {
                // 记录失败也不能影响后续处理
            }
            // 交给系统默认处理器(保证闪退提示仍在);绝不再回调自己
            try { prev?.uncaughtException(thread, throwable) } catch (e: Throwable) {}
        }
    }

    fun crashLogText(): String {
        val f = File(filesDir, "crash.log")
        return if (f.exists()) f.readText().ifBlank { "(空)" } else "(无崩溃记录)"
    }

    /** ANR/卡死堆栈(看门狗写入);查看崩溃日志卡死时可看这个定位主线程 */
    fun anrLogText(): String {
        val f = File(filesDir, "anr.log")
        return if (f.exists()) f.readText().ifBlank { "(空)" } else "(无 ANR 记录)"
    }
}
