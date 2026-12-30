package io.github.xhr666.wristchat.ui.balance

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import io.github.xhr666.wristchat.WristChatApp
import io.github.xhr666.wristchat.data.BalanceRepository
import io.github.xhr666.wristchat.data.BalanceResult
import io.github.xhr666.wristchat.data.Pricing
import io.github.xhr666.wristchat.data.SessionStore
import io.github.xhr666.wristchat.data.SettingsStore
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class BalanceUi(
    val peak: Boolean,
    val peakLabel: String,
    val total: String,
    val available: String,
    val toppedUp: String,
    val granted: String,
    val currency: String,
    val todayUsage: String,
    val todayTokens: String,
    val appTotalCost: String,
    val usageSource: String,
    val hint: String,
    val supportsBalance: Boolean,
)

/** 余额卡片文案格式化：剥离与卡片标题重复的前缀，避免手表小屏上出现"充值余额 / 充值余额:..."重复展示。 */
object BalanceFormat {
    fun cardValue(title: String, raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val prefixes = listOf(title, "来源").filter { it.isNotBlank() }
        for (p in prefixes) {
            if (trimmed.startsWith(p)) {
                val rest = trimmed.removePrefix(p).trimStart()
                if (rest.startsWith(":") || rest.startsWith("：")) {
                    return rest.drop(1).trim()
                }
            }
        }
        return trimmed
    }
}

/** 余额页非敏感持久化快照：冷启动进入余额页零毫秒秒显上次余额与时段，同时后台静默并发刷新。 */
data class BalanceSnapshot(
    val providerId: String,
    val isAvailable: Boolean,
    val currency: String,
    val totalBalance: String,
    val grantedBalance: String,
    val toppedUpBalance: String,
    val todayUsageAmount: Double,
    val todayTokens: Long,
    val usageSource: String,
    val appTotalCost: Double,
    val updatedAtText: String,
    val updatedAtMillis: Long,
) {
    companion object {
        private val strField = Regex(""""([^"]+)"\s*:\s*"((?:\\.|[^"\\])*)"""")
        private val primField = Regex(""""([^"]+)"\s*:\s*([^,\}\s"]+)""")

        private fun esc(v: String): String = buildString(v.length) {
            for (ch in v) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    else -> append(ch)
                }
            }
        }

        private fun unesc(v: String): String = buildString(v.length) {
            var i = 0
            while (i < v.length) {
                val ch = v[i]
                if (ch == '\\' && i + 1 < v.length) {
                    when (val nxt = v[i + 1]) {
                        '\\', '"', '/' -> append(nxt)
                        'n' -> append('\n')
                        'r' -> append('\r')
                        't' -> append('\t')
                        else -> append(nxt)
                    }
                    i += 2
                } else {
                    append(ch)
                    i++
                }
            }
        }

        fun encode(s: BalanceSnapshot): String = buildString {
            append('{')
            append("\"providerId\":\"").append(esc(s.providerId)).append("\",")
            append("\"isAvailable\":").append(s.isAvailable).append(',')
            append("\"currency\":\"").append(esc(s.currency)).append("\",")
            append("\"totalBalance\":\"").append(esc(s.totalBalance)).append("\",")
            append("\"grantedBalance\":\"").append(esc(s.grantedBalance)).append("\",")
            append("\"toppedUpBalance\":\"").append(esc(s.toppedUpBalance)).append("\",")
            append("\"todayUsageAmount\":").append(s.todayUsageAmount).append(',')
            append("\"todayTokens\":").append(s.todayTokens).append(',')
            append("\"usageSource\":\"").append(esc(s.usageSource)).append("\",")
            append("\"appTotalCost\":").append(s.appTotalCost).append(',')
            append("\"updatedAtText\":\"").append(esc(s.updatedAtText)).append("\",")
            append("\"updatedAtMillis\":").append(s.updatedAtMillis)
            append('}')
        }

        fun decode(raw: String): BalanceSnapshot? {
            val t = raw.trim()
            if (t.length < 2 || !t.startsWith('{') || !t.endsWith('}')) return null
            val strs = HashMap<String, String>()
            for (m in strField.findAll(t)) {
                strs[m.groupValues[1]] = unesc(m.groupValues[2])
            }
            val prims = HashMap<String, String>()
            for (m in primField.findAll(t)) {
                prims[m.groupValues[1]] = m.groupValues[2]
            }
            val total = strs["totalBalance"].orEmpty()
            if (total.isEmpty()) return null
            return BalanceSnapshot(
                providerId = strs["providerId"] ?: SettingsStore.PROVIDER_DEEPSEEK,
                isAvailable = prims["isAvailable"]?.toBooleanStrictOrNull() ?: true,
                currency = strs["currency"] ?: "--",
                totalBalance = total,
                grantedBalance = strs["grantedBalance"] ?: "--",
                toppedUpBalance = strs["toppedUpBalance"] ?: "--",
                todayUsageAmount = prims["todayUsageAmount"]?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 0.0,
                todayTokens = prims["todayTokens"]?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
                usageSource = strs["usageSource"] ?: "none",
                appTotalCost = prims["appTotalCost"]?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 0.0,
                updatedAtText = strs["updatedAtText"] ?: "",
                updatedAtMillis = prims["updatedAtMillis"]?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
            )
        }
    }
}

