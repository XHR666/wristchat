package io.github.xhr666.wristchat.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** 极简 HTTP POST/GET(零第三方依赖) */
object Http {
    const val CONNECT_TIMEOUT = 15000
    const val READ_TIMEOUT_CHAT = 90000
    const val READ_TIMEOUT_QUICK = 20000

    fun postJson(
        url: String,
        body: String,
        bearer: String? = null,
        timeoutMs: Int = READ_TIMEOUT_CHAT,
        extraHeaders: Map<String, String> = emptyMap(),
        userAgent: String = "",
    ): Pair<Int, String> {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT
            readTimeout = timeoutMs
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            if (userAgent.isNotBlank()) setRequestProperty("User-Agent", userAgent)
            bearer?.let { setRequestProperty("Authorization", "Bearer $it") }
            extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        return try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.use { it.readAllBytesSafe() } ?: ""
            code to text
        } finally {
            conn.disconnect()
        }
    }

    /** 按行读 SSE。成功时 onLine 收到每一行,返回 (code, "");失败时返回错误正文。 */
    fun postJsonStream(
        url: String,
        body: String,
        bearer: String? = null,
        timeoutMs: Int = READ_TIMEOUT_CHAT,
        userAgent: String = "",
        onLine: (String) -> Unit,
    ): Pair<Int, String> {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT
            readTimeout = timeoutMs
            doOutput = true
            setFixedLengthStreamingMode(bytes.size)
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "text/event-stream")
            setRequestProperty("Accept-Encoding", "identity")
            if (userAgent.isNotBlank()) setRequestProperty("User-Agent", userAgent)
            bearer?.let { setRequestProperty("Authorization", "Bearer $it") }
        }
        return try {
            conn.outputStream.use { it.write(bytes) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.use { it.readAllBytesSafe() } ?: ""
                return code to err
            }
            conn.inputStream.reader(Charsets.UTF_8).use { reader ->
                val buf = CharArray(128)
                val pending = StringBuilder()
                while (true) {
                    val n = reader.read(buf)
                    if (n < 0) break
                    pending.append(buf, 0, n)
                    while (true) {
                        val nl = pending.indexOf("\n")
                        if (nl < 0) break
                        val line = pending.substring(0, nl).trimEnd('\r')
                        pending.delete(0, nl + 1)
                        if (line.isNotEmpty()) onLine(line)
                    }
                }
                val tail = pending.toString().trim()
                if (tail.isNotEmpty()) onLine(tail)
            }
            code to ""
        } finally {
            conn.disconnect()
        }
    }

    fun get(
        url: String,
        bearer: String? = null,
        timeoutMs: Int = READ_TIMEOUT_QUICK,
        extraHeaders: Map<String, String> = emptyMap(),
    ): Pair<Int, String> {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT
            readTimeout = timeoutMs
            bearer?.let { setRequestProperty("Authorization", "Bearer $it") }
            extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.use { it.readAllBytesSafe() } ?: ""
            code to text
        } finally {
            conn.disconnect()
        }
    }

    fun getBytes(url: String, bearer: String? = null): Pair<Int, ByteArray> {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT
            readTimeout = READ_TIMEOUT_QUICK
            bearer?.let { setRequestProperty("Authorization", "Bearer $it") }
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val data = stream?.use { it.readBytes() } ?: ByteArray(0)
            code to data
        } finally {
            conn.disconnect()
        }
    }

    private fun InputStream.readAllBytesSafe(): String {
        val bos = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var n: Int
        while (read(buf).also { n = it } != -1) bos.write(buf, 0, n)
        return String(bos.toByteArray(), Charsets.UTF_8)
    }

    fun jsonObject(s: String): JSONObject = JSONObject(s)
    fun jsonArray(s: String): JSONArray = JSONArray(s)
}
