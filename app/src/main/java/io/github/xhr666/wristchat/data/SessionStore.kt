package io.github.xhr666.wristchat.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** 会话持久化:filesDir/sessions/<id>.json,每条消息含 usage/费用/思维链 */
data class ChatMessage(
    val role: String,          // user / assistant / system
    val content: String,
    val imgs: List<String> = emptyList(),   // 图片附件文件名(filesDir/attachments/),仅 user 消息,可多张
    val reasoning: String = "",
    val reasoningMs: Long = 0,
    val serverToolCalls: String = "",
    val citations: String = "",
    val toolNote: String = "",
    val incomplete: Boolean = false,
    val ts: Long = System.currentTimeMillis(),
    val usage: TokenUsage? = null,
    val cost: Double = 0.0,
    val toolCalls: List<ToolCall> = emptyList(),
) {
    /** 首张图片(兼容旧代码) */
    val img: String? get() = imgs.firstOrNull()
}

data class ToolCall(val id: String, val name: String, val arguments: String)

data class TokenUsage(
    val promptTokens: Int = 0,
    val cacheHit: Int = 0,
    val cacheMiss: Int = 0,
    val completionTokens: Int = 0,
    val totalTokens: Int = 0,
    val reasoningTokens: Int = 0,
) {
    fun cacheHitRate(): Float =
        if (promptTokens > 0) cacheHit.toFloat() / promptTokens else 0f

    fun counted(): Boolean =
        totalTokens > 0 || completionTokens > 0 || promptTokens > 0 || reasoningTokens > 0

    /** 续写是另一次请求。上下文用新请求的 prompt，输出和总 tokens 累加，避免把旧上下文再加一遍。 */
    fun withContinuation(next: TokenUsage): TokenUsage = copy(
        promptTokens = next.promptTokens,
        cacheHit = cacheHit + next.cacheHit,
        cacheMiss = cacheMiss + next.cacheMiss,
        completionTokens = completionTokens + next.completionTokens,
        totalTokens = totalTokens + next.totalTokens,
        reasoningTokens = reasoningTokens + next.reasoningTokens,
    )
}

data class Session(
    val id: String,
    var title: String,
    var createdAt: Long,
    var updatedAt: Long,
    val messages: MutableList<ChatMessage> = mutableListOf(),
    // 累计用量
    var totalTokens: Long = 0,
    var totalCacheHit: Long = 0,
    var totalCacheMiss: Long = 0,
    var totalCompletionTokens: Long = 0,
    var totalCost: Double = 0.0,
    var totalRequests: Int = 0,
    // 压缩标记
    var compressedCount: Int = 0,
)

class SessionStore(private val context: Context) {

    /**
     * 安全解析 messages 字段。
     * 旧写法 `JSONArray(x.let { if (..) it else JSONArray() })` 会被解析成 JSONArray(Object),
     * 而该构造器只接受集合/数组、不接受字符串 → 每个会话文件都抛异常(会话列表一直空的根因)。
     */
    private fun msgsOf(o: JSONObject): JSONArray {
        val raw = o.opt("messages")
        val text = when (raw) {
            is JSONArray -> return raw
            is String -> raw
            null -> "[]"
            else -> raw.toString()
        }
        return try { JSONArray(text) } catch (e: Exception) { JSONArray() }
    }

    private val dir: File = File(context.filesDir, "sessions").apply { mkdirs() }

    fun list(): List<Session> =
        dir.listFiles()?.filter { it.name.endsWith(".json") && !it.name.endsWith(".tmp") }
            ?.mapNotNull { load(it) }
            ?.sortedByDescending { it.updatedAt } ?: emptyList()

    /** 只取最近更新的一个会话(冷启动用,只解析 1 个文件,避免全量解析卡主线程) */
    fun latest(): Session? {
        val f = dir.listFiles()?.filter { it.name.endsWith(".json") && !it.name.endsWith(".tmp") }
            ?.maxByOrNull { it.lastModified() } ?: return null
        return load(f)
    }