/** 余额刷新单飞门控：防止自动刷新与手动点击并发重入导致本地记账差值重复累加。 */
class RefreshGate {
    private val busy = java.util.concurrent.atomic.AtomicBoolean(false)
    fun tryEnter(): Boolean = busy.compareAndSet(false, true)
    fun exit() { busy.set(false) }
}

class BalanceViewModel(app: Application) : AndroidViewModel(app) {

    val settings: SettingsStore = (app as WristChatApp).settings
    private val repo = BalanceRepository(settings)
    private val sessionStore = SessionStore(app)
    private val refreshGate = RefreshGate()

    private val _ui = MutableLiveData<BalanceUi?>(null)
    val ui: LiveData<BalanceUi?> = _ui

    private val _updatedAt = MutableLiveData("")
    val updatedAt: LiveData<String> = _updatedAt

    /** 上次刷新成功的时间戳(用于"N 秒前"实时读数,避免解析字符串跨天算错) */
    private val _updatedAtMillis = MutableLiveData(0L)
    val updatedAtMillis: LiveData<Long> = _updatedAtMillis

    private val _refreshing = MutableLiveData(false)
    val refreshing: LiveData<Boolean> = _refreshing

    init {
        restoreSnapshot()
    }

    /** 仅从内存 SharedPreferences 同步恢复最近一次余额快照与当前峰谷时段，零网络、零磁盘阻塞。 */
    private fun restoreSnapshot() {
        val supports = settings.providerId == SettingsStore.PROVIDER_DEEPSEEK
        val (peak, peakLabel) = currentPeakStatus()
        val snap = BalanceSnapshot.decode(settings.balanceCacheJson)
            ?.takeIf { it.providerId == settings.providerId }
        if (snap != null) {
            _ui.value = buildUi(
                peak = peak,
                peakLabel = peakLabel,
                supports = supports,
                totalBalance = snap.totalBalance,
                hasBalance = snap.totalBalance != "--",
                isAvailable = snap.isAvailable,
                toppedUp = snap.toppedUpBalance,
                granted = snap.grantedBalance,
                currency = snap.currency,
                todayUsageAmount = snap.todayUsageAmount,
                todayTokens = snap.todayTokens,
                appTotal = snap.appTotalCost,
                usageSource = snap.usageSource,
                error = null,
            )
            _updatedAt.value = snap.updatedAtText
            _updatedAtMillis.value = snap.updatedAtMillis
        } else {
            _ui.value = buildUi(
                peak = peak,
                peakLabel = peakLabel,
                supports = supports,
                totalBalance = "--",
                hasBalance = false,
                isAvailable = false,
                toppedUp = "--",
                granted = "--",
                currency = "--",
                todayUsageAmount = 0.0,
                todayTokens = 0L,
                appTotal = 0.0,
                usageSource = "none",
                error = null,
            )
        }
    }

    private fun currentPeakStatus(): Pair<Boolean, String> {
        val nowSec = System.currentTimeMillis() / 1000
        val peak = Pricing.isPeak(nowSec)
        val label = if (Pricing.isHoliday(nowSec)) {
            "法定假期（北京时间）\n全天按空闲时段计费"
        } else if (peak) {
            "高峰时段（北京时间）\n距高峰结束：${fmtRemain(nextSwitchSeconds())}"
        } else {
            "空闲时段（北京时间）\n距下一高峰开始：${fmtRemain(nextSwitchSeconds())}"
        }
        return peak to label
    }

    private fun buildUi(
        peak: Boolean,
        peakLabel: String,
        supports: Boolean,
        totalBalance: String,
        hasBalance: Boolean,
        isAvailable: Boolean,
        toppedUp: String,
        granted: String,
        currency: String,
        todayUsageAmount: Double,
        todayTokens: Long,
        appTotal: Double,
        usageSource: String,
        error: String?,
    ): BalanceUi = BalanceUi(
        peak = peak,
        peakLabel = peakLabel,
        total = totalBalance,
        available = if (hasBalance && isAvailable) "账户可用" else if (hasBalance) "余额不足" else "",
        toppedUp = toppedUp,
        granted = granted,
        currency = currency,
        todayUsage = "¥${"%.4f".format(todayUsageAmount)}",
        todayTokens = if (todayTokens > 0L) "$todayTokens" else "",
        appTotalCost = "¥${"%.4f".format(appTotal)}",
        usageSource = when (usageSource) {
            "platform" -> "平台实时用量"
            "ledger" -> "本地记账（余额差值）"
            else -> "未配置平台 Token"
        },
        hint = buildString {
            if (!supports) append("当前服务商不支持余额查询（仅 DeepSeek 可用）\n")
            append("高峰：周一至五 9-12、14-18（北京时间），其余含周末全空闲")
            error?.let { append("\n上次错误：$it") }
        },
        supportsBalance = supports,
    )

