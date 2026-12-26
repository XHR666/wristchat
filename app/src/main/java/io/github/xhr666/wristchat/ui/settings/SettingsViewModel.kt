package io.github.xhr666.wristchat.ui.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import io.github.xhr666.wristchat.WristChatApp
import io.github.xhr666.wristchat.data.MemoryStore
import io.github.xhr666.wristchat.data.SessionAccounts
import io.github.xhr666.wristchat.data.SessionStore
import io.github.xhr666.wristchat.data.SettingsStore
import io.github.xhr666.wristchat.data.SkillStore
import io.github.xhr666.wristchat.data.SkillStoreProvider
import io.github.xhr666.wristchat.ui.chat.SkillStoreProviderInject
import kotlinx.coroutines.launch
import java.io.File

class SettingsViewModel(app: Application) : AndroidViewModel(app) {

    val appContext: android.content.Context get() = getApplication()

    val settings: SettingsStore = (app as WristChatApp).settings
    val sessionStore = SessionStore(app)
    val memoryStore = MemoryStore(app)
    val skillStore = SkillStore(app)

    private val _sessionWarn = MutableLiveData(false)
    val sessionWarn: LiveData<Boolean> = _sessionWarn

    private val _cacheInfo = MutableLiveData("")
    val cacheInfo: LiveData<String> = _cacheInfo

    private val _sessionsSize = MutableLiveData("")
    val sessionsSize: LiveData<String> = _sessionsSize

    private val _briefs = MutableLiveData<List<SessionStore.SessionBrief>>(emptyList())
    val briefs: LiveData<List<SessionStore.SessionBrief>> = _briefs

    private val _skills = MutableLiveData<List<io.github.xhr666.wristchat.data.Skill>>(emptyList())
    val skills: LiveData<List<io.github.xhr666.wristchat.data.Skill>> = _skills

    private val _memories = MutableLiveData<List<io.github.xhr666.wristchat.data.MemoryItem>>(emptyList())
    val memories: LiveData<List<io.github.xhr666.wristchat.data.MemoryItem>> = _memories

    // 不在 init 中主动全盘扫盘：ChatViewModel 已在启动后延时刷新技能提示，
    // SettingsMenuScreen / CategoryScreen 会在用户实际切入设置页时按需触发 refreshSizes()。