    /** 会话摘要(列表用):不加载每条消息正文,只取数量/标题/费用,省内存 */
    data class SessionBrief(
        val id: String,
        val title: String,
        val updatedAt: Long,
        val totalCost: Double,
        val msgCount: Int,
    )

    fun briefs(): List<SessionBrief> {
        val files = dir.listFiles()?.filter { it.name.endsWith(".json") && !it.name.endsWith(".tmp") }
            ?: return emptyList()
        val existing = HashSet<String>(files.size * 2)
        val out = ArrayList<SessionBrief>(files.size)
        for (f in files) {
            existing.add(f.name)
            try {
                val brief = sharedBriefCache.getOrLoad(f.name, f.lastModified(), f.length()) {
                    loadBriefFromFile(f)
                }
                if (brief != null) out.add(brief)
            } catch (e: Exception) {
                AppLog.i("sess", "bad ${f.name}: ${e.javaClass.simpleName}")
            }
        }
        sharedBriefCache.prune(existing)
        out.sortByDescending { it.updatedAt }
        return out
    }

    private fun loadBriefFromFile(f: File): SessionBrief? {
        val head = readHeadPrefix(f, BRIEF_HEAD_BYTES)
        parseBriefHeaderPrefix(head)?.let { return it }
        val raw = f.readText()
        parseBriefHeaderFast(raw)?.let { return it }
        val o = JSONObject(raw)
        val msgs = msgsOf(o)
        var msgCost = 0.0
        for (i in 0 until msgs.length()) {
            val c = msgs.optJSONObject(i)?.optDouble("cost", 0.0) ?: 0.0
            if (c.isFinite() && c > 0.0) msgCost += c
        }
        val stored = o.optDouble("totalCost", 0.0)
        val briefCost = SessionAccounts.displayCost(if (stored.isNaN()) 0.0 else stored, listOf(msgCost))
        return SessionBrief(
            id = o.optString("id"),
            title = o.optString("title", "新会话"),
            updatedAt = o.optLong("updatedAt"),
            totalCost = briefCost,
            msgCount = msgs.length(),
        )
    }

    private fun readHeadPrefix(f: File, maxBytes: Int): String {
        val buf = ByteArray(maxBytes)
        val n = java.io.FileInputStream(f).use { it.read(buf) }
        return if (n <= 0) "" else String(buf, 0, n, Charsets.UTF_8)
    }

    fun load(id: String): Session? = load(File(dir, "$id.json"))

