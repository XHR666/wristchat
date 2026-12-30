package io.github.xhr666.wristchat.ui.chat

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import io.github.xhr666.wristchat.WristChatApp
import io.github.xhr666.wristchat.data.ChatMessage
import io.github.xhr666.wristchat.data.Notices
import io.github.xhr666.wristchat.data.ChatRepository
import io.github.xhr666.wristchat.data.ChatResult
import io.github.xhr666.wristchat.data.MemoryStore
import io.github.xhr666.wristchat.data.Session
import io.github.xhr666.wristchat.data.SessionStore
import io.github.xhr666.wristchat.data.SettingsStore
import io.github.xhr666.wristchat.data.SkillStore
import io.github.xhr666.wristchat.data.TokenUsage
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class ConvDetails(
    val totalTokens: Long,
    val cacheHitRate: Float,
    val contextTokens: Int,
    val contextWindow: Int,
    val messageCount: Int,
    val totalCost: Double,
    val requests: Int,
    val compressed: Int,
)

class ChatViewModel(app: Application) : AndroidViewModel(app) {

    val settings: SettingsStore = (app as WristChatApp).settings
    private val sessionStore = SessionStore(app)
    private val memoryStore = MemoryStore(app)
    private val skillStore = SkillStore(app)
    private val repo = ChatRepository(settings, memoryStore, app)

    private val _session = MutableLiveData<Session>()
    val session: LiveData<Session> = _session

    private val _draft = MutableLiveData("")
    val draft: LiveData<String> = _draft

    private val _sending = MutableLiveData(false)
    val sending: LiveData<Boolean> = _sending

    private val _status = MutableLiveData<String?>(null)
    val status: LiveData<String?> = _status

    private val _quickInputs = MutableLiveData<List<String>>(emptyList())
    val quickInputs: LiveData<List<String>> = _quickInputs

    private val _quickPanelVisible = MutableLiveData(false)
    val quickPanelVisible: LiveData<Boolean> = _quickPanelVisible

    private val _details = MutableLiveData<ConvDetails?>(null)
    val details: LiveData<ConvDetails?> = _details

    private val _title = MutableLiveData("")
    val title: LiveData<String> = _title

    /** 正在流式输出的正文。直接 post,不经过会在主线程写盘的队列。 */
    private val _liveContent = MutableLiveData("")
    val liveContent: LiveData<String> = _liveContent
    private val _liveReason = MutableLiveData("")
    val liveReason: LiveData<String> = _liveReason
    private val _liveTool = MutableLiveData("")
    val liveTool: LiveData<String> = _liveTool

    /** 流式增量不会换 Session 实例,用这个计数让界面重组。 */
    private val _frame = MutableLiveData(0)
    val frame: LiveData<Int> = _frame

    /** 正在流式输出的那条助手消息;0 表示没有。 */
    private val _streamingTs = MutableLiveData(0L)
    val streamingTs: LiveData<Long> = _streamingTs

    /** 这条思考开始的时间,供界面每秒刷新用时。 */
    private val _thinkStart = MutableLiveData(0L)
    val thinkStartMs: LiveData<Long> = _thinkStart
    private var thinkStart = 0L

    /** 已经看过的会话文件时间。磁盘比这新，说明界面漏掉了一次保存。 */
    @Volatile private var seenStamp = 0L

    private fun persist(s: Session) {
        sessionStore.save(s)
        seenStamp = sessionStore.diskStamp(s.id)
    }

