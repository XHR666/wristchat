package io.github.xhr666.wristchat.data

import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.SSLException

data class ReleaseInfo(
    val tagName: String,
    val versionCode: Long,
    val apkUrl: String?,
    val apkName: String?,
    val sha256: String?,
    val body: String,
    val apkApiUrl: String? = null,
    val apkSize: Long = 0L,
    val sha256ApiUrl: String? = null,
)

sealed class UpdateResult {
    data class Found(val info: ReleaseInfo) : UpdateResult()
    data class UpToDate(val latest: String) : UpdateResult()
    data class NoApk(val latest: String) : UpdateResult()
    data class Error(val message: String) : UpdateResult()
}

sealed class DownloadResult {
    object Ok : DownloadResult()
    data class Failed(val reason: String) : DownloadResult()
}

/**
 * 检查更新与下载安装单飞门控：
 * 防止检查弹窗出现前多次点击触发并发请求与叠层弹窗，也防止下载进行中重复发起写同一文件。
 */
class UpdateFlowGate {
    private enum class Phase { IDLE, CHECKING, PROMPTING, DOWNLOADING }

    private var phase: Phase = Phase.IDLE
    private var token: Long = 0L

    @Synchronized
    fun isBusy(): Boolean = phase != Phase.IDLE

    @Synchronized
    fun tryStartCheck(): Long {
        if (phase != Phase.IDLE) return -1L
        phase = Phase.CHECKING
        token += 1L
        return token
    }

    @Synchronized
    fun canShowResult(tok: Long): Boolean = phase == Phase.CHECKING && tok == token

    @Synchronized
    fun enterPrompt(tok: Long): Boolean {
        if (phase != Phase.CHECKING || tok != token) return false
        phase = Phase.PROMPTING
        return true
    }

    @Synchronized
    fun tryStartDownload(): Boolean {
        if (phase == Phase.DOWNLOADING) return false
        phase = Phase.DOWNLOADING
        return true
    }

    @Synchronized
    fun finish() {
        phase = Phase.IDLE
    }
}

/** 下载地址选择、重定向解析、断点偏移与错误归因的纯逻辑工具。 */
object UpdateTransfer {
    fun candidateUrls(browserUrl: String?, apiUrl: String?): List<String> =
        listOfNotNull(browserUrl?.trim()?.takeIf { it.isNotEmpty() }, apiUrl?.trim()?.takeIf { it.isNotEmpty() })
            .distinct()

    fun isGitHubApiUrl(url: String): Boolean = try {
        URL(url).host.equals("api.github.com", ignoreCase = true)
    } catch (_: Exception) {
        url.lowercase().startsWith("https://api.github.com/")
    }

    fun isRedirect(code: Int): Boolean = code == 301 || code == 302 || code == 303 || code == 307 || code == 308

    fun resolveRedirect(baseUrl: String, location: String): String =
        URL(URL(baseUrl), location.trim()).toString()

    fun resumeOffset(existingBytes: Long, expectedSize: Long, allowResume: Boolean): Long {
        if (!allowResume || existingBytes <= 0L) return 0L
        if (expectedSize > 0L && existingBytes >= expectedSize) return 0L
        return existingBytes
    }

    fun initialProgress(code: Int, existingBytes: Long, contentLength: Long): Pair<Long, Long> {
        return if (code == 206 && existingBytes > 0L) {
            val total = if (contentLength > 0L) existingBytes + contentLength else existingBytes
            existingBytes to total
        } else {
            0L to contentLength.coerceAtLeast(0L)
        }
    }

    fun isCompleteFile(actualSize: Long, expectedSize: Long): Boolean {
        if (actualSize <= 0L) return false
        if (expectedSize > 0L) return actualSize == expectedSize
        return true
    }

    fun describeHttpError(code: Int): String = when {
        code == 403 -> "访问被拒绝(HTTP 403)"
        code == 404 -> "安装包不存在(HTTP 404)"
        code == 416 -> "断点范围失效(HTTP 416)"
        code == 429 -> "请求过于频繁(HTTP 429)"
        code in 500..599 -> "服务器暂不可用(HTTP $code)"
        else -> "服务端返回 HTTP $code"
    }

