package io.github.xhr666.wristchat.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore

/** 局域网网卡与 IPv4 选择器：优先 WiFi/以太网局域网私有 IP，跳过 eSIM/VPN/链路本地地址。 */
object SyncNetwork {
    data class NetCandidate(val iface: String, val ip: String, val isLinkLocal: Boolean = false)

    // 蜂窝/隧道翻译/虚拟占位网卡不可能从局域网手机直连，直接剔除避免生成必超时的二维码
    private val unreachablePrefixes = listOf("rmnet", "ccmni", "pdp", "wwan", "seth_lte", "clat", "v4-", "dummy", "lo")
    private val deprioritizedPrefixes = listOf("tun", "tap", "ppp", "p2p")

    fun isPrivateLanIp(ip: String): Boolean {
        val parts = ip.split('.')
        if (parts.size != 4) return false
        val a = parts[0].toIntOrNull() ?: return false
        val b = parts[1].toIntOrNull() ?: return false
        return a == 10 || (a == 192 && b == 168) || (a == 172 && b in 16..31)
    }

    fun rankCandidates(candidates: List<NetCandidate>): List<NetCandidate> {
        val filtered = candidates.filter { c ->
            val name = c.iface.lowercase()
            c.ip.isNotBlank() &&
                !c.isLinkLocal &&
                !c.ip.startsWith("127.") &&
                !c.ip.startsWith("169.254.") &&
                c.ip != "0.0.0.0" &&
                unreachablePrefixes.none { name.startsWith(it) }
        }
        val sorted = filtered.sortedWith(compareBy<NetCandidate>({ score(it) }, { it.iface }, { it.ip }))
        val seen = LinkedHashSet<String>()
        val out = ArrayList<NetCandidate>(sorted.size)
        for (c in sorted) {
            if (seen.add(c.ip)) out += c
        }
        return out
    }

    private fun score(c: NetCandidate): Int {
        val name = c.iface.lowercase()
        val priv = isPrivateLanIp(c.ip)
        val isWifiOrEth = name.startsWith("wlan") || name.startsWith("wifi") || name.startsWith("eth")
        val isHotspot = name.startsWith("ap") || name.startsWith("swlan") || name.startsWith("softap")
        val isDeprioritized = deprioritizedPrefixes.any { name.startsWith(it) }
        val isBtOrUsb = name.startsWith("bt-pan") || name.startsWith("bnep") || name.startsWith("rndis") || name.startsWith("usb")
        return when {
            isWifiOrEth && priv -> 0
            isHotspot && priv -> 1
            !isDeprioritized && !isBtOrUsb && priv -> 2
            isBtOrUsb && priv -> 3
            isWifiOrEth -> 4
            !isDeprioritized -> 5
            else -> 9
        }
    }

    fun discoverLanCandidates(ctx: Context? = null): List<NetCandidate> {
        val found = ArrayList<NetCandidate>()
        // 1. 优先从系统 ConnectivityManager 获取当前已连接的 WiFi/以太网网卡 IPv4
        if (ctx != null) {
            runCatching {
                val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                val netList = LinkedHashSet<android.net.Network>()
                cm?.activeNetwork?.let { netList += it }
                @Suppress("DEPRECATION")
                cm?.allNetworks?.let { netList.addAll(it) }
                for (net in netList) {
                    val caps = cm?.getNetworkCapabilities(net) ?: continue
                    if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                        !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                    ) continue
                    val lp = cm.getLinkProperties(net) ?: continue
                    val ifName = lp.interfaceName?.ifBlank { "wlan0" } ?: "wlan0"
                    for (la in lp.linkAddresses) {
                        val addr = la.address
                        if (addr is Inet4Address && !addr.isLoopbackAddress) {
                            val ip = addr.hostAddress ?: continue
                            found += NetCandidate(ifName, ip, addr.isLinkLocalAddress)
                        }
                    }
                }
            }
        }
        // 2. 枚举全部启用网卡作为补充
        runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            for (iface in ifaces) {
                if (!iface.isUp || iface.isLoopback) continue
                val name = iface.name ?: ""
                for (addr in iface.inetAddresses.toList()) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        found += NetCandidate(name, ip, addr.isLinkLocalAddress)
                    }
                }
            }
        }
        return rankCandidates(found)
    }
}

/** 手机同步服务商元数据：与手表端一致使用 ProviderLabel 标注是否已有 API Key，绝不下发明文密钥。 */
object SyncProviderMeta {
    val orderedIds = listOf(
        Providers.DEEPSEEK,
        Providers.QWEN,
        Providers.GLM,
        Providers.KIMI,
        Providers.VOLCANO,
        Providers.CUSTOM,
    )

    data class Entry(
        val id: String,
        val name: String,
        val label: String,
        val defaultBaseUrl: String,
        val defaultPath: String,
        val defaultModel: String,
        val models: List<String>,
        val hasKey: Boolean,
        val isCustom: Boolean,
    )

    fun entries(hasKeyOf: (String) -> Boolean): List<Entry> = orderedIds.map { id ->
        val p = Providers.byId(id)
        val hasKey = hasKeyOf(id)
        Entry(
            id = p.id,
            name = p.name,
            label = ProviderLabel.of(p.name, hasKey),
            defaultBaseUrl = p.defaultBaseUrl,
            defaultPath = p.defaultPath,
            defaultModel = p.models.firstOrNull().orEmpty(),
            models = p.models,
            hasKey = hasKey,
            isCustom = p.isCustom,
        )
    }
}

/**
 * 手机同步:手表端临时 HTTP 服务(仅局域网,带 PIN)。
 * GET / -> 配置页;GET /api/config?pin= -> 当前设置;POST /api/save?pin= -> 保存。
 * 前台页面开启,离开即停。
 */