    /** 网络波动后界面还停在旧列表时，把磁盘上更新的会话补回来。生成中不用磁盘覆盖内存。读文件放在后台。 */
    suspend fun catchUpFromDisk() {
        if (_sending.value == true) return
        val cur = _session.value ?: return
        val loaded = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val stamp = sessionStore.diskStamp(cur.id)
            if (stamp <= seenStamp) return@withContext null
            val fresh = sessionStore.load(cur.id) ?: return@withContext null
            stamp to fresh
        } ?: return
        if (_sending.value == true) return
        val (stamp, fresh) = loaded
        seenStamp = stamp
        val last = cur.messages.lastOrNull()
        val next = fresh.messages.lastOrNull()
        val same = fresh.messages.size == cur.messages.size &&
            last?.content == next?.content && last?.reasoning == next?.reasoning && last?.incomplete == next?.incomplete
        if (same) return
        _session.value = fresh
        _title.value = fresh.title
        bump()
    }

    private val _sessions = MutableLiveData<List<SessionStore.SessionBrief>>(emptyList())
    val sessions: LiveData<List<SessionStore.SessionBrief>> = _sessions

    init {
        _quickInputs.value = settings.getQuickInputs()
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val savedDraft = io.github.xhr666.wristchat.data.DraftStore.load(app)
            if (savedDraft.isNotEmpty()) _draft.postValue(savedDraft)
            val s = if (settings.newSessionOnLaunch) sessionStore.create()
                else sessionStore.latest() ?: sessionStore.create()
            val stamp = sessionStore.diskStamp(s.id)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                _session.value = s
                seenStamp = stamp
                _title.value = s.title
                refreshDetails()
            }
            // 当前会话就绪后立刻按 2KB 头部前缀预填会话摘要，滑入负一屏零等待
            _sessions.postValue(sessionStore.briefs())
        }
        // 技能目录扫描延后，避开冷启动首帧与首次滑页
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            kotlinx.coroutines.delay(2500)
            SkillStoreProviderInject.refresh(skillStore)
        }
    }

    fun loadOrCreateSession() {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val s = sessionStore.latest() ?: sessionStore.create()
            val stamp = sessionStore.diskStamp(s.id)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                _session.value = s
                seenStamp = stamp
                _title.value = s.title
                refreshDetails()
            }
        }
    }

    /** 全量会话列表(负一屏/删除后刷新):解析放 IO 线程,避免主线程卡顿 */
    fun refreshSessions() {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            _sessions.postValue(sessionStore.briefs())
        }
    }

    /** 负一屏选择会话(草稿保留):单文件解析,切换后会话完整加载 */
    fun setCurrentSession(id: String) {
        val old = _session.value
        if (old != null && old.id != id && old.messages.isEmpty() && old.title == "新会话") {
            viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { sessionStore.delete(old.id) }
        }
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val s = sessionStore.load(id) ?: return@launch
            val stamp = sessionStore.diskStamp(s.id)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                _session.value = s
                seenStamp = stamp
                _title.value = s.title
                refreshDetails()
            }
        }
    }

    /** 负一屏删除会话 */
    fun deleteSession(id: String) {
        val wasCurrent = _session.value?.id == id
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            sessionStore.delete(id)
            refreshSessions()
            if (wasCurrent) loadOrCreateSession()
        }
    }

    /** 手动重命名会话 */
    fun renameSession(id: String, title: String) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val s = sessionStore.load(id) ?: return@launch
            sessionStore.rename(s, title)
            refreshSessions()
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                if (_session.value?.id == id) {
                    _session.value?.title = title
                    _title.value = title
                }
            }
        }
    }

    private var draftSaveJob: kotlinx.coroutines.Job? = null

    /** 输入即存(400ms 防抖),关后台/重启也能恢复未发送内容 */
    fun setDraft(text: String) {
        _draft.value = text
        draftSaveJob?.cancel()
        draftSaveJob = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            kotlinx.coroutines.delay(400)
            io.github.xhr666.wristchat.data.DraftStore.save(getApplication(), text)
        }
    }

    /** 立即落盘(返回/发送时调用) */
    fun saveDraftNow() {
        draftSaveJob?.cancel()
        val t = _draft.value ?: ""
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            io.github.xhr666.wristchat.data.DraftStore.save(getApplication(), t)
        }
    }

    /** 图片上传辅助 */
    fun currentSessionId(): String? = _session.value?.id
    fun providerIsDeepSeek(): Boolean = settings.providerId == SettingsStore.PROVIDER_DEEPSEEK
    fun modelSupportsVision(): Boolean =
        io.github.xhr666.wristchat.data.ChatRepository.supportsVision(settings.model)
    fun switchToVisionModel() {
        settings.model = io.github.xhr666.wristchat.data.ChatRepository.VISION_MODEL
    }

    fun clearDraft() {
        // 关键:取消挂起的 400ms 防抖写回,否则刚发送的内容会被写回草稿(重启后"复活")
        draftSaveJob?.cancel()
        draftSaveJob = null
        _draft.value = ""
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            io.github.xhr666.wristchat.data.DraftStore.clear(getApplication())
        }
    }

    fun toggleQuickPanel() {
        _quickInputs.value = settings.getQuickInputs()
        _quickPanelVisible.value = !(_quickPanelVisible.value ?: false)
    }

    fun useQuickInput(text: String) {
        setDraft(QuickDraft.append(_draft.value.orEmpty(), text))
        _quickPanelVisible.value = false
    }

    fun refreshQuickInputs() { _quickInputs.value = settings.getQuickInputs() }

    fun newSession() {
        // 已经在一个空的新会话里就不要再建一个(否则会堆出一串空会话)
        val cur = _session.value
        if (cur != null && cur.messages.isEmpty() && cur.title == "新会话") return
        clearDraft()
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val s = sessionStore.create()
            val stamp = sessionStore.diskStamp(s.id)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                _session.value = s
                seenStamp = stamp
                _title.value = s.title
                refreshSessions()
                refreshDetails()
            }
        }
    }

    fun clearMessages() {
        _session.value?.let { s ->
            s.messages.clear()
            s.totalTokens = 0; s.totalCacheHit = 0; s.totalCacheMiss = 0
            s.totalCompletionTokens = 0; s.totalCost = 0.0; s.totalRequests = 0
            s.compressedCount = 0
            val snap = s.copy(messages = mutableListOf())
            _session.value = s
            bump()
            refreshDetails()
            viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                io.github.xhr666.wristchat.data.Attachments.deleteForSession(getApplication(), snap.id)
                persist(snap)
                refreshSessions()
            }
        }
    }

    fun refreshDetails() {
        val s = _session.value ?: return
        _details.value = detailsOf(s)
    }

    private fun detailsOf(s: Session): ConvDetails {
        sessionStore.reconcile(s)
        val lastUsage = s.messages.lastOrNull { it.usage != null }?.usage
        return ConvDetails(
            totalTokens = s.totalTokens,
            cacheHitRate = io.github.xhr666.wristchat.data.SessionAccounts.cacheHitRate(
                s.totalCacheHit, s.totalCacheMiss, 0, 0),
            contextTokens = lastUsage?.promptTokens ?: 0,
            contextWindow = settings.contextWindow,
            messageCount = s.messages.size,
            totalCost = s.totalCost,
            requests = s.totalRequests,
            compressed = s.compressedCount,
        )
    }

    /** 处理斜杠命令,返回 true 表示已消费(不发送给模型) */
    private fun handleSlash(text: String): Boolean {
        if (!text.startsWith("/")) return false
        val parts = text.split(Regex("\\s+"), limit = 2)
        return when (parts[0]) {
            "/new" -> { newSession(); flashStatus("已新建会话"); true }
            "/clear" -> { clearMessages(); flashStatus("已清空当前会话"); true }
            "/remember" -> {
                val content = parts.getOrNull(1)?.trim()
                if (content.isNullOrBlank()) pushLocal("用法:/remember 内容") else { memoryStore.add(content); pushLocal("已记住") }
                true
            }
            "/memories" -> {
                val list = memoryStore.list()
                pushLocal(if (list.isEmpty()) "暂无记忆" else list.joinToString("\n") { "${it.id}: ${it.content.take(60)}" })
                true
            }
            "/forget" -> {
                val id = parts.getOrNull(1)?.trim()
                if (id.isNullOrBlank()) pushLocal("用法:/forget <id>") else { memoryStore.delete(id); pushLocal("已删除 $id") }
                true
            }
            "/skills" -> {
                val list = skillStore.scan()
                pushLocal(if (list.isEmpty()) "暂无技能" else list.joinToString("\n") { "${if (it.enabled) "✓" else "○"} ${it.name}" })
                true
            }
            "/on", "/off" -> {
                val name = parts.getOrNull(1)?.trim()
                if (name.isNullOrBlank()) { pushLocal("用法:${parts[0]} <技能名>"); return true }
                val match = skillStore.scan().firstOrNull { it.name.contains(name, ignoreCase = true) || it.fileName.contains(name, ignoreCase = true) }
                if (match == null) pushLocal("未找到技能:$name") else {
                    skillStore.setEnabled(match.fileName, parts[0] == "/on")
                    SkillStoreProviderInject.refresh(skillStore)
                    pushLocal("${if (parts[0] == "/on") "已启用" else "已禁用"}:${match.name}")
                }
                true
            }
            else -> false
        }
    }

    /** 提示只显示一次:2.5 秒后自动清空(否则页面重组会重复弹) */
    private fun flashStatus(text: String) {
        _status.value = text
        viewModelScope.launch {
            kotlinx.coroutines.delay(2500)
            if (_status.value == text) _status.value = null
        }
    }

    private fun pushLocal(text: String) {
        val s = _session.value ?: return
        s.messages.add(ChatMessage(role = "assistant", content = text))
        val snap = s.copy(messages = s.messages.toMutableList())
        _session.value = s
        bump()
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { persist(snap) }
    }

    /** @return true 表示已受理(消息已入队);false 表示被拒绝(此时调用方要保留草稿) */
    fun send(text: String, imageFiles: List<String> = emptyList(), modelOverride: String? = null): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty() && imageFiles.isEmpty()) return false
        if (_sending.value == true) return false
        if (trimmed.isNotEmpty() && handleSlash(trimmed)) { clearDraft(); return true }

        val s = _session.value ?: return false
        val ts = System.currentTimeMillis()
        val userMsg = ChatMessage(role = "user", content = trimmed, imgs = imageFiles, ts = ts)
        // 先放进内存，落盘放到后台，点击不必等整份会话写完。
        s.messages.add(userMsg)
        val aiTs = ts + 1
        s.messages.add(ChatMessage(role = "assistant", content = "", ts = aiTs))
        _session.value = s
        bump()
        clearDraft()   // 纯图片消息也要清掉草稿文件,否则下次启动会把旧文本恢复出来
        refreshSessions()   // 立刻让左侧列表包含这个会话
        _sending.value = true
        thinkStart = 0L
        _thinkStart.value = 0L
        _streamingTs.value = aiTs
        _liveContent.value = ""
        _liveReason.value = ""
        _liveTool.value = ""

        viewModelScope.launch {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { persist(s) }
            // 上下文压缩检查
            maybeCompress(s)
            // 历史不含刚追加的这条用户消息和占位回复(仓库会把提问作为本轮带上去)
            val history = s.messages.filter { it !== userMsg && it.ts != aiTs }
            val keep = launch(kotlinx.coroutines.Dispatchers.IO) {
                var savedC = ""
                var savedR = ""
                var savedNote = ""
                while (isActive) {
                    kotlinx.coroutines.delay(500)
                    val c = _liveContent.value.orEmpty()
                    val r = _liveReason.value.orEmpty()
                    val note = _liveTool.value.orEmpty()
                    if (c.isEmpty() && r.isEmpty() && note.isEmpty()) continue
                    if (c == savedC && r == savedR && note == savedNote) continue
                    val snapshot = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        val elapsed = if (thinkStart == 0L) 0L else System.currentTimeMillis() - thinkStart
                        replaceAssistant(s, aiTs, c, r, null, 0.0, reasoningMs = elapsed, toolNote = note, incomplete = true)
                        s.copy(messages = s.messages.toMutableList())
                    }
                    persist(snapshot)
                    savedC = c
                    savedR = r
                    savedNote = note
                }
            }
            val result = repo.chat(history, trimmed, imageFiles = imageFiles,
                enableMemory = settings.memoryAuto && settings.providerId == SettingsStore.PROVIDER_DEEPSEEK,
                modelOverride = modelOverride,
                onStatus = { _status.postValue(it) },
                onPartial = if (settings.streamOutput) { c, r, note ->
                    _liveContent.postValue(c)
                    _liveReason.postValue(r)
                    _liveTool.postValue(note)
                    if (r.isNotEmpty() && thinkStart == 0L) {
                        thinkStart = System.currentTimeMillis()
                        _thinkStart.postValue(thinkStart)
                    }
                } else null,
            )
            keep.cancelAndJoin()
            when (result) {
                is ChatResult.Success -> {
                    val elapsed = if (thinkStart == 0L) 0L else System.currentTimeMillis() - thinkStart
                    replaceAssistant(s, aiTs, result.content, result.reasoning, result.usage, result.cost,
                        reasoningMs = elapsed, serverTools = result.serverToolCalls, citations = result.citations,
                        toolNote = result.toolNote, incomplete = false)
                    sessionStore.reconcile(s)
                    val snap = s.copy(messages = s.messages.toMutableList())
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { persist(snap) }
                    bump()
                    _status.value = null
                    if (result.memoryOps.isNotEmpty()) {
                        flashStatus("已更新 ${result.memoryOps.size} 条记忆")
                    }
                    if (settings.notifyReply && !(getApplication() as WristChatApp).appVisible) {
                        Notices.replyReady(getApplication())
                    }
                    refreshSessions()
                    maybeAutoTitle(s, trimmed, result.content)
                }
                is ChatResult.Error -> {
                    _status.value = result.message
                    val savedMsg = s.messages.lastOrNull { it.ts == aiTs }
                    val live = _liveContent.value.orEmpty().substringBefore("\n⚠️")
                    val saved = savedMsg?.content.orEmpty().substringBefore("\n⚠️")
                    val base = if (live.length >= saved.length) live else saved
                    val liveReason = _liveReason.value.orEmpty()
                    val reason = if (liveReason.length >= savedMsg?.reasoning.orEmpty().length) liveReason else savedMsg?.reasoning.orEmpty()
                    val text = if (base.isBlank()) "⚠️ ${result.message}" else "$base\n⚠️ ${result.message}"
                    val elapsed = if (thinkStart == 0L) savedMsg?.reasoningMs ?: 0L else System.currentTimeMillis() - thinkStart
                    replaceAssistant(s, aiTs, text, reason, savedMsg?.usage, savedMsg?.cost ?: 0.0,
                        reasoningMs = elapsed, toolNote = _liveTool.value.orEmpty(), incomplete = base.isNotBlank())
                    val snap = s.copy(messages = s.messages.toMutableList())
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { persist(snap) }
                    bump()
                }
            }
            _sending.value = false
            _streamingTs.value = 0L
            _liveContent.value = ""
            _liveReason.value = ""
            _liveTool.value = ""
            _thinkStart.value = 0L
            thinkStart = 0L
            refreshDetails()
        }
        return true
    }

    /** 把没写完的那条接着生成。应用被划掉之后，未完成标记还在，打开就能继续。 */
    fun continueLast() {
        if (_sending.value == true) return
        val s = _session.value ?: return
        val last = s.messages.lastOrNull() ?: return
        if (last.role != "assistant" || !last.incomplete) return
        val partial = last.content.substringBefore("\n⚠️")
        val history = s.messages.dropLast(1)
        val priorReason = last.reasoning
        val priorMs = last.reasoningMs
        thinkStart = System.currentTimeMillis()
        _thinkStart.value = thinkStart
        _sending.value = true
        _streamingTs.value = last.ts
        _liveContent.value = partial
        _liveReason.value = priorReason
        val started = thinkStart
        viewModelScope.launch {
            val updates = Channel<Pair<String, String>>(Channel.CONFLATED)
            val paint = launch(kotlinx.coroutines.Dispatchers.Main) {
                for ((extra, reason) in updates) {
                    val elapsed = io.github.xhr666.wristchat.data.StreamText.elapsed(started, System.currentTimeMillis(), priorMs)
                    val merged = io.github.xhr666.wristchat.data.StreamText.mergeReason(priorReason, reason)
                    val text = partial + extra
                    _liveContent.value = text
                    _liveReason.value = merged
                    replaceAssistant(s, last.ts, text, merged, last.usage, last.cost, reasoningMs = elapsed, incomplete = true)
                }
            }
            val keep = launch(kotlinx.coroutines.Dispatchers.IO) {
                var savedC = ""
                var savedR = ""
                while (isActive) {
                    kotlinx.coroutines.delay(500)
                    val c = _liveContent.value.orEmpty()
                    val r = _liveReason.value.orEmpty()
                    if (c.isEmpty() && r.isEmpty()) continue
                    if (c == savedC && r == savedR) continue
                    val snapshot = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        val elapsed = io.github.xhr666.wristchat.data.StreamText.elapsed(started, System.currentTimeMillis(), priorMs)
                        replaceAssistant(s, last.ts, c, r, last.usage, last.cost, reasoningMs = elapsed, incomplete = true)
                        s.copy(messages = s.messages.toMutableList())
                    }
                    persist(snapshot)
                    savedC = c
                    savedR = r
                }
            }
            val result = repo.continuePartial(history, partial, priorReason, onStatus = { _status.postValue(it) }) { extra, reason ->
                val merged = io.github.xhr666.wristchat.data.StreamText.mergeReason(priorReason, reason)
                _liveContent.postValue(partial + extra)
                _liveReason.postValue(merged)
                if (settings.streamOutput) updates.trySend(extra to reason)
            }
            updates.close()
            paint.join()
            keep.cancelAndJoin()
            when (result) {
                is ChatResult.Success -> {
                    val text = if (result.content.isBlank()) partial else partial + result.content
                    val elapsed = io.github.xhr666.wristchat.data.StreamText.elapsed(started, System.currentTimeMillis(), priorMs)
                    val merged = io.github.xhr666.wristchat.data.StreamText.mergeReason(priorReason, result.reasoning)
                    val prev = s.messages.lastOrNull { it.ts == last.ts && it.role == "assistant" }
                    val usage = when {
                        result.usage.counted() && prev?.usage != null -> prev.usage.withContinuation(result.usage)
                        result.usage.counted() -> result.usage
                        else -> prev?.usage
                    }
                    val cost = (prev?.cost ?: 0.0) + result.cost
                    replaceAssistant(s, last.ts, text, merged, usage, cost, reasoningMs = elapsed, incomplete = false)
                    val snap = s.copy(messages = s.messages.toMutableList())
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { persist(snap) }
                    _status.value = null
                }
                is ChatResult.Error -> {
                    _status.value = result.message
                    val live = _liveContent.value.orEmpty().substringBefore("\n⚠️")
                    val saved = s.messages.lastOrNull { it.ts == last.ts }?.content.orEmpty().substringBefore("\n⚠️")
                    val base = if (live.length >= saved.length) live else saved
                    val text = if (base.isBlank()) "⚠️ ${result.message}" else "$base\n⚠️ ${result.message}"
                    val reason = io.github.xhr666.wristchat.data.StreamText.mergeReason(priorReason, _liveReason.value.orEmpty())
                    val elapsed = io.github.xhr666.wristchat.data.StreamText.elapsed(started, System.currentTimeMillis(), priorMs)
                    val prev = s.messages.lastOrNull { it.ts == last.ts && it.role == "assistant" }
                    replaceAssistant(s, last.ts, text, reason, prev?.usage, prev?.cost ?: 0.0,
                        reasoningMs = elapsed, incomplete = base.isNotBlank())
                    val snap = s.copy(messages = s.messages.toMutableList())
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { persist(snap) }
                }
            }
            _sending.value = false
            _streamingTs.value = 0L
            _liveContent.value = ""
            _liveReason.value = ""
            _liveTool.value = ""
            _thinkStart.value = 0L
            thinkStart = 0L
        }
    }

    private fun bump() {
        _frame.value = (_frame.value ?: 0) + 1
    }

    private fun replaceAssistant(
        s: Session, ts: Long, content: String, reasoning: String,
        usage: TokenUsage?, cost: Double,
        reasoningMs: Long = 0, serverTools: String = "", citations: String = "", toolNote: String = "",
        incomplete: Boolean? = null,
    ) {
        val i = s.messages.indexOfLast { it.ts == ts && it.role == "assistant" }
        val prev = if (i >= 0) s.messages[i] else null
        val msg = ChatMessage(
            role = "assistant", content = content, reasoning = reasoning,
            reasoningMs = if (reasoningMs > 0) reasoningMs else prev?.reasoningMs ?: 0,
            serverToolCalls = serverTools.ifBlank { prev?.serverToolCalls.orEmpty() },
            citations = citations.ifBlank { prev?.citations.orEmpty() },
            toolNote = toolNote.ifBlank { prev?.toolNote.orEmpty() },
            incomplete = incomplete ?: prev?.incomplete ?: false,
            ts = ts, usage = usage, cost = cost,
        )
        if (i >= 0) s.messages[i] = msg else s.messages.add(msg)
        _session.value = s
        bump()
    }

    /** 估算 token:1 中文字≈0.6,1 英文≈0.3(官方 token_usage 文档) */
    private fun estimateTokens(text: String): Int {
        var chinese = 0; var other = 0
        text.forEach { c -> if (c.code in 0x4E00..0x9FFF) chinese++ else other++ }
        return (chinese * 0.6 + other * 0.3).toInt()
    }

    /** 新会话首轮回复后自动生成标题(默认开,设置可关;消耗计入会话) */
    private fun maybeAutoTitle(s: Session, userText: String, reply: String) {
        if (!settings.autoTitle) return
        if (s.title != "新会话") return
        if (s.messages.count { it.role == "user" } > 1) return
        viewModelScope.launch {
            val (title, usage) = repo.genTitle(userText, reply)
            if (title.isNotBlank()) {
                s.title = title
                val snap = s.copy(messages = s.messages.toMutableList())
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { sessionStore.rename(snap, title) }
                _title.value = title
                refreshSessions()
            }
            usage?.let { u ->
                val cost = io.github.xhr666.wristchat.data.Pricing.cost(
                    settings.modelTitle, System.currentTimeMillis() / 1000,
                    u.cacheHit.toLong(), u.cacheMiss.toLong(), u.completionTokens.toLong()
                )
                s.totalTokens += u.totalTokens
                s.totalCacheHit += u.cacheHit
                s.totalCacheMiss += u.cacheMiss
                s.totalCompletionTokens += u.completionTokens
                s.totalRequests += 1
                s.totalCost += cost
                val snap = s.copy(messages = s.messages.toMutableList())
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { persist(snap) }
                refreshDetails()
            }
        }
    }

    private suspend fun maybeCompress(s: Session) {
        if (!settings.autoCompress) return
        val lastUsage = s.messages.lastOrNull { it.usage != null }?.usage
        val projected = (lastUsage?.promptTokens ?: 0) + estimateTokens(s.messages.lastOrNull()?.content ?: "")
        val threshold = settings.contextWindow * settings.compressThreshold / 100
        if (projected <= threshold) return
        // 触发压缩:取最旧消息压缩(保留最近 10 条)
        val all = s.messages.filter { it.role != "system" }
        if (all.size < 12) return
        val keep = 10
        val toCompress = all.subList(0, all.size - keep)
        if (toCompress.isEmpty()) return
        val model = settings.modelCompress
        val key = settings.apiKey
        val provider = io.github.xhr666.wristchat.data.Providers.resolve(settings)
        if (key.isBlank()) return
        val summary = repo.compress(toCompress, model, key, provider.defaultBaseUrl, provider.defaultPath)
        if (summary.isBlank()) return // 压缩失败不阻塞
        // 替换:system 摘要 + 保留最近消息
        val kept = all.subList(all.size - keep, all.size).toMutableList()
        s.messages.clear()
        s.messages.add(ChatMessage(role = "system", content = "对话摘要(自动压缩):\n$summary", ts = System.currentTimeMillis()))
        s.messages.addAll(kept)
        s.compressedCount += toCompress.size
        val snap = s.copy(messages = s.messages.toMutableList())
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { persist(snap) }
        _status.value = "📌 已自动压缩 ${toCompress.size} 条消息"
    }

    fun destroy() {}
}

/** 快捷输入接在已有草稿后面,不把原来的字盖掉。 */
object QuickDraft {
    fun append(current: String, extra: String): String {
        if (extra.isBlank()) return current
        if (current.isBlank()) return extra
        return current + extra
    }
}

/** 供 ViewModel 使用(避免循环依赖) */
object SkillStoreProviderInject {
    fun refresh(store: SkillStore) {
        io.github.xhr666.wristchat.data.SkillStoreProvider.skillsPrompt = store.buildSkillsPrompt()
    }
}
