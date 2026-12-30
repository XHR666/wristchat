package io.github.xhr666.wristchat.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** 全局设置存储:SharedPreferences + Keystore 加密敏感字段 */
class SettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("wristchat_settings", Context.MODE_PRIVATE)

    /**
     * 设置版本号:任何一次写入(含后台写入)都会 +1。
     * 界面读取 [rev] 即可在设置变化后立即重组 —— 修复"切换服务商后要过一会儿才更新"的问题。
     */
    private val revState = androidx.compose.runtime.mutableStateOf(0)
    val rev: Int get() = revState.value

    /**
     * 监听器必须自己持有。系统用弱引用保存它，匿名对象会被回收，
     * 之后改服务商要退出重进才看得到。
     */
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        bumpRev()
    }

    /** 手表上 apply() 的监听经常拖到离开页面才回调，界面就一直是旧值。commit 同步落盘，写完立刻加版本。 */
    private fun SharedPreferences.Editor.save() {
        val before = revState.value
        commit()
        if (revState.value == before) bumpRev()
    }

    private fun bumpRev() {
        val run = Runnable { revState.value += 1 }
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) run.run()
        else android.os.Handler(android.os.Looper.getMainLooper()).post(run)
    }

    init {
        prefs.registerOnSharedPreferenceChangeListener(prefListener)
    }

    // ---- Provider / Key ----
    var providerId: String
        get() = prefs.getString(KEY_PROVIDER, PROVIDER_DEEPSEEK) ?: PROVIDER_DEEPSEEK
        set(v) = prefs.edit().putString(KEY_PROVIDER, v).save()

    var apiKey: String
        get() = providerKey(providerId)
        set(v) { setProviderKey(providerId, v) }

    /** 内存缓存解密后的敏感配置，避免重组与请求路径反复触发 Keystore 解密开销。 */
    private val keyCache = java.util.concurrent.ConcurrentHashMap<String, String>()
    @Volatile private var cachedPlatformToken: String? = null
    @Volatile private var cachedSyncPin: String? = null

    /** 每个服务商各自一把密钥。旧的单密钥记在当前服务商名下。 */
    fun providerKey(id: String): String {
        keyCache[id]?.let { return it }
        val raw = prefs.getString(KEY_PROVIDER_KEYS, "") ?: ""
        val decoded = if (raw.isNotBlank()) {
            val o = runCatching { org.json.JSONObject(raw) }.getOrNull()
            if (o != null && o.has(id)) Crypto.decrypt(o.optString(id)) else null
        } else null
        val value = decoded ?: run {
            val current = prefs.getString(KEY_PROVIDER, PROVIDER_DEEPSEEK) ?: PROVIDER_DEEPSEEK
            if (id == current) Crypto.decrypt(prefs.getString(KEY_API_KEY, "") ?: "") else ""
        }
        keyCache[id] = value
        return value
    }

    fun setProviderKey(id: String, value: String) {
        val clean = value.trim()
        keyCache[id] = clean
        val o = runCatching { org.json.JSONObject(prefs.getString(KEY_PROVIDER_KEYS, "") ?: "{}") }.getOrElse { org.json.JSONObject() }
        o.put(id, Crypto.encrypt(clean))
        val ed = prefs.edit().putString(KEY_PROVIDER_KEYS, o.toString())
        if (id == providerId) ed.putString(KEY_API_KEY, Crypto.encrypt(clean))
        ed.save()
    }

    var platformToken: String
        get() = cachedPlatformToken ?: Crypto.decrypt(prefs.getString(KEY_PLATFORM_TOKEN, "") ?: "").also { cachedPlatformToken = it }
        set(v) {
            val clean = v.trim()
            cachedPlatformToken = clean
            prefs.edit().putString(KEY_PLATFORM_TOKEN, Crypto.encrypt(clean)).save()
        }

    var baseUrl: String
        get() = prefs.getString(KEY_BASE_URL, "") ?: ""
        set(v) = prefs.edit().putString(KEY_BASE_URL, v.trim().trimEnd('/')).save()

    var apiPath: String
        get() = prefs.getString(KEY_API_PATH, "") ?: ""
        set(v) = prefs.edit().putString(KEY_API_PATH, v.trim()).save()

    // ---- 模型 / 思考 / 参数 ----
    /** 聊天模型(历史字段名保持不变:model == modelChat) */
    var model: String
        get() = prefs.getString(KEY_MODEL, "deepseek-flash") ?: "deepseek-flash"
        set(v) = prefs.edit().putString(KEY_MODEL, v.trim()).save()

    // ---- 各类任务默认模型(默认全部 deepseek-flash)----
    private fun strOf(key: String, def: String) = prefs.getString(key, def) ?: def
    private fun setStr(key: String, v: String) = prefs.edit().putString(key, v.trim()).save()

    var modelQuick: String
        get() = strOf(KEY_MODEL_QUICK, "deepseek-flash")
        set(v) = setStr(KEY_MODEL_QUICK, v)
    var modelTitle: String
        get() = strOf(KEY_MODEL_TITLE, "deepseek-flash")
        set(v) = setStr(KEY_MODEL_TITLE, v)
    var modelTranslate: String
        get() = strOf(KEY_MODEL_TRANSLATE, "deepseek-flash")
        set(v) = setStr(KEY_MODEL_TRANSLATE, v)
    var modelOcr: String
        get() = strOf(KEY_MODEL_OCR, "deepseek-flash")
        set(v) = setStr(KEY_MODEL_OCR, v)
    var modelCompress: String
        get() = strOf(KEY_MODEL_COMPRESS, "deepseek-flash")
        set(v) = setStr(KEY_MODEL_COMPRESS, v)

    // ---- 提示词模板(可在设置里改,可一键恢复默认)----
    var promptTranslate: String
        get() = strOf(KEY_P_TRANSLATE, DEFAULT_PROMPT_TRANSLATE)
        set(v) = setStr(KEY_P_TRANSLATE, v)
    var promptTitle: String
        get() = strOf(KEY_P_TITLE, DEFAULT_PROMPT_TITLE)
        set(v) = setStr(KEY_P_TITLE, v)
    var promptOcr: String
        get() = strOf(KEY_P_OCR, DEFAULT_PROMPT_OCR)
        set(v) = setStr(KEY_P_OCR, v)
    var promptCompress: String
        get() = strOf(KEY_P_COMPRESS, DEFAULT_PROMPT_COMPRESS)
        set(v) = setStr(KEY_P_COMPRESS, v)

    /** 应用级系统提示词:每次请求都作为第一条 system 消息注入 */
    var systemPrompt: String
        get() = prefs.getString("system_prompt", "") ?: ""
        set(v) = prefs.edit().putString("system_prompt", v).save()

    fun resetPrompts() {
        prefs.edit()
            .remove(KEY_P_TRANSLATE).remove(KEY_P_TITLE).remove(KEY_P_OCR).remove(KEY_P_COMPRESS)
            .save()
    }

    var thinkingEnabled: Boolean
        get() = prefs.getBoolean(KEY_THINKING, true)
        set(v) = prefs.edit().putBoolean(KEY_THINKING, v).save()

    /** 旧开关。新安装分开用 webSearch / webRead；没单独存过时沿用这个值。 */
    var webTools: Boolean
        get() = prefs.getBoolean(KEY_WEB_TOOLS, true)
        set(v) = prefs.edit().putBoolean(KEY_WEB_TOOLS, v).save()

    var webSearch: Boolean
        get() = if (prefs.contains(KEY_WEB_SEARCH)) prefs.getBoolean(KEY_WEB_SEARCH, true) else webTools
        set(v) = prefs.edit().putBoolean(KEY_WEB_SEARCH, v).save()

    var webRead: Boolean
        get() = if (prefs.contains(KEY_WEB_READ)) prefs.getBoolean(KEY_WEB_READ, true) else webTools
        set(v) = prefs.edit().putBoolean(KEY_WEB_READ, v).save()

    var notifyUpdate: Boolean
        get() = prefs.getBoolean(KEY_NOTIFY_UPDATE, false)
        set(v) = prefs.edit().putBoolean(KEY_NOTIFY_UPDATE, v).save()

    var notifyReply: Boolean
        get() = prefs.getBoolean(KEY_NOTIFY_REPLY, false)
        set(v) = prefs.edit().putBoolean(KEY_NOTIFY_REPLY, v).save()

    /** 代码块按屏幕宽度换行。 */
    var codeWrap: Boolean
        get() = prefs.getBoolean(KEY_CODE_WRAP, true)
        set(v) = prefs.edit().putBoolean(KEY_CODE_WRAP, v).save()

    var userAgent: String
        get() = prefs.getString(KEY_UA, "WristChat") ?: "WristChat"
        set(v) {
            val clean = v.replace(Regex("sk-[A-Za-z0-9_\\-]{4,}"), "")
                .replace("\r", " ").replace("\n", " ").trim().take(120)
            prefs.edit().putString(KEY_UA, clean.ifBlank { "WristChat" }).save()
        }

    var netTimeoutSec: Int
        get() = prefs.getInt(KEY_NET_TIMEOUT, 90).coerceIn(20, 180)
        set(v) = prefs.edit().putInt(KEY_NET_TIMEOUT, v.coerceIn(20, 180)).save()

    var retryCount: Int
        get() = prefs.getInt(KEY_RETRY, 2).coerceIn(0, 5)
        set(v) = prefs.edit().putInt(KEY_RETRY, v.coerceIn(0, 5)).save()

    var newSessionOnLaunch: Boolean
        get() = prefs.getBoolean(KEY_NEW_ON_LAUNCH, false)
        set(v) = prefs.edit().putBoolean(KEY_NEW_ON_LAUNCH, v).save()

    var autoCompress: Boolean
        get() = prefs.getBoolean(KEY_AUTO_COMPRESS, true)
        set(v) = prefs.edit().putBoolean(KEY_AUTO_COMPRESS, v).save()

    var autoScroll: Boolean
        get() = prefs.getBoolean(KEY_AUTO_SCROLL, true)
        set(v) = prefs.edit().putBoolean(KEY_AUTO_SCROLL, v).save()

    var crownHaptic: Boolean
        get() = prefs.getBoolean(KEY_CROWN_HAPTIC, false)
        set(v) = prefs.edit().putBoolean(KEY_CROWN_HAPTIC, v).save()

    /** 离开应用后，最近任务里不显示界面内容。 */
    var blankInBackground: Boolean
        get() = prefs.getBoolean(KEY_BLANK_BG, false)
        set(v) = prefs.edit().putBoolean(KEY_BLANK_BG, v).save()

    /** 文字对齐:left / center / right */
    var textAlignMode: String
        get() = prefs.getString(KEY_TEXT_ALIGN, "left") ?: "left"
        set(v) = prefs.edit().putString(KEY_TEXT_ALIGN, v).save()

    /** 用户/智能体消息左右位置互换 */
    var messageSwap: Boolean
        get() = prefs.getBoolean(KEY_MSG_SWAP, false)
        set(v) = prefs.edit().putBoolean(KEY_MSG_SWAP, v).save()

    /** 每行从右往左读(仅影响文字排版;公式仍是 LaTeX 正常顺序) */
    var textRtl: Boolean
        get() = prefs.getBoolean(KEY_TEXT_RTL, false)
        set(v) = prefs.edit().putBoolean(KEY_TEXT_RTL, v).save()

    var reasoningEffort: String
        get() = prefs.getString(KEY_EFFORT, "low") ?: "low"
        set(v) = prefs.edit().putString(KEY_EFFORT, v).save()

    var temperature: Float
        get() = prefs.getFloat(KEY_TEMPERATURE, 1.0f)
        set(v) = prefs.edit().putFloat(KEY_TEMPERATURE, v).save()

    var topP: Float
        get() = prefs.getFloat(KEY_TOPP, 1.0f)
        set(v) = prefs.edit().putFloat(KEY_TOPP, v).save()

    var maxTokens: Int
        get() = prefs.getInt(KEY_MAX_TOKENS, 4096)
        set(v) = prefs.edit().putInt(KEY_MAX_TOKENS, v.coerceAtLeast(0)).save()

    /** 发给模型的最近消息条数。0 表示不限制。 */
    var contextMessages: Int
        get() = prefs.getInt(KEY_CTX_MSGS, 0).coerceAtLeast(0)
        set(v) = prefs.edit().putInt(KEY_CTX_MSGS, v.coerceAtLeast(0)).save()

    /** 回复是否边生成边显示。关掉后整段回来再显示。 */
    var streamOutput: Boolean
        get() = prefs.getBoolean(KEY_STREAM, true)
        set(v) = prefs.edit().putBoolean(KEY_STREAM, v).save()

    var latexEnabled: Boolean
        get() = prefs.getBoolean(KEY_LATEX, true)
        set(v) = prefs.edit().putBoolean(KEY_LATEX, v).save()

    var showMessageTime: Boolean
        get() = prefs.getBoolean(KEY_MSG_TIME, false)
        set(v) = prefs.edit().putBoolean(KEY_MSG_TIME, v).save()

    /** default / serif / mono */
    var chatFont: String
        get() = io.github.xhr666.wristchat.ui.ChatFont.normalize(prefs.getString(KEY_CHAT_FONT, "default") ?: "default")
        set(v) = prefs.edit().putString(KEY_CHAT_FONT, io.github.xhr666.wristchat.ui.ChatFont.normalize(v)).save()

    var contextWindow: Int
        get() = prefs.getInt(KEY_CONTEXT_WINDOW, 1_000_000)
        set(v) = prefs.edit().putInt(KEY_CONTEXT_WINDOW, v).save()

    var compressThreshold: Int
        get() = prefs.getInt(KEY_COMPRESS_THRESHOLD, 85)
        set(v) = prefs.edit().putInt(KEY_COMPRESS_THRESHOLD, v).save()

    var customPrompt: String
        get() = prefs.getString(KEY_CUSTOM_PROMPT, "") ?: ""
        set(v) = prefs.edit().putString(KEY_CUSTOM_PROMPT, v).save()

    var memoryAuto: Boolean
        get() = prefs.getBoolean(KEY_MEMORY_AUTO, true)
        set(v) = prefs.edit().putBoolean(KEY_MEMORY_AUTO, v).save()

    /** 用户关掉「会话占用过多」之后,占用降回 50MB 以下会重新打开。 */
    var storageWarnDismissed: Boolean
        get() = prefs.getBoolean(KEY_STORAGE_WARN_OFF, false)
        set(v) = prefs.edit().putBoolean(KEY_STORAGE_WARN_OFF, v).save()

    var autoTitle: Boolean // 新会话自动生成标题(默认开)
        get() = prefs.getBoolean(KEY_AUTO_TITLE, true)
        set(v) = prefs.edit().putBoolean(KEY_AUTO_TITLE, v).save()

    // ---- 主题 ----
    var theme: String // light / dark / amoled
        get() = prefs.getString(KEY_THEME, "amoled") ?: "amoled"
        set(v) = prefs.edit().putString(KEY_THEME, v).save()

    var displayScale: Float // 显示大小 0.9-1.3
        get() = prefs.getFloat(KEY_DISPLAY_SCALE, 1.0f)
        set(v) = prefs.edit().putFloat(KEY_DISPLAY_SCALE, v).save()

    // ---- 密码 ----
    var passwordEnabled: Boolean
        get() = prefs.getBoolean(KEY_PASS_ENABLED, false)
        set(v) = prefs.edit().putBoolean(KEY_PASS_ENABLED, v).save()

    var passwordHash: String
        get() = prefs.getString(KEY_PASS_HASH, "") ?: ""
        set(v) = prefs.edit().putString(KEY_PASS_HASH, v).save()

    var passwordSalt: String
        get() = prefs.getString(KEY_PASS_SALT, "") ?: ""
        set(v) = prefs.edit().putString(KEY_PASS_SALT, v).save()

    var graceLeft: Int // 剩余免密次数
        get() = prefs.getInt(KEY_GRACE_LEFT, 0)
        set(v) = prefs.edit().putInt(KEY_GRACE_LEFT, v).save()

    var graceDefault: Int
        get() = prefs.getInt(KEY_GRACE_DEFAULT, 5)
        set(v) = prefs.edit().putInt(KEY_GRACE_DEFAULT, v).save()

    // 密码锁状态(进程内内存保存,不清持久化): 失败计数/锁定时间
    var lockUntil: Long
        get() = prefs.getLong(KEY_LOCK_UNTIL, 0L)
        set(v) = prefs.edit().putLong(KEY_LOCK_UNTIL, v).save()

    var failCount: Int
        get() = prefs.getInt(KEY_FAIL_COUNT, 0)
        set(v) = prefs.edit().putInt(KEY_FAIL_COUNT, v).save()

    var lastFiveInputs: String // "0000,1234,..."
        get() = prefs.getString(KEY_LAST_INPUTS, "") ?: ""
        set(v) = prefs.edit().putString(KEY_LAST_INPUTS, v).save()

    var pendingReset0000: Boolean
        get() = prefs.getBoolean(KEY_PENDING_RESET, false)
        set(v) = prefs.edit().putBoolean(KEY_PENDING_RESET, v).save()

    // ---- 更新 ----
    var repoOwner: String
        get() = prefs.getString(KEY_REPO_OWNER, "XHR666") ?: "XHR666"
        set(v) = prefs.edit().putString(KEY_REPO_OWNER, v.trim()).save()

    var repoName: String
        get() = prefs.getString(KEY_REPO_NAME, "wristchat") ?: "wristchat"
        set(v) = prefs.edit().putString(KEY_REPO_NAME, v.trim()).save()

    var lastUpdateCheck: Long
        get() = prefs.getLong(KEY_LAST_UPDATE_CHECK, 0L)
        set(v) = prefs.edit().putLong(KEY_LAST_UPDATE_CHECK, v).save()

    var updateCooldownMin: Int
        get() = prefs.getInt(KEY_UPDATE_COOLDOWN, 15)
        set(v) = prefs.edit().putInt(KEY_UPDATE_COOLDOWN, v).save()

    // ---- 快捷输入 ----
    fun getQuickInputs(): List<String> {
        val raw = prefs.getString(KEY_QUICK_INPUTS, "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (e: Exception) { JSONArray() }
        return (0 until arr.length()).map { arr.optString(it) }
    }

    fun setQuickInputs(list: List<String>) {
        val arr = JSONArray()
        list.forEach { arr.put(it) }
        prefs.edit().putString(KEY_QUICK_INPUTS, arr.toString()).save()
    }

    // ---- 手机同步 ----
    var syncPin: String
        get() = cachedSyncPin ?: Crypto.decrypt(prefs.getString(KEY_SYNC_PIN, "") ?: "").also { cachedSyncPin = it }
        set(v) {
            cachedSyncPin = v
            prefs.edit().putString(KEY_SYNC_PIN, Crypto.encrypt(v)).save()
        }

    // ---- 本地记账(余额差值) ----
    var versionName: String
        get() = prefs.getString(KEY_VERSION_NAME, "0.1.0") ?: "0.1.0"
        set(v) = prefs.edit().putString(KEY_VERSION_NAME, v).save()
    var ledgerLastBalance: Double?
        get() = if (prefs.contains(KEY_LEDGER_LAST)) prefs.getFloat(KEY_LEDGER_LAST, 0f).toDouble() else null
        set(v) = prefs.edit().apply {
            if (v == null) remove(KEY_LEDGER_LAST) else putFloat(KEY_LEDGER_LAST, v.toFloat())
        }.save()

    var ledgerTodayUsage: Double
        get() = prefs.getFloat(KEY_LEDGER_USAGE, 0f).toDouble()
        set(v) = prefs.edit().putFloat(KEY_LEDGER_USAGE, v.toFloat()).save()

    var ledgerDate: String
        get() = prefs.getString(KEY_LEDGER_DATE, "") ?: ""
        set(v) = prefs.edit().putString(KEY_LEDGER_DATE, v).save()

    /** 最近一次余额/用量非敏感快照缓存（JSON，不含密钥），供余额页冷启动秒显。 */
    var balanceCacheJson: String
        get() = prefs.getString(KEY_BALANCE_CACHE, "") ?: ""
        set(v) { prefs.edit().putString(KEY_BALANCE_CACHE, v).apply() }

    companion object {
        private const val KEY_PROVIDER = "provider"
        private const val KEY_API_KEY = "api_key"
        private const val KEY_PLATFORM_TOKEN = "platform_token"
        private const val KEY_BASE_URL = "base_url"
        private const val KEY_API_PATH = "api_path"
        private const val KEY_MODEL = "model"
        private const val KEY_MODEL_QUICK = "model_quick"
        private const val KEY_MODEL_TITLE = "model_title"
        private const val KEY_MODEL_TRANSLATE = "model_translate"
        private const val KEY_MODEL_OCR = "model_ocr"
        private const val KEY_MODEL_COMPRESS = "model_compress"
        private const val KEY_P_TRANSLATE = "prompt_translate"
        private const val KEY_P_TITLE = "prompt_title"
        private const val KEY_P_OCR = "prompt_ocr"
        private const val KEY_P_COMPRESS = "prompt_compress"

        /** 翻译提示词(变量:{source_text} {target_lang}) */
        val DEFAULT_PROMPT_TRANSLATE = """
You are a translation expert, skilled in translating various languages, and maintaining accuracy, faithfulness, and elegance in translation.
Next, I will send you text. Please translate it into {target_lang}, and return the translation result directly, without adding any explanations or other content.

Please translate the <source_text> section:

<source_text>
{source_text}
</source_text>
""".trimIndent()

        /** 标题生成提示词(变量:{content} {locale}) */
        val DEFAULT_PROMPT_TITLE = """
I will give you some dialogue content in the `<content>` block.
You need to summarize the conversation between user and assistant into a short title.
1. The title language should be consistent with the user's primary language
2. Do not use punctuation or other special symbols
3. Reply directly with the title
4. Summarize using {locale} language
5. The title should not exceed 10 characters

<content>
{content}
</content>
""".trimIndent()

        /** OCR 提示词(变量:{images}) */
        val DEFAULT_PROMPT_OCR = """
You are an OCR assistant.

Extract all visible text from the image and also describe any non-text elements (icons, shapes, arrows, objects, symbols, or emojis).

For each element, specify:
- The exact text (for text) or a short description (for non-text).
- For document-type content, please use markdown and latex format.
- If there are objects like buildings or characters, try to identify who they are.
- Its approximate position in the image (e.g., 'top left', 'center right', 'bottom middle').
- Its spatial relationship to nearby elements (e.g., 'above', 'below', 'next to', 'on the left of').

Keep the original reading order and layout structure as much as possible.
Do not interpret or translate—only transcribe and describe what is visually present.
""".trimIndent()

        /** 上下文压缩提示词(变量:{content} {target_tokens} {additional_context} {locale}) */
        val DEFAULT_PROMPT_COMPRESS = """
You are a conversation compression assistant. Compress the following conversation into a concise summary.

Requirements:
1. Preserve key facts, decisions, and important context that would be needed to continue the conversation
2. Keep the summary in the same language as the original conversation
3. Target approximately {target_tokens} tokens
4. Output the summary directly without any explanations or meta-commentary
5. Format the summary as context information that can be used to continue the conversation
6. Use {locale} language
7. Start the output with a clear indicator that this is a summary (e.g., "[Summary of previous conversation]" or equivalent in the target language)

{additional_context}

<conversation>
{content}
</conversation>
""".trimIndent()
        private const val KEY_THINKING = "thinking"
        private const val KEY_WEB_TOOLS = "web_tools"
        private const val KEY_WEB_SEARCH = "web_search"
        private const val KEY_WEB_READ = "web_read"
        private const val KEY_NOTIFY_UPDATE = "notify_update"
        private const val KEY_NOTIFY_REPLY = "notify_reply"
        private const val KEY_CODE_WRAP = "code_wrap"
        private const val KEY_UA = "user_agent"
        private const val KEY_NET_TIMEOUT = "net_timeout_sec"
        private const val KEY_RETRY = "retry_count"
        private const val KEY_NEW_ON_LAUNCH = "new_on_launch"
        private const val KEY_AUTO_COMPRESS = "auto_compress"
        private const val KEY_AUTO_SCROLL = "auto_scroll"
        private const val KEY_CROWN_HAPTIC = "crown_haptic"
        private const val KEY_BLANK_BG = "blank_bg"
        private const val KEY_PROVIDER_KEYS = "provider_keys"
        private const val KEY_TEXT_ALIGN = "text_align"
        private const val KEY_TEXT_RTL = "text_rtl"
        private const val KEY_MSG_SWAP = "message_swap"
        private const val KEY_EFFORT = "effort"
        private const val KEY_TEMPERATURE = "temperature"
        private const val KEY_TOPP = "topp"
        private const val KEY_MAX_TOKENS = "max_tokens"
        private const val KEY_CTX_MSGS = "context_messages"
        private const val KEY_STREAM = "stream_output"
        private const val KEY_LATEX = "latex_enabled"
        private const val KEY_MSG_TIME = "show_message_time"
        private const val KEY_CHAT_FONT = "chat_font"
        private const val KEY_CONTEXT_WINDOW = "context_window"
        private const val KEY_COMPRESS_THRESHOLD = "compress_threshold"
        private const val KEY_CUSTOM_PROMPT = "custom_prompt"
        private const val KEY_MEMORY_AUTO = "memory_auto"
        private const val KEY_STORAGE_WARN_OFF = "storage_warn_off"
        private const val KEY_AUTO_TITLE = "auto_title"
        private const val KEY_THEME = "theme"
        private const val KEY_DISPLAY_SCALE = "display_scale"
        private const val KEY_PASS_ENABLED = "pass_enabled"
        private const val KEY_PASS_HASH = "pass_hash"
        private const val KEY_PASS_SALT = "pass_salt"
        private const val KEY_GRACE_LEFT = "grace_left"
        private const val KEY_GRACE_DEFAULT = "grace_default"
        private const val KEY_LOCK_UNTIL = "lock_until"
        private const val KEY_FAIL_COUNT = "fail_count"
        private const val KEY_LAST_INPUTS = "last_inputs"
        private const val KEY_PENDING_RESET = "pending_reset"
        private const val KEY_REPO_OWNER = "repo_owner"
        private const val KEY_REPO_NAME = "repo_name"
        private const val KEY_LAST_UPDATE_CHECK = "last_update_check"
        private const val KEY_UPDATE_COOLDOWN = "update_cooldown"
        private const val KEY_QUICK_INPUTS = "quick_inputs"
        private const val KEY_SYNC_PIN = "sync_pin"
        private const val KEY_LEDGER_LAST = "ledger_last"
        private const val KEY_LEDGER_USAGE = "ledger_usage"
        private const val KEY_LEDGER_DATE = "ledger_date"
        private const val KEY_BALANCE_CACHE = "balance_cache_json"
        private const val KEY_VERSION_NAME = "version_name"

        const val PROVIDER_DEEPSEEK = "deepseek"
        const val PROVIDER_QWEN = "qwen"
        const val PROVIDER_CUSTOM = "custom"

        fun newInstance(context: Context): SettingsStore = SettingsStore(context.applicationContext)
    }
}
