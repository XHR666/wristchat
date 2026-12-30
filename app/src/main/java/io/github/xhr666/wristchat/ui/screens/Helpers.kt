package io.github.xhr666.wristchat.ui.screens

import android.content.Context
import android.net.Uri
import io.github.xhr666.wristchat.data.Installer
import io.github.xhr666.wristchat.data.InstallerResult

private const val LICENSE_TEXT = """
本项目:MIT License
第三方组件:
- ZXing core (Apache-2.0)
- Markwon (Apache-2.0)
- JLatexMath (GPL-2.0 with linking exception; fonts OFL / Knuth)
- CN Wear Overlay (Apache-2.0) https://github.com/Star-ZER0/cnwearoverlay
- AndroidX / Jetpack Compose (Apache-2.0)
- kotlinx-coroutines (Apache-2.0)
"""

/** 安装结果:需要授权时把已下载的包带回去,授权返回后可自动继续安装 */
sealed class InstallOutcome {
    data class Done(val text: String) : InstallOutcome()
    data class NeedPermission(val apk: java.io.File) : InstallOutcome()
    data class Failed(val text: String) : InstallOutcome()
}

suspend fun installRelease(
    ctx: Context, repo: io.github.xhr666.wristchat.data.UpdateRepository, info: io.github.xhr666.wristchat.data.ReleaseInfo,
    onProgress: (Long, Long) -> Unit = { _, _ -> },
): InstallOutcome {
    val dir = java.io.File(ctx.cacheDir, "updates").apply { mkdirs() }
    val target = java.io.File(dir, info.apkName ?: "update.apk")
    val urls = io.github.xhr666.wristchat.data.UpdateTransfer.candidateUrls(info.apkUrl, info.apkApiUrl)
    // 只有本地文件大小完整且哈希通过才直接安装，防止无 sha256 时误装残包
    if (io.github.xhr666.wristchat.data.UpdateTransfer.isCompleteFile(target.length(), info.apkSize) &&
        repo.verifySha256(info.sha256, target, info.sha256ApiUrl)
    ) {
        return doInstall(ctx, target)
    }
    when (val dl = repo.downloadWithReason(urls, target, info.apkSize, onProgress)) {
        is io.github.xhr666.wristchat.data.DownloadResult.Ok -> Unit
        is io.github.xhr666.wristchat.data.DownloadResult.Failed -> {
            return InstallOutcome.Failed(
                if (target.exists() && target.length() > 0)
                    "下载中断(${dl.reason})\n已保留 ${target.length() / 1024}KB，下次点击可断点续传"
                else "下载失败(${dl.reason})\n请检查网络后重试"
            )
        }
    }
    if (!repo.verifySha256(info.sha256, target, info.sha256ApiUrl)) {
        // 多见于续传拼接出的坏包:删掉整包,干净重下一次(只重试一次)
        target.delete()
        val retry = repo.downloadWithReason(urls, target, info.apkSize, onProgress)
        val ok = retry is io.github.xhr666.wristchat.data.DownloadResult.Ok &&
            repo.verifySha256(info.sha256, target, info.sha256ApiUrl)
        if (!ok) {
            target.delete()
            val reason = (retry as? io.github.xhr666.wristchat.data.DownloadResult.Failed)?.reason ?: "SHA-256 校验不一致"
            return InstallOutcome.Failed("下载校验失败($reason)，请稍后再试")
        }
    }
    return doInstall(ctx, target)
}

suspend fun doInstall(ctx: Context, target: java.io.File): InstallOutcome {
    if (!Installer.canInstall(ctx)) return InstallOutcome.NeedPermission(target)
    // 优先通过系统安装器界面拉起确认框
    val err = Installer.launchSystemInstaller(ctx, target)
    return if (err == null) InstallOutcome.Done("已打开系统安装器,请在手表上确认安装")
    else InstallOutcome.Failed(err)
}

/** 更新弹窗里只显示简短说明:去 Markdown 标记,取前 3 行非空内容 */
fun shortNote(body: String): String =
    body.lineSequence()
        .map { it.trim().trimStart('#', '-', '*', ' ').replace("**", "").replace("`", "") }
        .filter { it.isNotBlank() }
        .take(3)
        .joinToString("\n")
        .take(160)

fun themeName(t: String) = when (t) { "light" -> "亮色"; "dark" -> "暗色"; else -> "AMOLED 纯黑" }
fun hashPin(pin: String, salt: String): String {
    val md = java.security.MessageDigest.getInstance("SHA-256")
    return md.digest("$salt:$pin".toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}
fun randomSalt(): String {
    val b = ByteArray(16); java.security.SecureRandom().nextBytes(b)
    return b.joinToString("") { "%02x".format(it) }
}
fun queryName(ctx: Context, uri: Uri): String? = runCatching {
    ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
        val i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
        if (i >= 0 && c.moveToFirst()) c.getString(i) else null
    }
}.getOrNull()

fun licenseText(): String = LICENSE_TEXT

