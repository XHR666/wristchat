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

    // 不在 init 中主动刷新：BalanceScreen 在实际切到余额页（page == 2）时才触发 refresh()，
    // 避免预创建邻页时提前发网络请求和全盘扫描会话导致冷启动左右滑动卡顿。

    fun refresh() {
        if (!refreshGate.tryEnter()) return
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
            val result = repo.fetch()
            val supports = settings.providerId == SettingsStore.PROVIDER_DEEPSEEK
            val nowSec = System.currentTimeMillis() / 1000
            val peak = Pricing.isPeak(nowSec)
            val peakLabel = if (Pricing.isHoliday(nowSec)) {
                "法定假期（北京时间）\n全天按空闲时段计费"
            } else if (peak) {
                "高峰时段（北京时间）\n距高峰结束：${fmtRemain(nextSwitchSeconds())}"
            } else {
                "空闲时段（北京时间）\n距下一高峰开始：${fmtRemain(nextSwitchSeconds())}"
            }

            val appTotal = sessionStore.briefs().sumOf { it.totalCost }

            val ui = BalanceUi(
                peak = peak,
                peakLabel = peakLabel,
                total = result.balance?.totalBalance ?: "--",
                available = if (result.balance?.isAvailable == true) "账户可用" else if (result.balance != null) "余额不足" else "",
                toppedUp = result.balance?.toppedUpBalance ?: "--",
                granted = result.balance?.grantedBalance ?: "--",
                currency = result.balance?.currency ?: "--",
                todayUsage = "¥${"%.4f".format(result.usage?.amount ?: 0.0)}",
                todayTokens = if ((result.usage?.tokens ?: 0L) > 0) "${result.usage!!.tokens}" else "",
                appTotalCost = "¥${"%.4f".format(appTotal)}",
                usageSource = when (result.usageSource) {
                    "platform" -> "平台实时用量"
                    "ledger" -> "本地记账（余额差值）"
                    else -> "未配置平台 Token"
                },
                hint = buildString {
                    if (!supports) append("当前服务商不支持余额查询（仅 DeepSeek 可用）\n")
                    append("高峰：周一至五 9-12、14-18（北京时间），其余含周末全空闲")
                    result.error?.let { append("\n上次错误：$it") }
                },
                supportsBalance = supports,
            )
            _ui.postValue(ui)
            _updatedAt.postValue(SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date()))
            _updatedAtMillis.postValue(System.currentTimeMillis())
            } finally {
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