    private fun load(f: File): Session? = try {
        val o = JSONObject(f.readText())
        val msgs = msgsOf(o)
        Session(
            id = o.getString("id"),
            title = o.optString("title", "新会话"),
            createdAt = o.optLong("createdAt", 0L),
            updatedAt = o.optLong("updatedAt", 0L),
            messages = (0 until msgs.length()).mapNotNull { i ->
                val m = msgs.optJSONObject(i) ?: return@mapNotNull null
                ChatMessage(
                    role = m.optString("role"),
                    content = m.optString("content"),
                    imgs = m.optJSONArray("imgs")?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).takeIf { s2 -> s2.isNotBlank() } } }
                        ?: listOfNotNull(m.optString("img").takeIf { it.isNotBlank() }),
                    reasoning = m.optString("reasoning"),
                    reasoningMs = m.optLong("reasoningMs"),
                    serverToolCalls = m.optString("serverToolCalls"),
                    citations = m.optString("citations"),
                    toolNote = m.optString("toolNote"),
                    incomplete = m.optBoolean("incomplete"),
                    ts = m.optLong("ts"),
                    usage = m.optJSONObject("usage")?.let { u ->
                        TokenUsage(
                            u.optInt("prompt"), u.optInt("hit"), u.optInt("miss"),
                            u.optInt("completion"), u.optInt("total"), u.optInt("reasoning"),
                        )
                    },
                    cost = m.optDouble("cost"),
                )
            }.toMutableList(),
            totalTokens = o.optLong("totalTokens"),
            totalCacheHit = o.optLong("totalCacheHit"),
            totalCacheMiss = o.optLong("totalCacheMiss"),
            totalCompletionTokens = o.optLong("totalCompletionTokens"),
            totalCost = o.optDouble("totalCost"),
            totalRequests = o.optInt("totalRequests"),
            compressedCount = o.optInt("compressedCount"),
        ).also { reconcile(it) }
    } catch (e: Exception) { null }

    /**
     * 用消息上的 usage/cost 补齐会话头。
     * 发送路径曾经只把花费写在消息上,会话头停在 0 或只含标题请求。
     */
    fun reconcile(s: Session) {
        var cost = 0.0
        var hit = 0L
        var miss = 0L
        var tokens = 0L
        var comp = 0L
        var req = 0
        for (m in s.messages) {
            if (m.cost.isFinite() && m.cost > 0.0) cost += m.cost
            val u = m.usage ?: continue
            hit += u.cacheHit.toLong()
            miss += u.cacheMiss.toLong()
            tokens += u.totalTokens.toLong()
            comp += u.completionTokens.toLong()
            req += 1
        }
        if (req > 0) {
            s.totalCacheHit = hit
            s.totalCacheMiss = miss
            s.totalTokens = tokens
            s.totalCompletionTokens = comp
            if (s.totalRequests < req) s.totalRequests = req
        }
        s.totalCost = SessionAccounts.displayCost(s.totalCost, listOf(cost))
    }

    fun diskStamp(id: String): Long = File(dir, "$id.json").lastModified()

    fun save(s: Session) {
        s.updatedAt = System.currentTimeMillis()
        val msgs = JSONArray()
        s.messages.forEach { m ->
            msgs.put(
                JSONObject().apply {
                    put("role", m.role)
                    put("content", m.content)
                    if (m.imgs.isNotEmpty()) {
                        put("imgs", org.json.JSONArray(m.imgs))
                        put("img", m.imgs.first())   // 兼容旧版本
                    }
                    put("reasoning", m.reasoning)
                    if (m.reasoningMs > 0) put("reasoningMs", m.reasoningMs)
                    if (m.serverToolCalls.isNotBlank()) put("serverToolCalls", m.serverToolCalls)
                    if (m.citations.isNotBlank()) put("citations", m.citations)
                    if (m.toolNote.isNotBlank()) put("toolNote", m.toolNote)
                    if (m.incomplete) put("incomplete", true)
                    put("ts", m.ts)
                    m.usage?.let { u ->
                        put("usage", JSONObject().apply {
                            put("prompt", u.promptTokens); put("hit", u.cacheHit)
                            put("miss", u.cacheMiss); put("completion", u.completionTokens)
                            put("total", u.totalTokens); put("reasoning", u.reasoningTokens)
                        })
                    }
                    put("cost", m.cost)
                }
            )
        }
        val o = JSONObject().apply {
            put("id", s.id)
            put("title", s.title)
            put("createdAt", s.createdAt)
            put("updatedAt", s.updatedAt)
            put("msgCount", s.messages.size)
            put("totalTokens", s.totalTokens)
            put("totalCacheHit", s.totalCacheHit)
            put("totalCacheMiss", s.totalCacheMiss)
            put("totalCompletionTokens", s.totalCompletionTokens)
            put("totalCost", s.totalCost)
            put("totalRequests", s.totalRequests)
            put("compressedCount", s.compressedCount)
            put("messages", msgs.toString())
        }
        // 原子写:先写 .tmp 再 rename,防崩溃损坏
        val target = File(dir, "${s.id}.json")
        val tmp = File(dir, "${s.id}.json.tmp")
        tmp.writeText(o.toString())
        if (!tmp.renameTo(target)) { target.writeText(o.toString()); tmp.delete() }
    }

    fun delete(id: String) {
        File(dir, "$id.json").delete()
        Attachments.deleteForSession(context, id)
    }

    fun clear() {
        dir.listFiles()?.forEach { it.delete() }
        Attachments.clearAll(context)
    }

    fun totalSizeBytes(): Long =
        dir.listFiles()?.sumOf { it.length() } ?: 0L

    /** 会话数量上限:仅统计用,不自动删除(用户数据优先,删除只由用户手动触发) */
    fun enforceLimit(max: Int = 20) {
        try {
            val files = dir.listFiles()?.filter { it.name.endsWith(".json") && !it.name.endsWith(".tmp") } ?: return
            if (files.size <= max) return
            files.sortedBy { it.lastModified() }.take(files.size - max).forEach { it.delete() }
        } catch (_: Exception) {}
    }

    fun create(title: String = "新会话"): Session {
        val s = Session(id = UUID.randomUUID().toString().replace("-", "").take(16), title = title, createdAt = System.currentTimeMillis(), updatedAt = System.currentTimeMillis())
        save(s)
        return s
    }

    /** 追加消息并累计用量 */
    fun appendMessage(s: Session, m: ChatMessage) {
        s.messages.add(m)
        m.usage?.let { u ->
            s.totalTokens += u.totalTokens
            s.totalCacheHit += u.cacheHit
            s.totalCacheMiss += u.cacheMiss
            s.totalCompletionTokens += u.completionTokens
            s.totalRequests += 1
        }
        s.totalCost += m.cost
        save(s)
    }

    fun rename(s: Session, title: String) {
        s.title = title
        save(s)
    }

    /** 仅累计用量/费用(自动标题等不产生消息的请求),计入会话统计 */
    fun addUsageOnly(s: Session, usage: TokenUsage?, cost: Double) {
        usage?.let { u ->
            s.totalTokens += u.totalTokens
            s.totalCacheHit += u.cacheHit
            s.totalCacheMiss += u.cacheMiss
            s.totalCompletionTokens += u.completionTokens
            s.totalRequests += 1
        }
        s.totalCost += cost
        save(s)
    }

    /** 导出会话文件本身。会话文件里没有密钥。 */
    fun exportBody(): String {
        val arr = JSONArray()
        dir.listFiles()?.filter { it.isFile && it.name.endsWith(".json") }?.sortedBy { it.name }?.forEach { f ->
            runCatching { arr.put(JSONObject(f.readText())) }
        }
        return arr.toString()
    }

    companion object {
        private const val BRIEF_HEAD_BYTES = 2048
        private val sharedBriefCache = SessionBriefCache()

        /**
         * 仅凭文件前 2KB 截断前缀提取顶层摘要字段：遇 `messages` 或头部字段齐备立即返回，
         * 无需读取数 MB 正文；老格式无 `msgCount` 返回 null 交完整解析兜底。
         */
        fun parseBriefHeaderPrefix(prefix: String): SessionBrief? {
            if (!prefix.contains("\"msgCount\"")) return null
            var id: String? = null
            var title = "新会话"
            var updatedAt = 0L
            var totalCost = 0.0
            var msgCount = -1

            var i = prefix.indexOf('{')
            if (i < 0) return null
            i++
            val n = prefix.length
            while (i < n) {
                while (i < n && (prefix[i].isWhitespace() || prefix[i] == ',')) i++
                if (i >= n || prefix[i] == '}') break
                if (prefix[i] != '"') break
                val keyRes = readJsonString(prefix, i) ?: break
                val key = keyRes.first
                i = keyRes.second
                while (i < n && prefix[i].isWhitespace()) i++
                if (i >= n || prefix[i] != ':') break
                i++
                while (i < n && prefix[i].isWhitespace()) i++
                if (i >= n) break
                if (key == "messages") {
                    if (id != null && msgCount >= 0) break
                    val next = skipJsonValue(prefix, i)
                    if (next < 0) break
                    i = next
                    continue
                }
                when (key) {
                    "id" -> {
                        val v = readJsonString(prefix, i) ?: break
                        id = v.first
                        i = v.second
                    }
                    "title" -> {
                        val v = readJsonString(prefix, i) ?: break
                        title = v.first.ifBlank { "新会话" }
                        i = v.second
                    }
                    "updatedAt" -> {
                        val v = readJsonPrimitive(prefix, i)
                        updatedAt = v.first.toLongOrNull() ?: 0L
                        i = v.second
                    }
                    "totalCost" -> {
                        val v = readJsonPrimitive(prefix, i)
                        totalCost = v.first.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
                        i = v.second
                    }
                    "msgCount" -> {
                        val v = readJsonPrimitive(prefix, i)
                        msgCount = v.first.toIntOrNull() ?: -1
                        i = v.second
                    }
                    else -> {
                        val next = skipJsonValue(prefix, i)
                        if (next < 0) break
                        i = next
                    }
                }
            }
            if (id.isNullOrBlank() || msgCount < 0) return null
            return SessionBrief(id = id, title = title, updatedAt = updatedAt, totalCost = totalCost, msgCount = msgCount)
        }

        /**
         * 轻量顶层 JSON 字段快读：直接从会话头提取摘要，跳过庞大的 `messages` 字段，
         * 避免多会话/长会话场景在会话列表或冷启动时反序列化全部历史消息。
         * 老格式（无 `msgCount` 字段）返回 null，交由完整解析兜底。
         */
        fun parseBriefHeaderFast(raw: String): SessionBrief? = parseBriefHeaderPrefix(raw)

        private fun readJsonString(s: String, openQuote: Int): Pair<String, Int>? {
            if (openQuote >= s.length || s[openQuote] != '"') return null
            val sb = StringBuilder()
            var i = openQuote + 1
            while (i < s.length) {
                val ch = s[i]
                if (ch == '\\' && i + 1 < s.length) {
                    val nxt = s[i + 1]
                    when (nxt) {
                        '"', '\\', '/' -> { sb.append(nxt); i += 2 }
                        'n' -> { sb.append('\n'); i += 2 }
                        'r' -> { sb.append('\r'); i += 2 }
                        't' -> { sb.append('\t'); i += 2 }
                        'u' -> {
                            if (i + 5 < s.length) {
                                val code = s.substring(i + 2, i + 6).toIntOrNull(16)
                                if (code != null) sb.append(code.toChar())
                                i += 6
                            } else i += 2
                        }
                        else -> { sb.append(nxt); i += 2 }
                    }
                    continue
                }
                if (ch == '"') return sb.toString() to (i + 1)
                sb.append(ch)
                i++
            }
            return null
        }

        private fun readJsonPrimitive(s: String, start: Int): Pair<String, Int> {
            var i = start
            while (i < s.length && s[i] !in ",}\n\r\t ") i++
            return s.substring(start, i) to i
        }

        private fun skipJsonValue(s: String, start: Int): Int {
            if (start >= s.length) return -1
            return when (s[start]) {
                '"' -> {
                    var i = start + 1
                    while (i < s.length) {
                        if (s[i] == '\\') { i += 2; continue }
                        if (s[i] == '"') return i + 1
                        i++
                    }
                    -1
                }
                '{', '[' -> {
                    val open = s[start]
                    val close = if (open == '{') '}' else ']'
                    var depth = 0
                    var inStr = false
                    var i = start
                    while (i < s.length) {
                        val ch = s[i]
                        if (inStr) {
                            if (ch == '\\') { i += 2; continue }
                            if (ch == '"') inStr = false
                        } else {
                            when (ch) {
                                '"' -> inStr = true
                                open -> depth++
                                close -> {
                                    depth--
                                    if (depth == 0) return i + 1
                                }
                            }
                        }
                        i++
                    }
                    -1
                }
                else -> readJsonPrimitive(s, start).second
            }
        }
    }
}

/** 按 (文件名, 修改时间, 字节长度) 缓存会话摘要，避免重复滑入会话页/余额页反复读盘。 */
class SessionBriefCache {
    private data class Entry(val mtime: Long, val length: Long, val brief: SessionStore.SessionBrief)
    private val map = java.util.concurrent.ConcurrentHashMap<String, Entry>()

    fun getOrLoad(
        fileName: String,
        mtime: Long,
        length: Long,
        loader: () -> SessionStore.SessionBrief?,
    ): SessionStore.SessionBrief? {
        val hit = map[fileName]
        if (hit != null && hit.mtime == mtime && hit.length == length) return hit.brief
        val loaded = loader() ?: return null
        map[fileName] = Entry(mtime, length, loaded)
        return loaded
    }

    fun prune(existingNames: Set<String>) {
        val it = map.keys.iterator()
        while (it.hasNext()) {
            if (it.next() !in existingNames) it.remove()
        }
    }
}