/** 导出目标路径规范：确认弹窗展示的绝对路径与 MediaStore 写入的相对目录共享同一套生成规则。 */
object ExportTarget {
    const val PUBLIC_ROOT = "/storage/emulated/0"

    fun todayDay(): String = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
    fun nowStamp(): String = java.text.SimpleDateFormat("HHmmss", java.util.Locale.US).format(java.util.Date())

    fun relativeDir(day: String): String = "Download/WristChat/$day"

    fun sessionsFileName(stamp: String): String = "$stamp-sessions.json"

    fun sessionsPath(day: String, stamp: String): String =
        "$PUBLIC_ROOT/${relativeDir(day)}/${sessionsFileName(stamp)}"

    fun logsDirPath(day: String): String =
        "$PUBLIC_ROOT/${relativeDir(day)}/"

    fun confirmMessage(absPath: String, summary: String): String =
        "即将导出$summary 到以下路径：\n$absPath\n\n确认继续导出？"
}

fun exportText(
    ctx: Context,
    name: String,
    text: String,
    day: String = ExportTarget.todayDay(),
    stamp: String = ExportTarget.nowStamp(),
): String {
    return try {
        val rel = ExportTarget.relativeDir(day)
        val fileName = "$stamp-$name"
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "application/json")
            put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, rel)
        }
        val uri = ctx.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: return "导出失败"
        ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
        "已导出到：\n${ExportTarget.PUBLIC_ROOT}/$rel/$fileName"
    } catch (e: Exception) {
        "导出失败"
    }
}

/**
 * 导出日志与会话自检到公共 Download/WristChat/<当天日期>/<时间>-*.txt
 * 上限 50 个文件:超出后删除最久的一个
 */
fun exportLogs(
    ctx: Context,
    day: String = ExportTarget.todayDay(),
    stamp: String = ExportTarget.nowStamp(),
): String {
    val app = ctx.applicationContext as? io.github.xhr666.wristchat.WristChatApp ?: return "导出失败:上下文异常"
    val rel = ExportTarget.relativeDir(day)
    val items = listOf(
        "crash.log" to app.crashLogText(),
        "anr.log" to app.anrLogText(),
        "app.log" to io.github.xhr666.wristchat.data.AppLog.read(),
        "sessions-check.txt" to sessionSelfCheck(ctx),
    )
    return try {
        val resolver = ctx.contentResolver
        var n = 0
        for ((name, text) in items) {
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "$stamp-$name.txt")
                put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, rel)
            }
            val uri = resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: continue
            resolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            n++
        }
        val removed = trimOldExports(ctx, keep = 50)
        "已导出 $n 个文件到：\n${ExportTarget.logsDirPath(day)}" + if (removed > 0) "\n(已清理 $removed 个旧文件)" else ""
    } catch (e: Exception) { "导出失败:${e.message}" }
}

/** 保留最近 keep 个导出文件,删除更早的 */
private fun trimOldExports(ctx: Context, keep: Int): Int {
    return try {
        val col = android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val proj = arrayOf(android.provider.MediaStore.MediaColumns._ID, android.provider.MediaStore.MediaColumns.DATE_ADDED)
        val sel = "${android.provider.MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
        val args = arrayOf("Download/WristChat%")
        val rows = mutableListOf<Pair<Long, Long>>()
        ctx.contentResolver.query(col, proj, sel, args, "${android.provider.MediaStore.MediaColumns.DATE_ADDED} ASC")?.use { cur ->
            val idCol = cur.getColumnIndexOrThrow(android.provider.MediaStore.MediaColumns._ID)
            val dCol = cur.getColumnIndexOrThrow(android.provider.MediaStore.MediaColumns.DATE_ADDED)
            while (cur.moveToNext()) rows.add(cur.getLong(idCol) to cur.getLong(dCol))
        }
        var removed = 0
        val excess = rows.size - keep
        if (excess > 0) {
            for (i in 0 until excess) {
                runCatching {
                    ctx.contentResolver.delete(col,
                        "${android.provider.MediaStore.MediaColumns._ID}=?",
                        arrayOf(rows[i].first.toString()))
                }
                removed++
            }
        }
        removed
    } catch (e: Exception) { 0 }
}

/** 会话自检:磁盘上到底有哪些会话文件、能不能解析(排查"会话不显示") */
fun sessionSelfCheck(ctx: Context): String {
    val dir = java.io.File(ctx.filesDir, "sessions")
    val files = dir.listFiles()?.sortedByDescending { it.lastModified() } ?: emptyList()
    val sb = StringBuilder()
    sb.append("文件数: ").append(files.size).append("\n\n")
    var ok = 0
    files.take(30).forEach { f ->
        val parsed = try {
            val o = org.json.JSONObject(f.readText())
            val n = org.json.JSONArray(o.optString("messages", "[]")).length()
            ok++
            "OK msgs=$n"
        } catch (e: Exception) {
            "BAD ${e.javaClass.simpleName}"
        }
        sb.append(f.name).append("  ").append(f.length()).append("B  ").append(parsed).append('\n')
    }
    sb.append("\n可解析: ").append(ok).append(" / ").append(files.size)
    return sb.toString()
}