    fun refresh() {
        if (!refreshGate.tryEnter()) return
        _refreshing.postValue(true)
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val result = repo.fetch()
                val supports = settings.providerId == SettingsStore.PROVIDER_DEEPSEEK
                val (peak, peakLabel) = currentPeakStatus()
                val appTotal = sessionStore.briefs().sumOf { it.totalCost }
                val nowMs = System.currentTimeMillis()
                val updatedStr = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(nowMs))

                val prevSnap = BalanceSnapshot.decode(settings.balanceCacheJson)
                    ?.takeIf { it.providerId == settings.providerId }
                val bal = result.balance
                val totalStr = bal?.totalBalance ?: prevSnap?.totalBalance ?: "--"
                val hasBal = bal != null || (prevSnap != null && prevSnap.totalBalance != "--")
                val isAvail = bal?.isAvailable ?: prevSnap?.isAvailable ?: false
                val toppedUp = bal?.toppedUpBalance ?: prevSnap?.toppedUpBalance ?: "--"
                val granted = bal?.grantedBalance ?: prevSnap?.grantedBalance ?: "--"
                val currency = bal?.currency ?: prevSnap?.currency ?: "--"
                val usageAmt = result.usage?.amount ?: prevSnap?.todayUsageAmount ?: 0.0
                val usageTok = result.usage?.tokens ?: prevSnap?.todayTokens ?: 0L
                val usageSrc = if (result.usageSource != "none") result.usageSource else prevSnap?.usageSource ?: "none"

                val ui = buildUi(
                    peak = peak,
                    peakLabel = peakLabel,
                    supports = supports,
                    totalBalance = totalStr,
                    hasBalance = hasBal,
                    isAvailable = isAvail,
                    toppedUp = toppedUp,
                    granted = granted,
                    currency = currency,
                    todayUsageAmount = usageAmt,
                    todayTokens = usageTok,
                    appTotal = appTotal,
                    usageSource = usageSrc,
                    error = result.error,
                )
                _ui.postValue(ui)
                if (bal != null || result.error == null) {
                    _updatedAt.postValue(updatedStr)
                    _updatedAtMillis.postValue(nowMs)
                    settings.balanceCacheJson = BalanceSnapshot.encode(
                        BalanceSnapshot(
                            providerId = settings.providerId,
                            isAvailable = isAvail,
                            currency = currency,
                            totalBalance = totalStr,
                            grantedBalance = granted,
                            toppedUpBalance = toppedUp,
                            todayUsageAmount = usageAmt,
                            todayTokens = usageTok,
                            usageSource = usageSrc,
                            appTotalCost = appTotal,
                            updatedAtText = updatedStr,
                            updatedAtMillis = nowMs,
                        ),
                    )
                }
            } finally {
                _refreshing.postValue(false)
                refreshGate.exit()
            }
        }
    }

    /**
     * 距当前时段结束(北京时间)。官方:高峰 = 周一至五 9:00-12:00、14:00-18:00,其余(含周末)空闲。
     * 注意:必须用"当天已过秒数"计算,原来只减了分秒、漏了小时,导致倒计时偏大好几个小时。
     */
    private fun nextSwitchSeconds(): Long {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai"))
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        val secOfDay = (cal.get(Calendar.HOUR_OF_DAY) * 3600 + cal.get(Calendar.MINUTE) * 60 + cal.get(Calendar.SECOND)).toLong()
        val weekend = dow == Calendar.SATURDAY || dow == Calendar.SUNDAY
        if (weekend) {
            // 周末全空闲 → 下一个高峰是周一 9:00
            val daysToMon = if (dow == Calendar.SATURDAY) 2L else 1L
            return daysToMon * 86400L + 9 * 3600 - secOfDay
        }
        return when {
            secOfDay < 9 * 3600 -> 9 * 3600 - secOfDay            // 凌晨/早间 → 9:00(高峰开始)
            secOfDay < 12 * 3600 -> 12 * 3600 - secOfDay          // 高峰 → 12:00(高峰结束)
            secOfDay < 14 * 3600 -> 14 * 3600 - secOfDay          // 午休空闲 → 14:00(高峰开始)
            secOfDay < 18 * 3600 -> 18 * 3600 - secOfDay          // 高峰 → 18:00(高峰结束)
            else -> (24 * 3600 - secOfDay) + 9 * 3600             // 18:00 后 → 次日 9:00
        }
    }

    private fun fmtRemain(sec: Long): String {
        val h = sec / 3600
        val m = (sec % 3600) / 60
        return if (h > 0) "${h}小时${m}分" else "${m}分${sec % 60}秒"
    }
}