    fun describeException(e: Throwable): String = when (e) {
        is SocketTimeoutException -> "连接或读取超时"
        is SSLException -> "SSL 安全连接失败"
        is UnknownHostException -> "域名解析失败，请检查网络"
        is ConnectException -> "无法连接下载服务器"
        is SocketException -> "连接被重置或中断"
        is IOException -> "网络读写异常(${e.message?.take(36) ?: e.javaClass.simpleName})"
        else -> e.message?.take(48) ?: e.javaClass.simpleName
    }
}

/** GitHub Releases 检查/下载(公开仓库,无需 token) */
class UpdateRepository(private val settings: SettingsStore) {

    private val liveConn = java.util.concurrent.atomic.AtomicReference<HttpURLConnection?>(null)

    /** 立刻断开正在进行的下载，让「连接中」也能取消。 */
    fun cancelDownload() {
        try { liveConn.getAndSet(null)?.disconnect() } catch (_: Exception) {}
    }

    suspend fun check(): UpdateResult {
        val owner = settings.repoOwner
        val repo = settings.repoName
        if (owner.isBlank() || repo.isBlank()) return UpdateResult.Error("未配置仓库")
        // 拉 releases 列表(含 prerelease,测试版也能检测),取语义版本最高的
        val url = "https://api.github.com/repos/$owner/$repo/releases?per_page=20"
        val (code, text) = try {
            Http.get(
                url,
                timeoutMs = 20000,
                extraHeaders = mapOf(
                    "User-Agent" to settings.userAgent.ifBlank { "WristChat" },
                    "Accept" to "application/vnd.github+json",
                ),
            )
        } catch (e: Exception) {
            return UpdateResult.Error("网络错误:${UpdateTransfer.describeException(e)}")
        }
        if (code == 404) return UpdateResult.Error("仓库或 Release 不存在")
        if (code !in 200..299) return UpdateResult.Error("检查失败(${UpdateTransfer.describeHttpError(code)})")
        val arr = try { JSONArray(text) } catch (e: Exception) { return UpdateResult.Error("响应解析失败") }
        if (arr.length() == 0) return UpdateResult.UpToDate("无发布")

        val currentKey = versionKey(settings.versionName)
        var best: JSONObject? = null
        var bestKey = 0L
        for (i in 0 until arr.length()) {
            val rel = arr.optJSONObject(i) ?: continue
            val key = versionKey(rel.optString("tag_name", "").removePrefix("v"))
            if (key > bestKey && key > currentKey) { bestKey = key; best = rel }
        }
        if (best == null) return UpdateResult.UpToDate("已是最新")

        val root = best!!
        val tag = root.optString("tag_name", "").removePrefix("v")

        // 必须有 APK 资产才算真更新
        val assets = root.optJSONArray("assets")
        var apkUrl: String? = null
        var apkApiUrl: String? = null
        var apkName: String? = null
        var apkSize = 0L
        if (assets != null) {
            // 先找 release 包;没有再退回任意 apk(避免装到 debug 包导致签名不匹配)
            val apkAssets = (0 until assets.length()).mapNotNull { assets.optJSONObject(it) }
                .filter { it.optString("name").endsWith(".apk", ignoreCase = true) }
            val pick = apkAssets.firstOrNull { it.optString("name").contains("release", true) }
                ?: apkAssets.firstOrNull()
            if (pick != null) {
                apkUrl = pick.optString("browser_download_url").takeIf { it.isNotBlank() }
                apkApiUrl = pick.optString("url").takeIf { it.isNotBlank() }
                apkName = pick.optString("name").takeIf { it.isNotBlank() }
                apkSize = pick.optLong("size", 0L)
            }
        }
        if (apkUrl == null && apkApiUrl == null) return UpdateResult.NoApk(tag)

        // sha256 资产(可选):必须与所选 APK 同名(apk + ".sha256"),否则不校验
        var sha: String? = null
        var shaApi: String? = null
        if (assets != null && apkName != null) {
            val want = "$apkName.sha256"
            for (i in 0 until assets.length()) {
                val a = assets.optJSONObject(i) ?: continue
                if (a.optString("name").equals(want, ignoreCase = true)) {
                    sha = a.optString("browser_download_url").takeIf { it.isNotBlank() }
                    shaApi = a.optString("url").takeIf { it.isNotBlank() }
                    break
                }
            }
        }

        return UpdateResult.Found(
            ReleaseInfo(
                tagName = root.optString("tag_name", tag),
                versionCode = bestKey,
                apkUrl = apkUrl,
                apkName = apkName,
                sha256 = sha,
                body = root.optString("body", ""),
                apkApiUrl = apkApiUrl,
                apkSize = apkSize,
                sha256ApiUrl = shaApi,
            )
        )
    }