    fun refreshSkillPrompt() {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            SkillStoreProviderInject.refresh(skillStore)
            refreshSizesSync()
        }
    }

    /** 设置页刷新:全部解析/扫描放 IO,避免进入设置页卡顿 */
    fun refreshSizes() {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { refreshSizesSync() }
    }

    fun dismissStorageWarn() {
        settings.storageWarnDismissed = true
        _sessionWarn.postValue(false)
    }

    private fun refreshSizesSync() {
        val sesBytes = sessionStore.totalSizeBytes()
        val attachBytes = attachmentBytes()
        val occupied = sesBytes + attachBytes
        if (!SessionAccounts.shouldWarn(occupied)) settings.storageWarnDismissed = false
        _sessionWarn.postValue(SessionAccounts.shouldWarn(occupied) && !settings.storageWarnDismissed)
        val memList = memoryStore.list()
        val skillList = skillStore.scan()
        val briefList = sessionStore.briefs()
        val memBytes = memoryStore.sizeBytes()
        val skillBytes = skillStore.totalSizeBytes()
        val tempCache = legacyTempCacheSize()
        _memories.postValue(memList)
        _skills.postValue(skillList)
        _briefs.postValue(briefList)
        _sessionsSize.postValue(human(sesBytes))
        _cacheInfo.postValue("临时缓存:${human(tempCache)} · 会话:${human(sesBytes)} · 记忆:${human(memBytes)} · 技能:${human(skillBytes)}")
    }

    private fun attachmentBytes(): Long {
        val dir = File(getApplication<Application>().filesDir, "attachments")
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun legacyTempCacheSize(): Long {
        val app = getApplication<Application>()
        val dirs = listOf(
            File(app.cacheDir, "WebView"),
            File(app.cacheDir, "http_cache"),
        )
        return dirs.sumOf { d -> if (d.exists()) d.walkTopDown().filter { it.isFile }.sumOf { it.length() } else 0L }
    }

    fun clearCache(): Long {
        val app = getApplication<Application>()
        var freed = 0L
        // 只清旧版残留临时缓存:绝不碰
        //   filesDir  → 日志(crash/anr/app)、会话、记忆、技能、图片附件
        //   cacheDir/updates → 已下载的更新安装包
        listOf(File(app.cacheDir, "WebView"), File(app.cacheDir, "http_cache"), File(app.cacheDir, "katex_tmp"))
            .forEach { d -> if (d.exists()) { freed += d.walkTopDown().filter { it.isFile }.sumOf { it.length() }; d.deleteRecursively() } }
        refreshSizes()
        return freed
    }

    fun clearAllData(): Long {
        val app = getApplication<Application>()
        var freed = 0L
        freed += sessionStore.totalSizeBytes()
        sessionStore.clear()
        memoryStore.clear()
        skillStore.scan().forEach { skillStore.delete(it.fileName) }
        settings.setQuickInputs(emptyList())
        refreshSizes()
        return freed
    }

    fun sessionsSummary(): String {
        val sessions = sessionStore.list()
        return sessions.joinToString("\n") { s ->
            "${s.title.take(14)} · ${s.messages.size}条 · ¥%.4f".format(s.totalCost)
        }
    }

    fun memoriesSummary(): String {
        val m = memoryStore.list()
        return if (m.isEmpty()) "(空)" else m.joinToString("\n") { "${it.id}: ${it.content.take(40)}" }
    }

    fun skillsSummary(): String {
        val s = skillStore.scan()
        return if (s.isEmpty()) "(空)" else s.joinToString("\n") { "${if (it.enabled) "✓" else "○"} ${it.name}" }
    }

    fun importSkill(fileName: String, content: String): String {
        val name = skillStore.importFile(fileName, content)
        refreshSkillPrompt()
        return name
    }

    fun setSkillEnabled(fileName: String, enabled: Boolean) {
        skillStore.setEnabled(fileName, enabled)
        refreshSkillPrompt()
    }

    fun deleteSkill(fileName: String) {
        skillStore.delete(fileName)
        refreshSkillPrompt()
    }

    fun deleteMemory(id: String) {
        memoryStore.delete(id)
        refreshSizes()
    }

    fun clearMemories() {
        memoryStore.clear()
        refreshSizes()
    }

    fun deleteSession(id: String) {
        sessionStore.delete(id)
        refreshSizes()
    }

    fun importSession(messages: List<io.github.xhr666.wristchat.data.ChatMessage>, title: String): Boolean {
        if (messages.isEmpty()) return false
        val s = sessionStore.create(title.ifBlank { "导入会话" })
        messages.take(MAX_MESSAGES).forEach { m ->
            sessionStore.appendMessage(s, m)
        }
        refreshSizes()
        return true
    }

    /** 无文件选择器的手表备用通道:扫描 filesDir/import/ 下的聊天文件导入 */
    fun importFromFolder(): List<String> {
        val dir = File(getApplication<Application>().filesDir, "import").apply { mkdirs() }
        val imported = mutableListOf<String>()
        dir.listFiles()?.filter {
            it.isFile && (
                it.name.endsWith(".json", ignoreCase = true) ||
                    it.name.endsWith(".txt", ignoreCase = true) ||
                    it.name.endsWith(".zip", ignoreCase = true)
                )
        }
            ?.forEach { f ->
                when (val r = io.github.xhr666.wristchat.data.ImportParser.parse(f, f.name)) {
                    is io.github.xhr666.wristchat.data.ImportParser.ParseResult.Success -> {
                        if (importSession(r.messages, r.title)) imported.add(f.name)
                        f.delete()
                    }
                    else -> {}
                }
            }
        refreshSizes()
        return imported
    }

    fun importFromText(text: String, name: String): String {
        return when (val r = io.github.xhr666.wristchat.data.ImportParser.parseString(text, name)) {
            is io.github.xhr666.wristchat.data.ImportParser.ParseResult.Success ->
                if (importSession(r.messages, r.title)) "已导入「${r.title}」(${r.messages.size} 条)" else "导入失败"
            is io.github.xhr666.wristchat.data.ImportParser.ParseResult.Error -> r.message
        }
    }

    fun importFromBytes(bytes: ByteArray, name: String): String {
        val safeExt = if (name.endsWith(".zip", ignoreCase = true)) ".zip" else ".tmp"
        val tmp = File(getApplication<Application>().cacheDir, "sync_import_${System.currentTimeMillis()}$safeExt")
        return try {
            tmp.writeBytes(bytes)
            when (val r = io.github.xhr666.wristchat.data.ImportParser.parse(tmp, name)) {
                is io.github.xhr666.wristchat.data.ImportParser.ParseResult.Success ->
                    if (importSession(r.messages, r.title)) "已导入「${r.title}」(${r.messages.size} 条)" else "导入失败"
                is io.github.xhr666.wristchat.data.ImportParser.ParseResult.Error -> r.message
            }
        } catch (e: Exception) {
            "导入失败:${e.message}"
        } finally {
            runCatching { tmp.delete() }
        }
    }

    fun human(bytes: Long): String = when {
        bytes > 1024 * 1024 -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
        bytes > 1024 -> "%.1f KB".format(bytes / 1024.0)
        else -> "$bytes B"
    }

    companion object {
        const val MAX_SESSIONS = 20
        const val MAX_MESSAGES = 500
    }
}