class SyncServer(
    private val pin: String,
    private val readConfig: () -> String,
    private val applyConfig: (String) -> String,
    private val readLog: (String) -> String = { "" },
    private val onHit: ((String) -> Unit)? = null,
) {
    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var running = false
    private var thread: Thread? = null
    private var pool: ExecutorService? = null
    private val permits = Semaphore(24)
    var port: Int = 0
        private set

    fun start(): Boolean {
        return try {
            val ss = ServerSocket()
            ss.reuseAddress = true
            ss.bind(InetSocketAddress(InetAddress.getByName("0.0.0.0"), 0), 32)
            serverSocket = ss
            port = ss.localPort
            running = true
            // 手机浏览器会同时打开多条空闲预连接和 favicon 请求，使用按需线程池避免固定 2 线程被占满超时
            pool = Executors.newCachedThreadPool { r ->
                Thread(r, "sync-http").apply { isDaemon = true }
            }
            thread = Thread({ acceptLoop() }, "sync-accept").apply { isDaemon = true; start() }
            AppLog.i("sync", "start port=$port")
            true
        } catch (e: Exception) {
            AppLog.i("sync", "start err ${e.javaClass.simpleName}: ${e.message}")
            false
        }
    }

    fun stop() {
        running = false
        try { serverSocket?.close() } catch (_: Exception) {}
        thread?.interrupt()
        pool?.shutdownNow()
        serverSocket = null
    }

    fun localCandidates(ctx: Context? = null): List<SyncNetwork.NetCandidate> =
        SyncNetwork.discoverLanCandidates(ctx)

    fun localIp(ctx: Context? = null): String? =
        localCandidates(ctx).firstOrNull()?.ip

    private fun acceptLoop() {
        while (running) {
            val client = try { serverSocket?.accept() ?: return } catch (_: Exception) { return }
            if (!permits.tryAcquire()) {
                try { client.close() } catch (_: Exception) {}
                continue
            }
            try {
                pool?.execute {
                    try {
                        handle(client)
                    } finally {
                        permits.release()
                    }
                } ?: run {
                    permits.release()
                    try { client.close() } catch (_: Exception) {}
                }
            } catch (_: Exception) {
                permits.release()
                try { client.close() } catch (_: Exception) {}
            }
        }
    }

    private data class HttpResponse(
        val status: String,
        val contentType: String,
        val body: String,
        val extraHeaders: String = "",
    )

    private fun handle(socket: Socket) {
        try {
            socket.tcpNoDelay = true
            socket.soTimeout = 6000
            val bufferedIn = java.io.BufferedInputStream(socket.getInputStream(), 4096)
            val req = readHttpRequestWithMethod(bufferedIn) ?: return
            val method = req.first
            val path = req.second
            val body = req.third
            val out = socket.getOutputStream()

            if (path == "/favicon.ico") {
                out.write("HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n".toByteArray())
                out.flush()
                return
            }

            val cleanPath = path.substringBefore('?')
            AppLog.i("sync", "req $method $cleanPath")
            onHit?.invoke(cleanPath)

            val resp = when {
                path.startsWith("/api/config") -> HttpResponse("200 OK", "application/json; charset=utf-8", handleConfig(path))
                path.startsWith("/api/save") -> HttpResponse("200 OK", "application/json; charset=utf-8", handleSave(path, body))
                path.startsWith("/logs") -> handleLogs(path)
                else -> HttpResponse("200 OK", "text/html; charset=utf-8", PAGE_HTML)
            }
            val bytes = resp.body.toByteArray(Charsets.UTF_8)
            val header = buildString {
                append("HTTP/1.1 ").append(resp.status).append("\r\n")
                append("Content-Type: ").append(resp.contentType).append("\r\n")
                if (resp.extraHeaders.isNotEmpty()) append(resp.extraHeaders)
                append("Content-Length: ").append(bytes.size).append("\r\n")
                append("Connection: close\r\nCache-Control: no-store\r\n\r\n")
            }
            out.write(header.toByteArray(Charsets.ISO_8859_1))
            if (!method.equals("HEAD", ignoreCase = true)) {
                out.write(bytes)
            }
            out.flush()
        } catch (_: Exception) {
        } finally {
            try { socket.close() } catch (_: Exception) {}
        }
    }

    private var pinFails = 0
    private var pinLockedUntil = 0L

    @Synchronized
    private fun checkPin(path: String): Boolean {
        val now = System.currentTimeMillis()
        if (now < pinLockedUntil) return false
        val p = path.substringAfter("pin=", "").substringBefore("&")
        if (p == pin) {
            pinFails = 0
            return true
        }
        pinFails += 1
        if (pinFails >= 5) {
            pinLockedUntil = now + 300_000
            pinFails = 0
        }
        return false
    }

    private fun handleConfig(path: String): String {
        if (!checkPin(path)) return """{"ok":false,"error":"PIN 错误"}"""
        return """{"ok":true,"config":${readConfig()}}"""
    }

    /** 日志页:/logs?pin= 汇总页;/logs/crash|anr|app?pin=&lines= 纯文本;带 download=1 返回附件下载头。 */
    private fun handleLogs(path: String): HttpResponse {
        if (!checkPin(path)) {
            return HttpResponse("403 Forbidden", "text/plain; charset=utf-8", "PIN 错误:网址后加 ?pin=四位密钥")
        }
        val name = path.removePrefix("/logs").trim('/').substringBefore('?')
        if (name.isNotEmpty() && name != "all" && name != "crash" && name != "anr" && name != "app") {
            return HttpResponse("404 Not Found", "text/plain; charset=utf-8", "未知日志")
        }
        val downloadFlag = path.substringAfter("download=", "").substringBefore("&")
        val isDownload = downloadFlag == "1" || downloadFlag.equals("true", ignoreCase = true)
        val defaultLines = if (isDownload) 5000 else 300
        val lines = (path.substringAfter("lines=", defaultLines.toString()).substringBefore("&").toIntOrNull() ?: defaultLines)
            .coerceIn(10, 10000)
        val pinParam = path.substringAfter("pin=", "").substringBefore("&")

        if (isDownload) {
            val isBundle = name.isEmpty() || name == "all"
            val fileName = if (isBundle) "wristchat-logs-all.txt" else "wristchat-$name.log"
            val text = if (isBundle) {
                buildString {
                    append("=== WristChat Logs (all) ===\n\n")
                    append("--- crash.log ---\n").append(tail(readLog("crash"), lines)).append("\n\n")
                    append("--- anr.log ---\n").append(tail(readLog("anr"), lines)).append("\n\n")
                    append("--- app.log ---\n").append(tail(readLog("app"), lines)).append('\n')
                }
            } else {
                tail(readLog(name), lines)
            }
            return HttpResponse(
                status = "200 OK",
                contentType = "text/plain; charset=utf-8",
                body = text,
                extraHeaders = "Content-Disposition: attachment; filename=\"$fileName\"\r\n",
            )
        }

        if (name.isEmpty() || name == "all") {
            val sb = StringBuilder()
            sb.append("<html><head><meta charset=\"utf-8\">")
            sb.append("<meta name=viewport content=\"width=device-width,initial-scale=1\">")
            sb.append("<title>WristChat 日志</title><style>body{background:#0f1419;color:#e8eaed;font-family:system-ui,sans-serif;padding:14px}")
            sb.append("h2{font-size:16px;margin:18px 0 6px;color:#9aa4af}pre{background:#1b2228;padding:10px;border-radius:10px;overflow:auto;font-size:12px;line-height:1.5;max-height:60vh;white-space:pre-wrap;word-break:break-all}")
            sb.append("a{color:#4d9fff;display:inline-block;margin-right:14px;font-size:14px}.dl-top{background:#4d9fff;color:#fff;padding:8px 14px;border-radius:10px;text-decoration:none;font-weight:600;margin:8px 0 12px}</style></head><body>")
            sb.append("<h1 style=\"font-size:19px\">WristChat 日志(最后 $lines 行)</h1>")
            sb.append("<p><a class=\"dl-top\" href=\"/logs/all?pin=$pinParam&download=1\" download=\"wristchat-logs-all.txt\">下载全部日志 (.txt)</a></p>")
            sb.append("<p style=\"font-size:13px;color:#9aa4af\">点下面链接可查看纯文本或直接下载到手机。</p>")
            for ((key, label) in listOf("crash" to "崩溃日志 crash.log", "anr" to "卡死日志 anr.log", "app" to "运行日志 app.log")) {
                sb.append("<h2>$label <a href=\"/logs/$key?pin=$pinParam&lines=$lines\">纯文本</a><a href=\"/logs/$key?pin=$pinParam&download=1\" download=\"wristchat-$key.log\">下载</a></h2>")
                sb.append("<pre>").append(escapeHtml(tail(readLog(key), lines))).append("</pre>")
            }
            sb.append("</body></html>")
            return HttpResponse("200 OK", "text/html; charset=utf-8", sb.toString())
        }
        return HttpResponse("200 OK", "text/plain; charset=utf-8", tail(readLog(name), lines))
    }

    private fun tail(text: String, lines: Int): String {
        if (text.isBlank()) return "(空)"
        val all = text.lines()
        return if (all.size <= lines) text else all.takeLast(lines).joinToString("\n")
    }

    private fun escapeHtml(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun handleSave(path: String, body: String): String {
        if (!checkPin(path)) return """{"ok":false,"error":"PIN 错误"}"""
        if (body.isBlank()) return """{"ok":false,"error":"空请求"}"""
        val result = applyConfig(body)
        return org.json.JSONObject().put("ok", true).put("message", result).toString()
    }

    companion object {
        /** 按 HTTP 原始字节解析请求行、头部与 UTF-8 请求体，避免把 Content-Length 字节数当字符数读导致中文请求超时。 */
        fun readHttpRequest(stream: java.io.InputStream): Pair<String, String>? {
            val r = readHttpRequestWithMethod(stream) ?: return null
            return r.second to r.third
        }

        fun readHttpRequestWithMethod(stream: java.io.InputStream): Triple<String, String, String>? {
            val requestLine = readAsciiLine(stream) ?: return null
            val parts = requestLine.split(" ")
            if (parts.size < 2) return null
            val method = parts[0]
            val path = parts[1]
            var contentLength = 0
            var headerLines = 0
            while (headerLines < 128) {
                val line = readAsciiLine(stream) ?: break
                if (line.isEmpty()) break
                headerLines++
                if (line.startsWith("Content-Length:", ignoreCase = true)) {
                    contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
                }
            }
            val safeLen = if (contentLength in 1..8_388_608) contentLength else 0
            val body = if (safeLen > 0) {
                val buf = ByteArray(safeLen)
                var off = 0
                while (off < safeLen) {
                    val n = stream.read(buf, off, safeLen - off)
                    if (n < 0) break
                    off += n
                }
                String(buf, 0, off, Charsets.UTF_8)
            } else ""
            return Triple(method, path, body)
        }

        private fun readAsciiLine(stream: java.io.InputStream): String? {
            val out = java.io.ByteArrayOutputStream(64)
            var b = stream.read()
            if (b < 0) return null
            while (b >= 0) {
                if (b == '\n'.code) break
                if (b != '\r'.code) {
                    if (out.size() >= 8192) return null
                    out.write(b)
                }
                b = stream.read()
            }
            return String(out.toByteArray(), Charsets.ISO_8859_1)
        }

        private val PAGE_HTML = """
<!DOCTYPE html>
<html lang="zh-CN"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<title>WristChat 手机同步</title>
<style>
:root{
  color-scheme:dark;
  --bg:#0b1016;--surface:#131b24;--surface-2:#1a2430;--border:#273444;--border-hi:#3d5169;
  --text:#edf2f7;--muted:#8f9eb0;--accent:#4d9fff;--accent-bg:rgba(77,159,255,.14);
  --ok:#34d399;--ok-bg:rgba(52,211,153,.14);--err:#fb7185;--err-bg:rgba(251,113,133,.14);
  --radius:14px;--target:44px;
}
@media (pointer:coarse){:root{--target:48px}}
*{box-sizing:border-box;margin:0;padding:0}
html{scroll-padding-bottom:calc(5.5rem + env(safe-area-inset-bottom,0px))}
body{
  font-family:-apple-system,BlinkMacSystemFont,"PingFang SC","Noto Sans SC","Microsoft YaHei",system-ui,sans-serif;
  background:var(--bg);color:var(--text);line-height:1.5;min-height:100vh;overflow-wrap:break-word;
  padding-bottom:calc(6rem + env(safe-area-inset-bottom,0px));
}
h1,h2,h3{text-wrap:balance}
.wrap{max-width:640px;margin:0 auto;padding:16px max(14px,env(safe-area-inset-left,0px)) 24px max(14px,env(safe-area-inset-right,0px))}
.visually-hidden{position:absolute;clip-path:inset(50%);overflow:hidden;width:1px;height:1px;margin:-1px;padding:0;border:0;white-space:nowrap}

/* 顶部栏 */
.topbar{
  position:sticky;top:0;z-index:20;background:rgba(11,16,22,.92);backdrop-filter:blur(10px);
  border-bottom:1px solid var(--border);padding:max(10px,env(safe-area-inset-top,0px)) 16px 10px;
}
.topbar-in{max-width:640px;margin:0 auto;display:flex;align-items:center;justify-content:space-between;gap:10px}
.brand{display:flex;align-items:center;gap:8px;min-width:0}
.brand h1{font-size:1.1rem;font-weight:700;letter-spacing:.2px}
.badge{display:inline-flex;align-items:center;gap:6px;padding:4px 10px;border-radius:999px;font-size:.78rem;font-weight:600;background:var(--surface-2);color:var(--muted);border:1px solid var(--border)}
.badge.ok{background:var(--ok-bg);color:var(--ok);border-color:rgba(52,211,153,.35)}
.badge::before{content:"";width:7px;height:7px;border-radius:50%;background:currentColor}
.ghost-btn{
  background:var(--surface-2);color:var(--text);border:1px solid var(--border);border-radius:10px;
  padding:0 12px;min-block-size:38px;font:inherit;font-size:.86rem;cursor:pointer;
}
.ghost-btn:active{opacity:.8}

/* 认证卡片 */
.auth-card{
  background:var(--surface);border:1px solid var(--border);border-radius:18px;padding:24px 18px;
  margin-top:28px;box-shadow:0 10px 30px rgba(0,0,0,.3);
}
.auth-card h2{font-size:1.15rem;text-align:center;margin-bottom:6px}
.sub{color:var(--muted);font-size:.88rem;text-align:center;margin-bottom:16px}
.pin-row{display:flex;gap:8px;align-items:stretch}
.pin-input{
  flex:1;text-align:center;font-size:1.5rem !important;letter-spacing:10px;font-weight:700;
}

/* 标签导航 */
.tabs{
  display:grid;grid-template-columns:repeat(4,1fr);gap:6px;
  background:var(--surface);border:1px solid var(--border);border-radius:14px;padding:5px;
  margin-bottom:14px;
}
.tab{
  background:transparent;color:var(--muted);border:none;border-radius:10px;
  min-block-size:var(--target);padding:6px 4px;font:inherit;font-size:.86rem;font-weight:600;cursor:pointer;
  transition:background .15s,color .15s;
}
.tab[aria-selected="true"]{background:var(--accent);color:#fff}
.panel[hidden]{display:none}

/* 卡片与表单控件 */
.card{
  background:var(--surface);border:1px solid var(--border);border-radius:var(--radius);
  padding:16px;margin-bottom:14px;
}
fieldset.card{border:1px solid var(--border)}
fieldset.card > legend{
  font-size:.96rem;font-weight:700;color:var(--text);padding:0 6px;margin-bottom:4px;
}
.card-head{display:flex;align-items:center;justify-content:space-between;gap:8px;margin-bottom:10px}
.card-title{font-size:.98rem;font-weight:700}
.hint{color:var(--muted);font-size:.82rem;margin-top:4px}
.field{display:flex;flex-direction:column;gap:6px;margin-bottom:14px}
.field:last-child{margin-bottom:0}
.field label{font-size:.86rem;color:#c7d3e0;font-weight:500}
.grid2{display:grid;grid-template-columns:1fr 1fr;gap:10px}
input[type="text"],input[type="password"],input[type="number"],input[type="url"],select,textarea{
  width:100%;font:inherit;font-size:max(1rem,1em);color:var(--text);
  background:var(--surface-2);border:1px solid var(--border);border-radius:11px;
  padding:10px 12px;min-block-size:var(--target);
}
textarea{min-block-size:88px;resize:vertical;line-height:1.5}
input:focus-visible,select:focus-visible,textarea:focus-visible,button:focus-visible,label.file-zone:focus-within{
  outline:2px solid var(--accent);outline-offset:2px;border-color:var(--accent);
}
.input-group{display:flex;gap:8px;align-items:stretch}
.input-group input{flex:1;min-width:0}

/* 开关与分段单选 */
.switch-row{
  display:flex;align-items:center;justify-content:space-between;gap:12px;
  min-block-size:var(--target);padding:6px 2px;cursor:pointer;
}
input[type="checkbox"][switch]{
  appearance:none;-webkit-appearance:none;width:48px;height:28px;border-radius:999px;
  background:#2d3b4d;border:1px solid var(--border-hi);position:relative;cursor:pointer;
  transition:background .18s;flex-shrink:0;accent-color:var(--accent);
}
input[type="checkbox"][switch]::after{
  content:"";position:absolute;top:3px;left:3px;width:20px;height:20px;border-radius:50%;
  background:#fff;transition:transform .18s;
}
input[type="checkbox"][switch]:checked{background:var(--accent);border-color:var(--accent)}
input[type="checkbox"][switch]:checked::after{transform:translateX(20px)}
.seg{display:grid;grid-template-columns:repeat(3,1fr);gap:6px}
.seg label{
  display:flex;align-items:center;justify-content:center;min-block-size:var(--target);
  background:var(--surface-2);border:1px solid var(--border);border-radius:10px;
  cursor:pointer;font-size:.9rem;font-weight:600;color:var(--muted);position:relative;
}
.seg label:has(input:checked){background:var(--accent-bg);border-color:var(--accent);color:var(--text)}
.seg input{position:absolute;opacity:0;width:1px;height:1px}

/* 快捷输入独立卡片 */
.quick-list{display:flex;flex-direction:column;gap:10px;margin-bottom:12px}
.q-item{
  background:var(--surface-2);border:1px solid var(--border);border-radius:12px;padding:10px;
  display:flex;flex-direction:column;gap:8px;
}
.q-head{display:flex;align-items:center;justify-content:space-between;gap:6px}
.q-num{font-size:.8rem;font-weight:700;color:var(--accent);background:var(--accent-bg);padding:3px 9px;border-radius:999px}
.q-acts{display:flex;gap:6px}
.mini-btn{
  min-block-size:36px;min-inline-size:36px;padding:0 10px;border-radius:9px;
  border:1px solid var(--border);background:var(--surface);color:var(--text);font:inherit;font-size:.82rem;cursor:pointer;
}
.mini-btn.danger{color:var(--err);border-color:rgba(251,113,133,.35);background:var(--err-bg)}
.q-item textarea{min-block-size:66px;background:var(--bg);font-size:.95rem}
.add-btn{
  width:100%;min-block-size:var(--target);border-radius:12px;border:1.5px dashed var(--accent);
  background:var(--accent-bg);color:var(--accent);font:inherit;font-weight:600;cursor:pointer;
}

/* 文件选择区与已选文件芯片 */
.file-zone{
  display:flex;flex-direction:column;align-items:center;justify-content:center;gap:4px;
  min-block-size:84px;padding:14px;border-radius:12px;border:1.5px dashed var(--border-hi);
  background:var(--surface-2);text-align:center;cursor:pointer;margin-bottom:10px;
}
.file-zone strong{color:var(--accent);font-size:.95rem}
.file-zone span{color:var(--muted);font-size:.8rem}
.chip-list{display:flex;flex-direction:column;gap:8px;margin-bottom:10px}
.chip{
  display:flex;align-items:center;justify-content:space-between;gap:8px;
  background:var(--surface-2);border:1px solid var(--border);border-radius:10px;padding:8px 10px;
}
.chip-info{min-width:0;flex:1}
.chip-name{font-size:.9rem;font-weight:600;overflow-wrap:anywhere}
.chip-meta{font-size:.78rem;color:var(--muted)}
details.fold{margin-top:8px}
details.fold summary{
  cursor:pointer;color:var(--muted);font-size:.85rem;padding:8px 2px;list-style:none;
}
details.fold summary::before{content:"▸ ";color:var(--accent)}
details.fold[open] summary::before{content:"▾ "}

/* 已安装技能列表 */
.skill-row{
  display:flex;align-items:center;justify-content:space-between;gap:10px;
  padding:10px;border-radius:11px;background:var(--surface-2);border:1px solid var(--border);margin-bottom:8px;
}
.skill-row.removed{opacity:.45;text-decoration:line-through}
.skill-meta{min-width:0;flex:1}
.skill-title{font-size:.92rem;font-weight:600;overflow-wrap:anywhere}
.skill-desc{font-size:.78rem;color:var(--muted);margin-top:2px}
.skill-ctrl{display:flex;align-items:center;gap:8px;flex-shrink:0}

/* 日志卡片（查看 + 下载） */
.log-grid{display:grid;grid-template-columns:1fr;gap:10px}
.log-card{
  display:flex;align-items:center;justify-content:space-between;gap:10px;
  padding:12px;border-radius:12px;background:var(--surface-2);border:1px solid var(--border);
}
.log-info{min-width:0;flex:1;display:flex;flex-direction:column;gap:2px}
.log-info strong{color:var(--text);font-size:.94rem}
.log-info span{color:var(--muted);font-size:.78rem}
.log-acts{display:flex;gap:8px;flex-shrink:0}
.log-btn{
  display:inline-flex;align-items:center;justify-content:center;min-block-size:var(--target);
  padding:0 12px;border-radius:10px;font-size:.84rem;font-weight:600;text-decoration:none;
  border:1px solid var(--border);background:var(--surface);color:var(--text);
}
.log-btn.dl{background:var(--accent-bg);border-color:rgba(77,159,255,.45);color:var(--accent)}
.key-status{font-size:.8rem;margin-top:4px;color:var(--muted)}
.key-status.has{color:var(--ok)}

/* 按钮与提示条 */
.primary-btn{
  width:100%;min-block-size:var(--target);padding:12px 16px;border:none;border-radius:12px;
  background:var(--accent);color:#fff;font:inherit;font-size:1rem;font-weight:700;cursor:pointer;
}
.primary-btn:disabled{opacity:.55;cursor:wait}
.toast{
  margin-top:10px;padding:10px 12px;border-radius:10px;font-size:.88rem;text-align:center;display:none;
}
.toast.ok{display:block;background:var(--ok-bg);color:var(--ok);border:1px solid rgba(52,211,153,.3)}
.toast.err{display:block;background:var(--err-bg);color:var(--err);border:1px solid rgba(251,113,133,.3)}
.save-bar{
  position:fixed;left:0;right:0;bottom:0;z-index:25;
  background:rgba(11,16,22,.94);backdrop-filter:blur(10px);border-top:1px solid var(--border);
  padding:10px max(14px,env(safe-area-inset-right,0px)) max(12px,env(safe-area-inset-bottom,0px)) max(14px,env(safe-area-inset-left,0px));
}
.save-bar-in{max-width:640px;margin:0 auto}
.save-bar .toast{margin-top:0;margin-bottom:8px}
.empty{color:var(--muted);font-size:.86rem;text-align:center;padding:16px 8px}
</style></head><body>
<header class="topbar">
  <div class="topbar-in">
    <div class="brand">
      <h1>WristChat 同步</h1>
      <span id="connBadge" class="badge">未连接</span>
    </div>
    <button type="button" id="reloadBtn" class="ghost-btn" hidden>刷新配置</button>
  </div>
</header>

<main class="wrap">
  <section id="authSection" class="auth-card">
    <h2>连接手表</h2>
    <p class="sub">输入手表同步页显示的 4 位密钥以读写配置</p>
    <form id="authForm">
      <div class="field">
        <label for="pin">4 位同步密钥</label>
        <div class="pin-row">
          <input id="pin" name="pin" class="pin-input" type="password" inputmode="numeric" maxlength="4" pattern="\d{4}" autocomplete="off" placeholder="••••" required>
          <button type="button" id="togglePin" class="ghost-btn" aria-pressed="false" aria-label="显示密钥">显示</button>
        </div>
      </div>
      <button type="submit" id="connectBtn" class="primary-btn">连接手表</button>
      <div id="authMsg" class="toast" role="status" aria-live="polite"></div>
    </form>
  </section>

  <form id="syncForm" hidden>
    <nav class="tabs" role="tablist" aria-label="配置分区">
      <button type="button" class="tab" role="tab" data-tab="quick" aria-selected="true" aria-controls="panel-quick">快捷输入</button>
      <button type="button" class="tab" role="tab" data-tab="import" aria-selected="false" aria-controls="panel-import">技能/导入</button>
      <button type="button" class="tab" role="tab" data-tab="config" aria-selected="false" aria-controls="panel-config">对话/服务</button>
      <button type="button" class="tab" role="tab" data-tab="logs" aria-selected="false" aria-controls="panel-logs">运行日志</button>
    </nav>

    <!-- 1. 快捷输入：独立条目卡片 -->
    <section id="panel-quick" class="panel" role="tabpanel">
      <div class="card">
        <div class="card-head">
          <span class="card-title">快捷输入条目</span>
          <span id="quickCount" class="hint">0 条</span>
        </div>
        <p class="hint" style="margin-bottom:12px">每条独立编辑、排序与删除，不再堆在一起；改完点底部「保存到手表」生效。</p>
        <div id="quickList" class="quick-list"></div>
        <button type="button" id="addQuickBtn" class="add-btn">+ 添加一条快捷输入</button>
      </div>
    </section>

    <!-- 2. 技能管理与本地文件导入 -->
    <section id="panel-import" class="panel" role="tabpanel" hidden>
      <div class="card">
        <div class="card-head">
          <span class="card-title">手表已安装技能</span>
          <span id="skillCount" class="hint">0 个</span>
        </div>
        <div id="installedSkills"></div>
      </div>

      <div class="card">
        <div class="card-head">
          <span class="card-title">上传技能文件（SKILL.md）</span>
        </div>
        <label for="skillFile" class="file-zone">
          <strong>点击选择手机文件</strong>
          <span>支持多选 .md / .txt 或 .zip 技能包</span>
        </label>
        <input type="file" id="skillFile" name="skillFile" class="visually-hidden" accept=".md,.txt,.zip,text/markdown,text/plain,application/zip" multiple>
        <div id="skillPickedList" class="chip-list"></div>
        <details class="fold">
          <summary>或者手动粘贴技能文本</summary>
          <div class="field" style="margin-top:8px">
            <label for="skillName">技能文件名（可选）</label>
            <input type="text" id="skillName" name="skillName" placeholder="myskill.md" autocorrect="off" autocapitalize="none" spellcheck="false">
          </div>
          <div class="field">
            <label for="skillContent">SKILL.md 内容</label>
            <textarea id="skillContent" name="skillContent" rows="4" placeholder="---&#10;name: xxx&#10;description: xxx&#10;---&#10;指令内容"></textarea>
          </div>
        </details>
      </div>

      <div class="card">
        <div class="card-head">
          <span class="card-title">导入聊天记录</span>
        </div>
        <label for="chatFile" class="file-zone">
          <strong>从手机文件选择聊天备份</strong>
          <span>支持 Chatbox .zip 备份、.json 或 .txt（最大 8 MB）</span>
        </label>
        <input type="file" id="chatFile" name="chatFile" class="visually-hidden" accept=".json,.txt,.md,.zip,application/json,text/plain,application/zip">
        <div id="chatPicked" class="chip-list"></div>
        <details class="fold">
          <summary>或者手动粘贴聊天 JSON / 文本</summary>
          <div class="field" style="margin-top:8px">
            <label for="chatImport">聊天内容</label>
            <textarea id="chatImport" name="chatImport" rows="4" placeholder='{"messages":[{"role":"user","content":"hi"}]}'></textarea>
          </div>
        </details>
      </div>
    </section>

    <!-- 3. 对话参数与服务商 -->
    <section id="panel-config" class="panel" role="tabpanel" hidden>
      <fieldset class="card">
        <legend>对话参数</legend>
        <div class="field">
          <label class="switch-row" for="thinking">
            <span>思考模式</span>
            <input type="checkbox" id="thinking" name="thinking" switch>
          </label>
        </div>
        <div class="field">
          <label>思考强度</label>
          <div class="seg" role="radiogroup" aria-label="思考强度">
            <label><input type="radio" name="effort" value="low">低</label>
            <label><input type="radio" name="effort" value="high">高</label>
            <label><input type="radio" name="effort" value="max">最大</label>
          </div>
        </div>
        <div class="grid2">
          <div class="field">
            <label for="temperature">温度 (0–2)</label>
            <input type="number" id="temperature" name="temperature" step="0.1" min="0" max="2">
          </div>
          <div class="field">
            <label for="topP">Top P (0–1)</label>
            <input type="number" id="topP" name="topP" step="0.05" min="0" max="1">
          </div>
        </div>
        <div class="field">
          <label for="maxTokens">最大 Token 数（留空表示无限制）</label>
          <input type="number" id="maxTokens" name="maxTokens" min="0" max="1000000" placeholder="留空表示无限制">
        </div>
        <div class="field">
          <label for="model">模型名称</label>
          <input type="text" id="model" name="model" list="modelList" placeholder="deepseek-flash" autocorrect="off" autocapitalize="none" spellcheck="false">
          <datalist id="modelList"></datalist>
        </div>
      </fieldset>

      <fieldset class="card">
        <legend>服务商与接口</legend>
        <div class="field">
          <label for="provider">服务商</label>
          <select id="provider" name="provider">
            <option value="deepseek">DeepSeek</option>
            <option value="qwen">通义千问</option>
            <option value="glm">智谱 GLM</option>
            <option value="kimi">Kimi</option>
            <option value="volcano">火山方舟</option>
            <option value="custom">自定义</option>
          </select>
        </div>
        <div class="field">
          <label for="baseUrl">API Base URL</label>
          <input type="url" id="baseUrl" name="baseUrl" placeholder="https://api.deepseek.com" autocorrect="off" autocapitalize="none" spellcheck="false">
        </div>
        <div class="field">
          <label for="apiPath">API 路径</label>
          <input type="text" id="apiPath" name="apiPath" placeholder="/chat/completions" autocorrect="off" autocapitalize="none" spellcheck="false">
        </div>
        <div class="field">
          <label for="apiKey">API Key（留空保持不变）</label>
          <div class="input-group">
            <input type="password" id="apiKey" name="apiKey" aria-describedby="apiKeyHint" placeholder="sk-..." autocomplete="new-password" autocorrect="off" autocapitalize="none" spellcheck="false">
            <button type="button" id="toggleKey" class="ghost-btn" aria-pressed="false">显示</button>
          </div>
          <p id="apiKeyHint" class="key-status" role="status" aria-live="polite">未连接手表</p>
        </div>
      </fieldset>

      <fieldset class="card">
        <legend>系统提示词</legend>
        <div class="field">
          <label for="customPrompt">自定义系统 Prompt</label>
          <textarea id="customPrompt" name="customPrompt" rows="5" placeholder="例如：回答简洁明了，优先直接给核心结论"></textarea>
        </div>
      </fieldset>
    </section>

    <!-- 4. 运行日志排查与下载 -->
    <section id="panel-logs" class="panel" role="tabpanel" hidden>
      <div class="card">
        <div class="card-head"><span class="card-title">手表运行日志</span></div>
        <p class="hint" style="margin-bottom:12px">可直接在线查看，或点击「下载」把日志文件保存到手机。</p>
        <div class="log-grid">
          <div class="log-card">
            <div class="log-info"><strong>全部汇总日志</strong><span>崩溃 + ANR + 运行 (.txt)</span></div>
            <div class="log-acts">
              <a id="logAll" class="log-btn" href="#">查看</a>
              <a id="dlLogAll" class="log-btn dl" href="#" download="wristchat-logs-all.txt">下载</a>
            </div>
          </div>
          <div class="log-card">
            <div class="log-info"><strong>运行日志</strong><span>app.log</span></div>
            <div class="log-acts">
              <a id="logApp" class="log-btn" href="#">查看</a>
              <a id="dlLogApp" class="log-btn dl" href="#" download="wristchat-app.log">下载</a>
            </div>
          </div>
          <div class="log-card">
            <div class="log-info"><strong>崩溃日志</strong><span>crash.log</span></div>
            <div class="log-acts">
              <a id="logCrash" class="log-btn" href="#">查看</a>
              <a id="dlLogCrash" class="log-btn dl" href="#" download="wristchat-crash.log">下载</a>
            </div>
          </div>
          <div class="log-card">
            <div class="log-info"><strong>卡死日志</strong><span>anr.log</span></div>
            <div class="log-acts">
              <a id="logAnr" class="log-btn" href="#">查看</a>
              <a id="dlLogAnr" class="log-btn dl" href="#" download="wristchat-anr.log">下载</a>
            </div>
          </div>
        </div>
      </div>
    </section>

    <div class="save-bar">
      <div class="save-bar-in">
        <div id="saveMsg" class="toast" role="status" aria-live="polite"></div>
        <button type="submit" id="saveBtn" class="primary-btn">保存到手表</button>
      </div>
    </div>
  </form>
</main>

<script>
(function(){
  var CUR = '';
  var quickItems = [];
  var installedSkills = [];
  var deletedSkills = {};
  var pendingSkillFiles = [];
  var pendingChatFile = null;
  var providerMap = {};
  var customDraft = { baseUrl: '', apiPath: '', model: '' };
  var lastProviderId = '';

  var FALLBACK_PROVIDERS = [
    { id: 'deepseek', name: 'DeepSeek', label: 'DeepSeek', defaultBaseUrl: 'https://api.deepseek.com', defaultPath: '/chat/completions', defaultModel: 'deepseek-flash', models: ['deepseek-flash', 'deepseek-v4-pro'], hasKey: false, isCustom: false },
    { id: 'qwen', name: '通义千问', label: '通义千问', defaultBaseUrl: 'https://dashscope.aliyuncs.com/compatible-mode/v1', defaultPath: '/chat/completions', defaultModel: 'qwen-max', models: ['qwen-max', 'qwen-plus', 'qwen-turbo'], hasKey: false, isCustom: false },
    { id: 'glm', name: '智谱 GLM', label: '智谱 GLM', defaultBaseUrl: 'https://open.bigmodel.cn/api/paas/v4', defaultPath: '/chat/completions', defaultModel: 'glm-4-plus', models: ['glm-4-plus', 'glm-4-air', 'glm-4-flash'], hasKey: false, isCustom: false },
    { id: 'kimi', name: 'Kimi', label: 'Kimi', defaultBaseUrl: 'https://api.moonshot.cn/v1', defaultPath: '/chat/completions', defaultModel: 'moonshot-v1-8k', models: ['moonshot-v1-8k', 'kimi-k2-turbo-preview', 'moonshot-v1-32k'], hasKey: false, isCustom: false },
    { id: 'volcano', name: '火山方舟', label: '火山方舟', defaultBaseUrl: 'https://ark.cn-beijing.volces.com/api/v3', defaultPath: '/chat/completions', defaultModel: 'doubao-1-5-pro-32k-250115', models: ['doubao-1-5-pro-32k-250115'], hasKey: false, isCustom: false },
    { id: 'custom', name: '自定义', label: '自定义', defaultBaseUrl: 'https://example.com/v1', defaultPath: '/chat/completions', defaultModel: '', models: [], hasKey: false, isCustom: true }
  ];

  var $ = function(id){ return document.getElementById(id); };
  function showToast(el, text, cls){
    el.textContent = text;
    el.className = 'toast ' + cls;
    if (el._timer) clearTimeout(el._timer);
    el._timer = setTimeout(function(){ el.className = 'toast'; }, 6000);
  }
  function fmtBytes(n){
    if (n >= 1048576) return (n / 1048576).toFixed(1) + ' MB';
    if (n >= 1024) return (n / 1024).toFixed(1) + ' KB';
    return n + ' B';
  }
  function bindToggle(btnId, inputId){
    $(btnId).addEventListener('click', function(){
      var inp = $(inputId);
      var showing = inp.type === 'text';
      inp.type = showing ? 'password' : 'text';
      this.setAttribute('aria-pressed', String(!showing));
      this.textContent = showing ? '显示' : '隐藏';
    });
  }
  bindToggle('togglePin', 'pin');
  bindToggle('toggleKey', 'apiKey');

  // 标签页切换
  var tabs = document.querySelectorAll('.tab');
  tabs.forEach(function(tab){
    tab.addEventListener('click', function(){
      var target = tab.getAttribute('data-tab');
      tabs.forEach(function(t){ t.setAttribute('aria-selected', String(t === tab)); });
      document.querySelectorAll('.panel').forEach(function(p){
        p.hidden = p.id !== 'panel-' + target;
      });
    });
  });

  // 渲染独立快捷输入卡片列表
  function renderQuickList(focusLast){
    var box = $('quickList');
    box.innerHTML = '';
    $('quickCount').textContent = quickItems.length + ' 条';
    if (!quickItems.length) {
      var emp = document.createElement('div');
      emp.className = 'empty';
      emp.textContent = '暂无快捷输入，点击下方按钮添加';
      box.appendChild(emp);
      return;
    }
    quickItems.forEach(function(text, idx){
      var card = document.createElement('div');
      card.className = 'q-item';

      var head = document.createElement('div');
      head.className = 'q-head';
      var num = document.createElement('span');
      num.className = 'q-num';
      num.textContent = '#' + (idx + 1);
      head.appendChild(num);

      var acts = document.createElement('div');
      acts.className = 'q-acts';
      if (idx > 0) {
        var up = document.createElement('button');
        up.type = 'button'; up.className = 'mini-btn'; up.textContent = '↑';
        up.setAttribute('aria-label', '上移第 ' + (idx + 1) + ' 条');
        up.addEventListener('click', function(){
          var t = quickItems[idx - 1]; quickItems[idx - 1] = quickItems[idx]; quickItems[idx] = t;
          renderQuickList(false);
        });
        acts.appendChild(up);
      }
      if (idx < quickItems.length - 1) {
        var dn = document.createElement('button');
        dn.type = 'button'; dn.className = 'mini-btn'; dn.textContent = '↓';
        dn.setAttribute('aria-label', '下移第 ' + (idx + 1) + ' 条');
        dn.addEventListener('click', function(){
          var t = quickItems[idx + 1]; quickItems[idx + 1] = quickItems[idx]; quickItems[idx] = t;
          renderQuickList(false);
        });
        acts.appendChild(dn);
      }
      var del = document.createElement('button');
      del.type = 'button'; del.className = 'mini-btn danger'; del.textContent = '删除';
      del.addEventListener('click', function(){
        quickItems.splice(idx, 1);
        renderQuickList(false);
      });
      acts.appendChild(del);
      head.appendChild(acts);
      card.appendChild(head);

      var ta = document.createElement('textarea');
      ta.value = text;
      ta.rows = Math.min(6, Math.max(2, Math.ceil((text.length || 1) / 22)));
      ta.placeholder = '输入快捷短语或常用提示词…';
      ta.addEventListener('input', function(){ quickItems[idx] = ta.value; });
      card.appendChild(ta);
      box.appendChild(card);
    });
    if (focusLast) {
      var tas = box.querySelectorAll('textarea');
      if (tas.length) tas[tas.length - 1].focus();
    }
  }

  $('addQuickBtn').addEventListener('click', function(){
    quickItems.push('');
    renderQuickList(true);
  });

  // 渲染已安装技能
  function renderInstalledSkills(){
    var box = $('installedSkills');
    box.innerHTML = '';
    var activeCount = installedSkills.filter(function(s){ return !deletedSkills[s.fileName]; }).length;
    $('skillCount').textContent = activeCount + ' 个';
    if (!installedSkills.length) {
      var emp = document.createElement('div');
      emp.className = 'empty';
      emp.textContent = '手表暂未安装技能，可在下方直接上传 SKILL.md 文件';
      box.appendChild(emp);
      return;
    }
    installedSkills.forEach(function(sk){
      var isDel = !!deletedSkills[sk.fileName];
      var row = document.createElement('div');
      row.className = 'skill-row' + (isDel ? ' removed' : '');

      var meta = document.createElement('div');
      meta.className = 'skill-meta';
      var title = document.createElement('div');
      title.className = 'skill-title';
      title.textContent = sk.name || sk.fileName;
      var desc = document.createElement('div');
      desc.className = 'skill-desc';
      desc.textContent = sk.description ? (sk.fileName + ' · ' + sk.description) : sk.fileName;
      meta.appendChild(title); meta.appendChild(desc);
      row.appendChild(meta);

      var ctrl = document.createElement('div');
      ctrl.className = 'skill-ctrl';
      var sw = document.createElement('input');
      sw.type = 'checkbox'; sw.setAttribute('switch', '');
      sw.checked = !!sk.enabled;
      sw.disabled = isDel;
      sw.setAttribute('aria-label', '启用 ' + (sk.name || sk.fileName));
      sw.addEventListener('change', function(){ sk.enabled = sw.checked; });
      ctrl.appendChild(sw);

      var del = document.createElement('button');
      del.type = 'button'; del.className = 'mini-btn ' + (isDel ? '' : 'danger');
      del.textContent = isDel ? '撤销' : '删除';
      del.addEventListener('click', function(){
        if (deletedSkills[sk.fileName]) delete deletedSkills[sk.fileName];
        else deletedSkills[sk.fileName] = true;
        renderInstalledSkills();
      });
      ctrl.appendChild(del);
      row.appendChild(ctrl);
      box.appendChild(row);
    });
  }

  // 渲染待上传技能文件列表
  function renderSkillPicked(){
    var box = $('skillPickedList');
    box.innerHTML = '';
    pendingSkillFiles.forEach(function(f, idx){
      var chip = document.createElement('div');
      chip.className = 'chip';
      var info = document.createElement('div');
      info.className = 'chip-info';
      var nm = document.createElement('div'); nm.className = 'chip-name'; nm.textContent = f.name;
      var mt = document.createElement('div'); mt.className = 'chip-meta'; mt.textContent = fmtBytes(f.size) + ' · 待保存到手表';
      info.appendChild(nm); info.appendChild(mt);
      var rm = document.createElement('button');
      rm.type = 'button'; rm.className = 'mini-btn danger'; rm.textContent = '移除';
      rm.addEventListener('click', function(){ pendingSkillFiles.splice(idx, 1); renderSkillPicked(); });
      chip.appendChild(info); chip.appendChild(rm);
      box.appendChild(chip);
    });
  }

  function readFileAsBase64(file, cb){
    var reader = new FileReader();
    reader.onload = function(){
      var res = String(reader.result || '');
      var idx = res.indexOf(',');
      cb(idx >= 0 ? res.slice(idx + 1) : res);
    };
    reader.readAsDataURL(file);
  }

  $('skillFile').addEventListener('change', function(){
    var files = Array.prototype.slice.call(this.files || []);
    this.value = '';
    files.forEach(function(file){
      if (file.size > 6 * 1024 * 1024) {
        showToast($('saveMsg'), '文件过大（上限 6 MB）：' + file.name, 'err');
        return;
      }
      if (/\.zip$/i.test(file.name)) {
        readFileAsBase64(file, function(b64){
          pendingSkillFiles.push({ name: file.name, size: file.size, zipBase64: b64 });
          renderSkillPicked();
        });
      } else {
        var r = new FileReader();
        r.onload = function(){
          pendingSkillFiles.push({ name: file.name, size: file.size, content: String(r.result || '') });
          renderSkillPicked();
        };
        r.readAsText(file, 'utf-8');
      }
    });
  });

  function renderChatPicked(){
    var box = $('chatPicked');
    box.innerHTML = '';
    if (!pendingChatFile) return;
    var chip = document.createElement('div');
    chip.className = 'chip';
    var info = document.createElement('div');
    info.className = 'chip-info';
    var nm = document.createElement('div'); nm.className = 'chip-name'; nm.textContent = pendingChatFile.name;
    var mt = document.createElement('div'); mt.className = 'chip-meta'; mt.textContent = fmtBytes(pendingChatFile.size) + ' · 待导入到手表';
    info.appendChild(nm); info.appendChild(mt);
    var rm = document.createElement('button');
    rm.type = 'button'; rm.className = 'mini-btn danger'; rm.textContent = '移除';
    rm.addEventListener('click', function(){ pendingChatFile = null; renderChatPicked(); });
    chip.appendChild(info); chip.appendChild(rm);
    box.appendChild(chip);
  }

  $('chatFile').addEventListener('change', function(){
    var file = (this.files || [])[0];
    this.value = '';
    if (!file) return;
    if (file.size > 6 * 1024 * 1024) {
      showToast($('saveMsg'), '备份文件过大（上限 6 MB）', 'err');
      return;
    }
    if (/\.zip$/i.test(file.name)) {
      readFileAsBase64(file, function(b64){
        pendingChatFile = { name: file.name, size: file.size, zipBase64: b64 };
        renderChatPicked();
      });
    } else {
      var r = new FileReader();
      r.onload = function(){
        pendingChatFile = { name: file.name, size: file.size, text: String(r.result || '') };
        renderChatPicked();
      };
      r.readAsText(file, 'utf-8');
    }
  });

  function setVal(id, v){ var el = $(id); if (el) el.value = (v === undefined || v === null) ? '' : v; }

  function renderProviderOptions(list, selectedId){
    var sel = $('provider');
    var items = (Array.isArray(list) && list.length) ? list : FALLBACK_PROVIDERS;
    providerMap = {};
    sel.innerHTML = '';
    items.forEach(function(p){
      providerMap[p.id] = p;
      var opt = document.createElement('option');
      opt.value = p.id;
      opt.textContent = p.label || (p.hasKey ? (p.name + '（有 API Key）') : p.name);
      sel.appendChild(opt);
    });
    if (selectedId && providerMap[selectedId]) sel.value = selectedId;
  }

  function updateProviderUi(id, applyDefaults){
    var p = providerMap[id];
    if (!p) return;
    if (applyDefaults) {
      if (lastProviderId === 'custom' && id !== 'custom') {
        customDraft.baseUrl = $('baseUrl').value;
        customDraft.apiPath = $('apiPath').value;
        customDraft.model = $('model').value;
      }
      if (!p.isCustom) {
        setVal('baseUrl', p.defaultBaseUrl || '');
        setVal('apiPath', p.defaultPath || '/chat/completions');
        var curM = $('model').value.trim();
        var models = Array.isArray(p.models) ? p.models : [];
        if (models.length && (!curM || models.indexOf(curM) === -1)) {
          setVal('model', p.defaultModel || models[0]);
        }
      } else if (customDraft.baseUrl || customDraft.apiPath || customDraft.model) {
        if (customDraft.baseUrl) setVal('baseUrl', customDraft.baseUrl);
        if (customDraft.apiPath) setVal('apiPath', customDraft.apiPath);
        if (customDraft.model) setVal('model', customDraft.model);
      }
    }
    lastProviderId = id;
    var dl = $('modelList');
    if (dl) {
      dl.innerHTML = '';
      (Array.isArray(p.models) ? p.models : []).forEach(function(m){
        var o = document.createElement('option');
        o.value = m;
        dl.appendChild(o);
      });
    }
    var hint = $('apiKeyHint');
    var keyInp = $('apiKey');
    if (hint) {
      hint.textContent = p.hasKey
        ? ('当前服务商（' + p.name + '）已有 API Key，留空保持不变')
        : ('当前服务商（' + p.name + '）尚未设置 API Key');
      hint.className = 'key-status' + (p.hasKey ? ' has' : '');
    }
    if (keyInp) {
      keyInp.placeholder = p.hasKey ? '已配置，留空保持不变' : 'sk-...';
    }
  }

  $('provider').addEventListener('change', function(){
    updateProviderUi(this.value, true);
  });

  function loadConfig(silent){
    if (CUR.length !== 4) { showToast($('authMsg'), '请输入 4 位密钥', 'err'); return; }
    if (!silent) showToast($('authMsg'), '正在连接手表…', 'ok');
    fetch('/api/config?pin=' + encodeURIComponent(CUR))
      .then(function(r){ return r.json(); })
      .then(function(j){
        if (!j.ok) { showToast($('authMsg'), j.error || '密钥错误', 'err'); return; }
        var c = j.config || {};
        setVal('temperature', c.temperature);
        setVal('topP', c.topP);
        setVal('maxTokens', c.maxTokens > 0 ? c.maxTokens : '');
        $('thinking').checked = !!c.thinking;
        var eff = c.effort || 'low';
        document.querySelectorAll('input[name="effort"]').forEach(function(r){ r.checked = (r.value === eff); });
        renderProviderOptions(c.providers, c.provider);
        setVal('model', c.model);
        setVal('baseUrl', c.baseUrl);
        setVal('apiPath', c.apiPath);
        if (c.provider === 'custom') {
          customDraft = { baseUrl: c.baseUrl || '', apiPath: c.apiPath || '', model: c.model || '' };
        }
        updateProviderUi($('provider').value, false);
        setVal('customPrompt', c.customPrompt);
        quickItems = Array.isArray(c.quickInputs) ? c.quickInputs.slice() : [];
        installedSkills = Array.isArray(c.skills) ? c.skills.slice() : [];
        deletedSkills = {};
        renderQuickList(false);
        renderInstalledSkills();
        var qPin = encodeURIComponent(CUR);
        $('logAll').href = '/logs?pin=' + qPin;
        $('dlLogAll').href = '/logs/all?pin=' + qPin + '&download=1';
        $('logApp').href = '/logs/app?pin=' + qPin;
        $('dlLogApp').href = '/logs/app?pin=' + qPin + '&download=1';
        $('logCrash').href = '/logs/crash?pin=' + qPin;
        $('dlLogCrash').href = '/logs/crash?pin=' + qPin + '&download=1';
        $('logAnr').href = '/logs/anr?pin=' + qPin;
        $('dlLogAnr').href = '/logs/anr?pin=' + qPin + '&download=1';
        $('authSection').hidden = true;
        $('syncForm').hidden = false;
        $('reloadBtn').hidden = false;
        $('connBadge').textContent = '已连接';
        $('connBadge').className = 'badge ok';
        if (!silent) showToast($('saveMsg'), '已连接手表并加载最新配置', 'ok');
      })
      .catch(function(){
        showToast(silent ? $('saveMsg') : $('authMsg'), '无法连接手表，请确认同一 WiFi 且未开启手机 VPN', 'err');
      });
  }

  $('authForm').addEventListener('submit', function(e){
    e.preventDefault();
    CUR = $('pin').value.trim();
    loadConfig(false);
  });
  $('reloadBtn').addEventListener('click', function(){ loadConfig(true); });

  $('syncForm').addEventListener('submit', function(e){
    e.preventDefault();
    if (CUR.length !== 4) { showToast($('saveMsg'), '请先连接手表', 'err'); return; }
    var btn = $('saveBtn');
    btn.disabled = true;
    btn.textContent = '正在保存到手表…';
    var effChecked = document.querySelector('input[name="effort"]:checked');
    var rawTok = $('maxTokens').value.trim();
    var body = {
      temperature: parseFloat($('temperature').value) || 1,
      topP: parseFloat($('topP').value) || 1,
      maxTokens: rawTok === '' ? 0 : (parseInt(rawTok, 10) || 0),
      thinking: $('thinking').checked,
      effort: effChecked ? effChecked.value : 'low',
      model: $('model').value.trim(),
      provider: $('provider').value,
      baseUrl: $('baseUrl').value.trim(),
      apiPath: $('apiPath').value.trim(),
      customPrompt: $('customPrompt').value,
      quickInputs: quickItems.map(function(x){ return x.trim(); }).filter(Boolean),
      apiKey: $('apiKey').value.trim(),
      skillName: $('skillName').value.trim(),
      skillContent: $('skillContent').value,
      skillFiles: pendingSkillFiles.map(function(f){
        return f.zipBase64 ? { name: f.name, zipBase64: f.zipBase64 } : { name: f.name, content: f.content };
      }),
      deleteSkills: Object.keys(deletedSkills),
      skillStates: installedSkills.filter(function(s){ return !deletedSkills[s.fileName]; }).map(function(s){
        return { fileName: s.fileName, enabled: !!s.enabled };
      }),
      chatImport: pendingChatFile && pendingChatFile.text ? pendingChatFile.text : $('chatImport').value,
      chatImportZipBase64: pendingChatFile && pendingChatFile.zipBase64 ? pendingChatFile.zipBase64 : '',
      chatImportName: pendingChatFile ? pendingChatFile.name : 'web_chat.json'
    };
    fetch('/api/save?pin=' + encodeURIComponent(CUR), {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body)
    })
      .then(function(r){ return r.json(); })
      .then(function(j){
        if (j.ok) {
          pendingSkillFiles = [];
          pendingChatFile = null;
          $('skillContent').value = '';
          $('skillName').value = '';
          $('chatImport').value = '';
          $('apiKey').value = '';
          renderSkillPicked();
          renderChatPicked();
          showToast($('saveMsg'), j.message || '已保存到手表', 'ok');
          loadConfig(true);
        } else {
          showToast($('saveMsg'), j.error || '保存失败', 'err');
        }
      })
      .catch(function(){ showToast($('saveMsg'), '保存失败：网络连接中断', 'err'); })
      .finally(function(){
        btn.disabled = false;
        btn.textContent = '保存到手表';
      });
  });
})();
</script></body></html>
        """
    }
}