    /** 兼容旧签名：单地址下载并返回是否成功。 */
    suspend fun download(url: String, target: File, onProgress: (Long, Long) -> Unit): Boolean =
        downloadWithReason(listOf(url), target, expectedSize = 0L, onProgress = onProgress) is DownloadResult.Ok

    /**
     * 断点续传 + 多候选地址（直链 -> GitHub API 资产回退）+ 手动重定向链下载：
     * - 已有未完成文件时优先续传；遇 HTTP 416 自动清残包从 0 重下；
     * - 完整记录失败状态码或异常原因到运行日志，并回传给界面展示。
     */
    suspend fun downloadWithReason(
        urls: List<String>,
        target: File,
        expectedSize: Long = 0L,
        onProgress: (Long, Long) -> Unit,
    ): DownloadResult {
        val candidates = urls.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (candidates.isEmpty()) return DownloadResult.Failed("缺少下载地址")
        target.parentFile?.mkdirs()

        var lastReason = "下载失败"
        for (candidate in candidates) {
            for (attempt in 0..1) {
                val allowResume = attempt == 0 || target.length() > 0L
                when (val res = tryDownloadOnce(candidate, target, expectedSize, allowResume, onProgress)) {
                    is DownloadResult.Ok -> return DownloadResult.Ok
                    is DownloadResult.Failed -> {
                        lastReason = res.reason
                        // 收到 416 已经清过残包，下一轮从 0 重试
                    }
                }
            }
        }
        return DownloadResult.Failed(lastReason)
    }

    private suspend fun tryDownloadOnce(
        startUrl: String,
        target: File,
        expectedSize: Long,
        allowResume: Boolean,
        onProgress: (Long, Long) -> Unit,
    ): DownloadResult {
        var conn: HttpURLConnection? = null
        var input: java.io.InputStream? = null
        var output: java.io.OutputStream? = null
        val ua = settings.userAgent.ifBlank { "WristChat" }
        return try {
            val existing = UpdateTransfer.resumeOffset(
                if (target.exists()) target.length() else 0L,
                expectedSize,
                allowResume,
            )
            val (opened, code) = openFollowingRedirects(startUrl, existing, ua)
            conn = opened
            if (code == 416 && existing > 0L) {
                // 残包超出服务端范围：删除残包，交给下一次从 0 干净下载
                runCatching { target.delete() }
                AppLog.i("upd", "dl 416 reset partial url=${safeHost(startUrl)}")
                return DownloadResult.Failed(UpdateTransfer.describeHttpError(416))
            }
            if (code !in 200..299 && code != 206) {
                val reason = UpdateTransfer.describeHttpError(code)
                AppLog.i("upd", "dl fail host=${safeHost(opened.url.toString())} code=$code")
                return DownloadResult.Failed(reason)
            }

            input = opened.inputStream
            val append = code == 206 && existing > 0L
            output = if (append) {
                java.io.FileOutputStream(target, true)
            } else {
                java.io.FileOutputStream(target, false)
            }
            val (initDone, initTotal) = UpdateTransfer.initialProgress(code, existing, opened.contentLengthLong)
            var done = initDone
            val total = if (initTotal > 0L) initTotal else expectedSize
            val buf = ByteArray(32 * 1024)
            var read: Int
            while (true) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                read = input.read(buf)
                if (read == -1) break
                output.write(buf, 0, read)
                done += read
                onProgress(done, total)
            }
            output.flush()
            output.close(); output = null
            input.close(); input = null
            conn.disconnect(); liveConn.compareAndSet(conn, null); conn = null

            if (!UpdateTransfer.isCompleteFile(target.length(), expectedSize)) {
                AppLog.i("upd", "dl incomplete actual=${target.length()} expect=$expectedSize")
                return DownloadResult.Failed("文件未下载完整(${target.length() / 1024}KB)")
            }
            DownloadResult.Ok
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!kotlinx.coroutines.currentCoroutineContext().isActive) {
                throw kotlinx.coroutines.CancellationException("下载已取消")
            }
            val reason = UpdateTransfer.describeException(e)
            AppLog.i("upd", "dl err host=${safeHost(conn?.url?.toString() ?: startUrl)} ${e.javaClass.simpleName}: ${e.message}")
            DownloadResult.Failed(reason)
        } finally {
            try { output?.close() } catch (_: Exception) {}
            try { input?.close() } catch (_: Exception) {}
            try { conn?.disconnect() } catch (_: Exception) {}
            if (conn != null) liveConn.compareAndSet(conn, null)
        }
    }

    private suspend fun openFollowingRedirects(
        startUrl: String,
        rangeFrom: Long,
        userAgent: String,
    ): Pair<HttpURLConnection, Int> {
        var currentUrl = startUrl
        for (hop in 0..6) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            val c = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "GET"
                connectTimeout = 15000
                readTimeout = 30000
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept-Encoding", "identity")
                if (UpdateTransfer.isGitHubApiUrl(currentUrl)) {
                    setRequestProperty("Accept", "application/octet-stream")
                }
                if (rangeFrom > 0L) {
                    setRequestProperty("Range", "bytes=$rangeFrom-")
                }
            }
            liveConn.set(c)
            val code = c.responseCode
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (UpdateTransfer.isRedirect(code)) {
                val loc = c.getHeaderField("Location")
                c.disconnect()
                liveConn.compareAndSet(c, null)
                if (loc.isNullOrBlank()) return c to code
                currentUrl = UpdateTransfer.resolveRedirect(currentUrl, loc)
                continue
            }
            return c to code
        }
        throw IOException("重定向次数过多")
    }

    private suspend fun fetchSmallText(urls: List<String>): String? {
        val ua = settings.userAgent.ifBlank { "WristChat" }
        for (url in urls) {
            var conn: HttpURLConnection? = null
            try {
                val (opened, code) = openFollowingRedirects(url, 0L, ua)
                conn = opened
                if (code in 200..299) {
                    return opened.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                }
                AppLog.i("upd", "sha fail host=${safeHost(opened.url.toString())} code=$code")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.i("upd", "sha err host=${safeHost(url)} ${e.javaClass.simpleName}")
            } finally {
                try { conn?.disconnect() } catch (_: Exception) {}
                if (conn != null) liveConn.compareAndSet(conn, null)
            }
        }
        return null
    }

    /** 若 Release 附带 .sha256 资产，流式校验 APK 哈希（避免整包读入内存，支持重定向与 API 回退）。 */
    suspend fun verifySha256(sha256Url: String?, apkFile: File, sha256ApiUrl: String? = null): Boolean {
        if (!apkFile.exists() || apkFile.length() <= 0L) return false
        val urls = UpdateTransfer.candidateUrls(sha256Url, sha256ApiUrl)
        if (urls.isEmpty()) return true
        return try {
            val text = fetchSmallText(urls) ?: return false
            val expected = text.trim().split(Regex("\\s+")).firstOrNull()?.lowercase() ?: return false
            val md = java.security.MessageDigest.getInstance("SHA-256")
            apkFile.inputStream().use { ins ->
                val buf = ByteArray(16 * 1024)
                var n: Int
                while (ins.read(buf).also { n = it } != -1) md.update(buf, 0, n)
            }
            val actual = md.digest().joinToString("") { "%02x".format(it) }
            val match = expected == actual
            if (!match) AppLog.i("upd", "sha mismatch exp=${expected.take(12)} act=${actual.take(12)}")
            match
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.i("upd", "sha verify err ${e.javaClass.simpleName}")
            false
        }
    }

    private fun safeHost(url: String): String = try {
        URL(url).host
    } catch (_: Exception) {
        "unknown"
    }

    /** 语义版本比较键:主.次.修 ×1000 + 预发布(正式版+1000,-rcN 按序号) */
    private fun versionKey(v: String): Long {
        val core = v.substringBefore('-').split(".").mapNotNull { it.toIntOrNull() }
        val major = core.getOrElse(0) { 0 }
        val minor = core.getOrElse(1) { 0 }
        val patch = core.getOrElse(2) { 0 }
        val base = major * 1_000_000_000L + minor * 1_000_000L + patch * 1_000L
        val pre = v.substringAfter('-', "").takeIf { it.isNotBlank() } ?: return base + 1_000L // 正式 > 同版 rc
        val n = Regex("rc(\\d+)").find(pre)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        return base + n.coerceIn(0, 999)
    }
}
