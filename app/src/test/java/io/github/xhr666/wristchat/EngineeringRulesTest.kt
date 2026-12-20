package io.github.xhr666.wristchat

import io.github.xhr666.wristchat.data.FormulaText
import io.github.xhr666.wristchat.data.JsonText
import io.github.xhr666.wristchat.data.Pricing
import io.github.xhr666.wristchat.data.SessionAccounts
import io.github.xhr666.wristchat.data.StreamRender
import io.github.xhr666.wristchat.data.ThinkLabel
import io.github.xhr666.wristchat.data.ToolTrace
import io.github.xhr666.wristchat.data.WebTools
import io.github.xhr666.wristchat.ui.chat.Latex
import io.github.xhr666.wristchat.ui.RimScroll
import io.github.xhr666.wristchat.ui.common.RoundInsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import io.github.xhr666.wristchat.data.ApiTranscript
import io.github.xhr666.wristchat.data.ChatMessage
import java.util.Calendar
import java.util.TimeZone

/**
 * 单元测试套件（每条用例均含双向断言且改坏实现必红）。
 * 跑法: `./check.sh --offline`
 */
class EngineeringRulesTest {

    // ---------- LaTeX 管线 ----------

    @Test fun `A1 sqrt 转成可读根号`() {
        assertEquals("√(2)", Latex.pretty("\\sqrt{2}"))
    }

    @Test fun `A2 frac 转成分数`() {
        assertEquals("(1)/(2)", Latex.pretty("\\frac{1}{2}"))
    }

    @Test fun `A3 上标转 unicode`() {
        assertEquals("x²", Latex.pretty("x^2"))
    }

    @Test fun `A4 希腊字母与运算符`() {
        val out = Latex.pretty("\\pi \\le \\infty")
        assertTrue("缺 π: $out", out.contains("π"))
        assertTrue("缺 ≤: $out", out.contains("≤"))
        assertTrue("缺 ∞: $out", out.contains("∞"))
    }

    @Test fun `A5 整份 LaTeX 文档 脚手架必须消失`() {
        val doc = """
            ```latex
            \documentclass{article}
            \usepackage{amsmath}
            \begin{document}
            **欧拉公式**
            ${'$'}${'$'}e^{i\pi} + 1 = 0${'$'}${'$'}
            \end{document}
            ```
        """.trimIndent()
        val out = Latex.pretty(doc)
        // 双向:该出现的出现
        assertTrue("正文丢了: $out", out.contains("欧拉公式"))
        assertTrue("公式内容丢了: $out", out.contains("1 = 0"))
        // 双向:不该出现的必须不出现(这条能失败:脚手架没删净就会红)
        listOf("documentclass", "usepackage", "begin{document}", "end{document}", "**", "```", "article", "amsmath")
            .forEach { bad -> assertFalse("残留脚手架 '$bad': $out", out.contains(bad)) }
    }

    @Test fun `A6 公式源码不得原样出现`() {
        val out = Latex.pretty("${'$'}\\sqrt{2}${'$'} 和 ${'$'}\\frac{1}{2}${'$'}")
        assertFalse("仍显示 \\sqrt 源码: $out", out.contains("\\sqrt"))
        assertFalse("仍显示 \\frac 源码: $out", out.contains("\\frac"))
        assertFalse("分隔符未去除: $out", out.contains("${'$'}"))
    }

    @Test fun `A7 hasMath 双向`() {
        assertTrue(Latex.hasMath("${'$'}x^2${'$'}"))
        assertTrue(Latex.hasMath("\\sqrt{2}"))
        assertTrue(Latex.hasMath("\\begin{document}"))
        assertFalse(Latex.hasMath("普通中文消息,没有公式"))
    }

    // ---------- 逐行从右往左(显示变换) ----------

    @Test fun `A8 逐行倒序 中文`() {
        assertEquals("?啥的发你给我", io.github.xhr666.wristchat.ui.chat.TextTransform.reversePerLine("我给你发的啥?"))
    }

    @Test fun `A9 逐行倒序 行序不变`() {
        assertEquals("cba\ndef", io.github.xhr666.wristchat.ui.chat.TextTransform.reversePerLine("abc\nfed"))
    }

    @Test fun `A10 含公式时不做倒序`() {
        val t = io.github.xhr666.wristchat.ui.chat.TextTransform
        assertFalse(t.shouldReverse(true, "\\sqrt{2}"))
        assertTrue(t.shouldReverse(true, "普通文字"))
        assertFalse(t.shouldReverse(false, "普通文字"))
    }

    // ---------- 原生兜底:向量/三角/空上标 ----------

    @Test fun `A11 向量与三角`() {
        assertTrue("向量内容丢失", Latex.pretty("\\vec{AB}").contains("A"))
        assertTrue("缺组合箭头", Latex.pretty("\\vec{AB}").contains("\u20D7"))
        assertTrue("三角丢失", Latex.pretty("\\triangle").contains("△"))
    }

    @Test fun `A12 空上标不得残留空括号`() {
        val out = Latex.pretty("H^{\\ominus}")
        assertFalse("出现空括号: $out", out.contains("()"))
        assertTrue("圆圈运算符丢失: $out", out.contains("⊖"))
    }

    // ---------- 计价(对照官方表折算 CNY) ----------

    @Test fun `P5 单片价格与峰谷倍数`() {
        val offSec = bjSec(2026, 10, 14, 13)   // 工作日 13:00 = 谷
        val peakSec = bjSec(2026, 10, 14, 15)  // 工作日 15:00 = 峰
        val off = Pricing.cost("deepseek-flash", offSec, 1_000_000, 1_000_000, 1_000_000)
        val peak = Pricing.cost("deepseek-flash", peakSec, 1_000_000, 1_000_000, 1_000_000)
        // 谷:0.02+1+4=5.02 元;峰:0.04+2+8=10.04 元(官方 $0.003/0.006、$0.15/0.30、$0.6/1.2 × 汇率≈7)
        assertEquals(5.02, off, 0.001)
        assertEquals(10.04, peak, 0.001)
        assertEquals(2.0, peak / off, 0.0001)   // 峰价应为谷价 2 倍(回归:索引写反会红)
    }

    // ---------- 计费时段(北京时间) ----------

    private fun bjSec(y: Int, m: Int, d: Int, h: Int, min: Int = 0): Long {
        val c = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai"))
        c.clear()
        c.set(y, m - 1, d, h, min, 0)
        return c.timeInMillis / 1000
    }

    @Test fun `P1 工作日高峰时段是 peak`() {
        assertTrue("2026-10-14 周三 10:00 应为峰", Pricing.isPeak(bjSec(2026, 10, 14, 10)))
        assertTrue("2026-10-14 周三 15:00 应为峰", Pricing.isPeak(bjSec(2026, 10, 14, 15)))
    }

    @Test fun `P2 工作日非高峰时段不是 peak`() {
        assertFalse("同日 08:00 应为谷", Pricing.isPeak(bjSec(2026, 10, 14, 8)))
        assertFalse("同日 13:00 应为谷", Pricing.isPeak(bjSec(2026, 10, 14, 13)))
        assertFalse("同日 19:00 应为谷", Pricing.isPeak(bjSec(2026, 10, 14, 19)))
    }

    @Test fun `P3 法定节假日全天不是 peak`() {
        assertFalse("国庆 2026-10-01 10:00", Pricing.isPeak(bjSec(2026, 10, 1, 10)))
        assertFalse("国庆 2026-10-07 15:00", Pricing.isPeak(bjSec(2026, 10, 7, 15)))
        assertFalse("春节 2026-02-18 10:00", Pricing.isPeak(bjSec(2026, 2, 18, 10)))
        assertTrue("2026-10-01 应被识别为假期", Pricing.isHoliday(bjSec(2026, 10, 1, 10)))
    }

    @Test fun `P4 周末(含调休上班的周末)全天不是 peak`() {
        assertFalse("2026-10-17 周六 10:00", Pricing.isPeak(bjSec(2026, 10, 17, 10)))
        assertFalse("调休上班日 2026-02-14 周六 10:00 仍按空闲", Pricing.isPeak(bjSec(2026, 2, 14, 10)))
    }

    // ---------- 流式渲染:未闭合符号先原样,闭合后才进 ready ----------

    @Test fun `S1 纯文本全部可渲染`() {
        val p = StreamRender.split("你好")
        assertEquals("你好", p.ready)
        assertEquals("", p.pending)
    }

    @Test fun `S2 未闭合加粗留在末尾`() {
        val p = StreamRender.split("先说 **没写完")
        assertEquals("先说 ", p.ready)
        assertEquals("**没写完", p.pending)
    }

    @Test fun `S3 闭合加粗全部可渲染`() {
        val p = StreamRender.split("**好**了")
        assertEquals("**好**了", p.ready)
        assertEquals("", p.pending)
    }

    @Test fun `S4 未闭合美元公式留在末尾`() {
        val p = StreamRender.split("式子 ${'$'}x^2")
        assertEquals("式子 ", p.ready)
        assertEquals("${'$'}x^2", p.pending)
    }

    @Test fun `S5 闭合美元公式全部可渲染`() {
        val p = StreamRender.split("式子 ${'$'}x^2${'$'} 完")
        assertEquals("式子 ${'$'}x^2${'$'} 完", p.ready)
        assertEquals("", p.pending)
    }

    @Test fun `S6 未闭合代码围栏留在末尾`() {
        val p = StreamRender.split("看\n```kt\nval a")
        assertEquals("看\n", p.ready)
        assertTrue(p.pending.startsWith("```"))
    }

    @Test fun `S7 未闭合方括号公式留在末尾`() {
        val p = StreamRender.split("前\\[a+b")
        assertEquals("前", p.ready)
        assertEquals("\\[a+b", p.pending)
    }

    // ---------- 会话金额 / 缓存命中率 ----------

    @Test fun `C1 消息花费大于会话头时用消息合计`() {
        // 会话头只记了标题请求 0.0424,消息上才是对话本身
        val shown = SessionAccounts.displayCost(0.0424, listOf(1.20, 3.04))
        assertEquals(4.24, shown, 0.0001)
    }

    @Test fun `C2 会话头已含标题附加费时不丢掉`() {
        val shown = SessionAccounts.displayCost(4.30, listOf(4.24))
        assertEquals(4.30, shown, 0.0001)
    }

    @Test fun `C3 缓存命中率读消息上的 hit miss`() {
        val rate = SessionAccounts.cacheHitRate(80, 20, 0, 0)
        assertEquals(0.8f, rate, 0.0001f)
    }

    @Test fun `C4 消息没有用量时命中率是 0`() {
        val rate = SessionAccounts.cacheHitRate(0, 0, 0, 0)
        assertEquals(0f, rate, 0.0001f)
    }

    @Test fun `C5 占用刚到 50MB 不提示,超过才提示`() {
        val limit = SessionAccounts.WARN_BYTES
        assertFalse(SessionAccounts.shouldWarn(limit))
        assertTrue(SessionAccounts.shouldWarn(limit + 1))
        assertFalse(SessionAccounts.shouldWarn(0))
    }

    // ---------- 圆屏页边 ----------

    @Test fun `R1 顶 12% 底 8%`() {
        assertEquals(27.96f, RoundInsets.topPad(233f), 0.01f)
        assertEquals(18.64f, RoundInsets.bottomPad(233f), 0.01f)
    }

    @Test fun `F1 pgfplots 不走绘图并留下可读文本`() {
        val src = "\\begin{tikzpicture}\\begin{axis}\\addplot{x};\\end{axis}\\end{tikzpicture}"
        assertTrue(FormulaText.unsupported(src))
        val shown = FormulaText.fallback(src)
        assertTrue("回退文本是空的", shown.isNotBlank())
    }

    @Test fun `F2 普通公式不算作图`() {
        assertFalse(FormulaText.unsupported("\\frac{1}{2}"))
    }

    @Test fun `T2 工具调用插在思考中间,收起时和思考是同一段`() {
        val segs = io.github.xhr666.wristchat.data.ThinkText.pieces("abcdef", "3\t正在搜索 天气")
        assertEquals(listOf(false, true, false), segs.map { it.tool })
        assertEquals(listOf("abc", "正在搜索 天气", "def"), segs.map { it.text })
        val legacy = io.github.xhr666.wristchat.data.ThinkText.pieces("先想", "已搜索 新闻")
        assertEquals("先想", legacy.first().text)
        assertTrue(legacy.last().tool)
        assertEquals("已搜索 新闻", legacy.last().text)
    }

    @Test fun `T3 倒序列表收起思考要往反方向拉`() {
        assertEquals(-40f, io.github.xhr666.wristchat.ui.ScrollAnchor.correction(40f, reverse = true), 0.01f)
        assertEquals(40f, io.github.xhr666.wristchat.ui.ScrollAnchor.correction(40f, reverse = false), 0.01f)
        assertEquals(0f, io.github.xhr666.wristchat.ui.ScrollAnchor.correction(0.2f, reverse = true), 0.01f)
    }

    @Test fun `Q1 快捷输入接在已有草稿后面`() {
        assertEquals("你好世界", io.github.xhr666.wristchat.ui.chat.QuickDraft.append("你好", "世界"))
        assertEquals("世界", io.github.xhr666.wristchat.ui.chat.QuickDraft.append("", "世界"))
        assertEquals("你好", io.github.xhr666.wristchat.ui.chat.QuickDraft.append("你好", ""))
    }

    @Test fun `T1 思考标题`() {
        assertEquals("思考中(用时3秒)", ThinkLabel.streaming(3))
        assertEquals("已思考(用时8秒)", ThinkLabel.done(8))
        assertEquals("已思考", ThinkLabel.done(0))
    }

    @Test fun `W1 联网工具不和记忆函数同时声明`() {
        val types = WebTools.toolTypes(search = true, read = true, memory = true)
        assertEquals(listOf(WebTools.SEARCH, WebTools.READ_URL), types)
        assertFalse(types.contains("memory_tool"))
        assertEquals(listOf(WebTools.SEARCH), WebTools.toolTypes(search = true, read = false, memory = true))
        assertEquals(listOf("memory_tool"), WebTools.toolTypes(search = false, read = false, memory = true))
    }

    @Test fun `W2 搜索过程能写成短句`() {
        assertEquals("正在搜索 今日新闻", ToolTrace.line("search", listOf("今日新闻"), "", false))
        assertEquals("已阅读 https://example.com", ToolTrace.line("read_link", emptyList(), "https://example.com", true))
        assertEquals("", ToolTrace.line("nope", emptyList(), "", false))
    }

    @Test fun `U1 设置根目录有分组标题且不含颜色模式`() {
        val titles = io.github.xhr666.wristchat.ui.SettingsCatalog.root.map { it.title }
        assertEquals("通用设置", titles.first())
        assertTrue(titles.contains("搜索服务"))
        assertTrue(titles.contains("数据备份"))
        assertFalse(titles.any { it.contains("颜色") })
        assertTrue(titles.indexOf("提供商") < titles.indexOf("搜索服务"))
        assertTrue(titles.indexOf("关于") < titles.indexOf("日志"))
        assertTrue(titles.indexOf("日志") < titles.indexOf("赞助"))
        assertEquals("赞助", titles.last())
    }

    @Test fun `N2 连接失败才会重试`() {
        assertTrue(io.github.xhr666.wristchat.data.NetRetry.again(500, 0, 2))
        assertTrue(io.github.xhr666.wristchat.data.NetRetry.again(0, 0, 2))
        assertFalse(io.github.xhr666.wristchat.data.NetRetry.again(400, 0, 2))
        assertFalse(io.github.xhr666.wristchat.data.NetRetry.again(500, 2, 2))
    }

    @Test fun `L4 两个反斜杠的命令要收成一个`() {
        val src = "\\\\frac{1}{2}"
        val out = io.github.xhr666.wristchat.data.LatexBodies.normalize(src)
        assertEquals("\\frac{1}{2}", out)
    }

    @Test fun `E1 流式两段要拼起来，不能只留最后一段`() {
        val lines = listOf(
            """data: {"choices":[{"delta":{"content":"你","reasoning_content":null}}]}""",
            """data: {"choices":[{"delta":{"content":"好","reasoning_content":"先"}}]}""",
        )
        val (content, reasoning) = io.github.xhr666.wristchat.data.SseChunk.fold(lines)
        assertEquals("你好", content)
        assertEquals("先", reasoning)
        val onlyFirst = io.github.xhr666.wristchat.data.SseChunk.fold(lines.take(1)).first
        assertEquals("你", onlyFirst)
    }

    @Test fun `L3 公式环境能被抽出来`() {
        val bodies = io.github.xhr666.wristchat.data.LatexBodies.extract("见 \\[a+b\\] 和 \$x\$")
        assertEquals(2, bodies.size)
        assertEquals("a+b", bodies[0])
        val soft = io.github.xhr666.wristchat.data.LatexBodies.soften("\\begin{align*} a &= b \\end{align*}")
        assertTrue(soft.contains("aligned"))
        assertFalse(soft.contains("align*"))
    }

    @Test fun `K1 有密钥的服务商名字带标记`() {
        assertEquals("DeepSeek（有 API Key）", io.github.xhr666.wristchat.data.ProviderLabel.of("DeepSeek", true))
        assertEquals("通义千问", io.github.xhr666.wristchat.data.ProviderLabel.of("通义千问", false))
    }

    @Test fun `U2 比已安装版本新的包才保留`() {
        assertTrue(io.github.xhr666.wristchat.data.UpdateApk.newerThanInstalled(53, 52))
        assertFalse(io.github.xhr666.wristchat.data.UpdateApk.newerThanInstalled(52, 52))
        assertFalse(io.github.xhr666.wristchat.data.UpdateApk.newerThanInstalled(51, 52))
    }

    @Test fun `S2 收起后把标题拉回原位，不跳到消息末尾`() {
        assertEquals(0f, io.github.xhr666.wristchat.ui.ScrollAnchor.hold(100f, 100f), 0.01f)
        assertEquals(36f, io.github.xhr666.wristchat.ui.ScrollAnchor.hold(80f, 116f), 0.01f)
        assertEquals(-20f, io.github.xhr666.wristchat.ui.ScrollAnchor.hold(100f, 80f), 0.01f)
        assertEquals(70f, io.github.xhr666.wristchat.ui.ScrollAnchor.hold(10f, 80f), 0.01f)
    }

    @Test fun `N1 JSON null 不会变成字符串 null`() {
        assertEquals("", JsonText.fromRaw(null))
        assertEquals("", JsonText.fromRaw(org.json.JSONObject.NULL))
        assertEquals("先想", JsonText.fromRaw("先想"))
        assertEquals("", JsonText.fromRaw(3))
    }

    @Test fun `F1 图表公式回退成说明而不是空白`() {
        val out = FormulaText.fallback("\\begin{axis}\\addplot{x};\\end{axis}")
        assertTrue(out.contains("图表"))
        assertFalse(out.contains("\\addplot"))
    }

    @Test fun `F2 普通公式画失败时仍有可读文本`() {
        val out = FormulaText.fallback("\\sqrt{2}")
        assertEquals("√(2)", out)
    }

    @Test fun `T1 思考中和已思考文案`() {
        assertTrue(ThinkLabel.streaming(3).startsWith("思考中"))
        assertTrue(ThinkLabel.done(3).startsWith("已思考"))
        assertFalse(ThinkLabel.done(3).contains("思考中"))
    }

    @Test fun `H1 开头的助手消息不会发给接口`() {
        val out = ApiTranscript.prepare(listOf(
            ChatMessage(role = "assistant", content = "本地提示"),
            ChatMessage(role = "user", content = "现在可以吗"),
        ))
        assertEquals(1, out.size)
        assertEquals("user", out[0].role)
    }

    @Test fun `H2 连续两条助手只保留紧跟用户的那条`() {
        val out = ApiTranscript.prepare(listOf(
            ChatMessage(role = "user", content = "问"),
            ChatMessage(role = "assistant", content = "答"),
            ChatMessage(role = "assistant", content = "⚠️ 错误"),
        ))
        assertEquals(2, out.size)
        assertEquals("答", out[1].content)
    }

    @Test fun `H3 错误气泡不会再送回去`() {
        val out = ApiTranscript.prepare(listOf(
            ChatMessage(role = "user", content = "问"),
            ChatMessage(role = "assistant", content = "⚠️ an assistant message must follow a user message"),
            ChatMessage(role = "user", content = "再问"),
        ))
        assertEquals(listOf("问\n再问"), out.map { it.content })
    }

    @Test fun `H4 报错气泡丢掉之后新提问并进上一条用户消息`() {
        val out = ApiTranscript.build(
            listOf(
                ChatMessage(role = "user", content = "问"),
                ChatMessage(role = "assistant", content = "⚠️ an assistant message must follow a user message"),
            ),
            ChatMessage(role = "user", content = "现在可以吗"),
        )
        assertEquals(listOf("user"), out.map { it.role })
        assertEquals("问\n现在可以吗", out[0].content)
    }

    @Test fun `H5 压缩摘要放进前言,不单独占一条消息`() {
        val history = listOf(
            ChatMessage(role = "system", content = "对话摘要(自动压缩):\n之前在谈环保"),
            ChatMessage(role = "assistant", content = "先说结论"),
            ChatMessage(role = "user", content = "继续"),
        )
        assertEquals("对话摘要(自动压缩):\n之前在谈环保\n\n先说结论", ApiTranscript.preface(history))
        val out = ApiTranscript.prepare(history)
        assertEquals(listOf("user"), out.map { it.role })
    }

    @Test fun `S1 滑块停在右侧 44 度轨道里`() {
        val (start, len) = RimScroll.thumb(0f, 0.2f)
        assertTrue(start >= RimScroll.TRACK_START - 0.01f)
        assertTrue(start + len <= RimScroll.TRACK_START + RimScroll.TRACK_SWEEP + 0.01f)
        assertEquals(8.8f, len, 0.01f)
        val (atEnd, lenEnd) = RimScroll.thumb(1f, 0.2f)
        assertTrue(atEnd > start)
        assertEquals(len, lenEnd, 0.01f)
    }

    @Test fun `S2 按像素决定画不画,一条超高消息也有滑块`() {
        val tall = RimScroll.metrics(0, 0, 2000, 1, 400, 0, 0, 0)
        assertNotNull(tall)
        val shown = RimScroll.fromScroll(tall!!.first, tall.second, tall.third)
        assertNotNull(shown)
        assertEquals(-22f, shown!!.first, 0.01f)
        assertEquals(8.8f, shown.second, 0.01f)
        val fitted = RimScroll.metrics(0, 0, 80, 2, 400, 0, 0, 0)
        assertNotNull(fitted)
        assertNull(RimScroll.fromScroll(fitted!!.first, fitted.second, fitted.third))
    }

    @Test fun `S4 滑块角度小幅抖动就保持上一帧`() {
        val prev = -22f to 10f
        assertEquals(prev, RimScroll.holdArc(prev, -21f to 10.4f))
        val jumped = RimScroll.holdArc(prev, -10f to 10f)
        assertEquals(-10f, jumped.first, 0.01f)
    }

    @Test fun `S3 聊天倒序时最新一条的滑块在轨道下端`() {
        val newest = RimScroll.fromScroll(0f, 400f, 2000f, fromEnd = true)
        val older = RimScroll.fromScroll(1600f, 400f, 2000f, fromEnd = true)
        assertNotNull(newest)
        assertNotNull(older)
        assertTrue(newest!!.first > older!!.first)
    }

    @Test fun `S5 滑块按条目走，不按平均高度跳`() {
        val top = RimScroll.place(0, 0, 80, 10, 2, false)
        val lower = RimScroll.place(8, 0, 400, 10, 2, false)
        assertNotNull(top)
        assertNotNull(lower)
        assertTrue(lower!!.first > top!!.first)
        val atNewest = RimScroll.place(0, 0, 80, 10, 2, true)
        assertTrue(atNewest!!.first > top.first)
        val short = RimScroll.place(3, 0, 80, 10, 2, false)!!
        val long = RimScroll.place(3, 0, 80, 10, 7, false)!!
        assertEquals(short.second, long.second, 0.01f)
    }

    @Test fun `L6 对齐符不会留在绘制尝试里`() {
        val tries = io.github.xhr666.wristchat.data.LatexBodies.attempts("\\begin{aligned} a &= b \\end{aligned}")
        assertTrue(tries.first().contains("&"))
        assertTrue(tries.any { !it.contains("&") && it.contains("array") })
    }

    @Test fun `L5 文档导言不是公式，换行的反斜杠要留下`() {
        val shown = io.github.xhr666.wristchat.data.LatexBodies.forDisplay(
            "\\documentclass{article}\n% 中文\n\\usepackage{ctex}\n\\[\na+b\n\\]")
        assertFalse(shown.contains("documentclass"))
        assertFalse(shown.contains("usepackage"))
        assertTrue(shown.contains("a+b"))
        assertEquals("", FormulaText.fallback("\\documentclass{article}"))
        val br = io.github.xhr666.wristchat.data.LatexBodies.normalize("a\\\\\n\\alpha")
        assertTrue(br.contains("\\\\"))
        assertTrue(br.contains("\\alpha"))
    }

    @Test fun `W3 搜索短句和引用都留在思考里`() {
        assertEquals("正在搜索 黎曼", io.github.xhr666.wristchat.data.ToolTrace.line("search", listOf("黎曼"), "", false))
        val segs = io.github.xhr666.wristchat.data.ThinkText.pieces("先想一下", "4\t正在搜索 黎曼", "Anthropic says")
        assertEquals(listOf("先想一下", "正在搜索 黎曼", "Anthropic says"), segs.map { it.text })
        assertEquals(listOf(false, true, true), segs.map { it.tool })
        val again = io.github.xhr666.wristchat.data.ThinkText.pieces("先想一下", "4\tAnthropic says", "Anthropic says")
        assertEquals(1, again.count { it.text == "Anthropic says" })
    }

    @Test fun `P1 邻页在首帧之后才预创建，滑动中的页不能是空的`() {
        assertEquals(0, io.github.xhr666.wristchat.ui.PageWarm.neighborCount(false))
        assertEquals(1, io.github.xhr666.wristchat.ui.PageWarm.neighborCount(true))
        assertTrue(io.github.xhr666.wristchat.ui.PageWarm.snapMs() in 100..220)
    }

    @Test fun `C1 弹窗表冠一格固定像素，连发只算一格`() {
        val first = io.github.xhr666.wristchat.ui.CrownStep.pixels(8f, 1_000L, 0L)
        assertEquals(12, first!!.first)
        assertNull(io.github.xhr666.wristchat.ui.CrownStep.pixels(-3f, 1_040L, first.second))
        assertEquals(-12, io.github.xhr666.wristchat.ui.CrownStep.pixels(-3f, 1_100L, first.second)!!.first)
        val dialog = io.github.xhr666.wristchat.ui.CrownStep.dialogDelta(2f, 64f)
        assertEquals(-64f, dialog, 0.01f)
        assertEquals(64f, io.github.xhr666.wristchat.ui.CrownStep.dialogDelta(-2f, 64f), 0.01f)
        assertEquals(0f, io.github.xhr666.wristchat.ui.CrownStep.dialogDelta(0f, 64f), 0.01f)
        val tick = io.github.xhr666.wristchat.ui.CrownTick.take(0f, 30f, 1_000L, 0L, 48f, 120L)
        assertFalse(tick.third)
        val fired = io.github.xhr666.wristchat.ui.CrownTick.take(tick.first, 20f, 1_000L, 0L, 48f, 120L)
        assertTrue(fired.third)
        val held = io.github.xhr666.wristchat.ui.CrownTick.take(0f, 80f, 1_050L, 1_000L, 48f, 120L)
        assertFalse(held.third)
        val mid = io.github.xhr666.wristchat.ui.common.RoundInsets.barInset(200f, 90f, 110f)
        val edge = io.github.xhr666.wristchat.ui.common.RoundInsets.barInset(200f, 170f, 198f)
        val nearer = io.github.xhr666.wristchat.ui.common.RoundInsets.chordInset(200f, 200f, 198f)
        assertEquals(nearer, edge, 0.01f)
        assertTrue(edge > mid + 20f)
        val fitted = io.github.xhr666.wristchat.ui.common.RoundInsets.dialogBox(233f, 168f, 190f)
        assertTrue(fitted.first < 190f)
        assertTrue(fitted.first > 120f)
    }

    @Test fun `H2 表冠震动不用手势开始常量`() {
        assertEquals(android.view.HapticFeedbackConstants.CLOCK_TICK, io.github.xhr666.wristchat.ui.CrownHaptic.viewConstant())
    }

    @Test fun `L7 章节命令收成标题，化学式收成下标`() {
        val shown = io.github.xhr666.wristchat.data.LatexBodies.forDisplay("\\section{反应焓变} 定义为")
        assertFalse(shown.contains("\\section"))
        assertTrue(shown.contains("反应焓变"))
        val tries = io.github.xhr666.wristchat.data.LatexBodies.attempts("\\ce{2H2O}")
        assertTrue(tries.any { it.contains("H_{2}") && !it.contains("\\ce") })
    }

    @Test fun `G1 pgfplots 坐标和 x 平方能抽成点`() {
        val coords = io.github.xhr666.wristchat.data.PgfPlot.series("\\addplot coordinates {(0,0) (1,2) (2,4)};")
        assertNotNull(coords)
        assertEquals(3, coords!!.points.size)
        assertEquals(4f, coords.points[2].second, 0.01f)
        val curve = io.github.xhr666.wristchat.data.PgfPlot.series("\\addplot[domain=-2:2] {x^2};")
        assertNotNull(curve)
        val mid = curve!!.points.minBy { kotlin.math.abs(it.first) }
        assertEquals(0f, mid.second, 0.05f)
        assertTrue(curve.points.first().second > 3f)
        val smooth = io.github.xhr666.wristchat.data.PgfPlot.series(
            "\\begin{axis}[xlabel={c/\\si{\\mol\\per\\liter}}]\\addplot[smooth, domain=-1:1] {x^2};\\end{axis}")
        assertNotNull(smooth)
        assertTrue(smooth!!.smooth)
        assertTrue(smooth.xlabel.contains("mol"))
        assertFalse(smooth.xlabel.contains("\\si"))
        assertTrue(smooth.points.size > 32)
    }

    @Test fun `T1 代码块里的 tikz 能抽出来，矩形和表格、空格也能认`() {
        val shown = io.github.xhr666.wristchat.data.LatexBodies.forDisplay(
            "```tikz\n\\begin{tikzpicture}\\draw (0,0) -- (1,0);\\end{tikzpicture}\n```")
        assertFalse(shown.contains("```"))
        assertTrue(io.github.xhr666.wristchat.data.LatexBodies.ranges(shown).any { it.second.contains("draw") })
        val rect = io.github.xhr666.wristchat.data.TikzSketch.parse("\\draw (0,0) rectangle (2,1);")
        assertNotNull(rect)
        assertTrue(rect!!.filterIsInstance<io.github.xhr666.wristchat.data.TikzSketch.Op.Poly>().single().pts.size >= 4)
        val bare = io.github.xhr666.wristchat.data.LatexBodies.ranges("\\draw (0,0) -- (2,0) -- (2,1);")
        assertTrue(bare.any { it.second.contains("draw") })
        val table = io.github.xhr666.wristchat.data.MdTables.parse("| a | b |\n| --- | --- |\n| 1 | 2 |")
        assertNotNull(table)
        assertEquals(listOf("a", "b"), table!!.header)
        assertEquals(listOf("1", "2"), table.rows[0])
        val parts = io.github.xhr666.wristchat.data.MdTables.split("前文\n| a | b |\n| --- | --- |\n| 1 | 2 |\n后文")
        assertEquals(3, parts.size)
        assertTrue(io.github.xhr666.wristchat.data.LatexBodies.attempts("kJ mol").first().contains("\\ "))
        assertFalse(io.github.xhr666.wristchat.data.LatexBodies.visibleSpaces("a+b").contains("\\ "))
        val chain = io.github.xhr666.wristchat.data.ChemFig.parse("\\chemfig{H-C-C-C-C-C-C-H}")
        assertNotNull(chain)
        assertTrue(io.github.xhr666.wristchat.data.ChemFig.canvas(chain!!).first > 480)
        assertEquals("氢", io.github.xhr666.wristchat.data.TikzSketch.plainLabel("\\textbf{氢}"))
        assertEquals("A", io.github.xhr666.wristchat.data.TikzSketch.plainLabel("\\begin{center}A\\end{center}"))
        val centered = io.github.xhr666.wristchat.data.LatexBodies.forDisplay("\\begin{center}见图\\end{center}")
        assertFalse(centered.contains("\\begin{center}"))
        assertTrue(centered.contains("见图"))
        assertEquals("1234", io.github.xhr666.wristchat.ui.common.PinInput.clamp("12a345", 4))
        assertEquals("", io.github.xhr666.wristchat.ui.common.PinInput.clamp("ab"))
        assertTrue(io.github.xhr666.wristchat.ui.common.RoundInsets.bottomSlack(233f, 227f) > 40f)
        assertEquals(12, io.github.xhr666.wristchat.ui.common.RoundInsets.editorBottomPad(80, 28, 120, 40))
        assertEquals(120, io.github.xhr666.wristchat.ui.common.RoundInsets.editorBottomPad(400, 28, 120, 40))
        assertEquals(120, io.github.xhr666.wristchat.ui.common.RoundInsets.editorBottomPad(0, 28, 120, 40))
        assertFalse(io.github.xhr666.wristchat.data.NetRetry.again(0, 0, 2, delivered = true))
        assertTrue(io.github.xhr666.wristchat.data.NetRetry.again(0, 0, 2, delivered = false))
        assertFalse(io.github.xhr666.wristchat.data.NetRetry.sawTokens("data: [DONE]"))
        assertFalse(io.github.xhr666.wristchat.data.NetRetry.sawTokens("data: {\"choices\":[]}"))
        assertFalse(io.github.xhr666.wristchat.data.NetRetry.sawTokens("data: {\"choices\":[{\"delta\":{\"role\":\"assistant\"}}]}"))
        assertTrue(io.github.xhr666.wristchat.data.NetRetry.sawTokens("data: {\"choices\":[{\"delta\":{\"content\":\"你\"}}]}"))
        assertFalse(io.github.xhr666.wristchat.data.PartialPace.due(1_000L, 1_050L, 80L))
        assertTrue(io.github.xhr666.wristchat.data.PartialPace.due(1_000L, 1_080L, 80L))
        val summed = io.github.xhr666.wristchat.data.TokenUsage(
            promptTokens = 100, completionTokens = 20, totalTokens = 120, cacheHit = 40, cacheMiss = 60,
        ).withContinuation(io.github.xhr666.wristchat.data.TokenUsage(
            promptTokens = 130, completionTokens = 10, totalTokens = 140, cacheHit = 100, cacheMiss = 30,
        ))
        assertEquals(130, summed.promptTokens)
        assertEquals(30, summed.completionTokens)
        assertEquals(260, summed.totalTokens)
        assertEquals(140, summed.cacheHit)
        val mathTable = io.github.xhr666.wristchat.data.MdTables.parse("| 能量 | \$E=mc^2\$ |\n| --- | --- |\n| a | b |")
        assertEquals("\$E=mc^2\$", mathTable!!.header[1])
        assertTrue(io.github.xhr666.wristchat.data.TikzSketch.drawLabels("\\draw (0,0) -- (1,0); \\node at (1,0) {氢};"))
        assertFalse(io.github.xhr666.wristchat.data.TikzSketch.drawLabels("\\addplot {x};"))
        assertEquals("已保存", io.github.xhr666.wristchat.data.StreamText.show("已保存", "", true))
        assertEquals("新", io.github.xhr666.wristchat.data.StreamText.show("已保存", "新", true))
        assertEquals(5_500L, io.github.xhr666.wristchat.data.StreamText.elapsed(1_000L, 2_500L, 4_000L))
        assertEquals("已有新增", io.github.xhr666.wristchat.data.StreamText.mergeReason("已有", "新增"))
        assertEquals("已有新增", io.github.xhr666.wristchat.data.StreamText.mergeReason("已有", "已有新增"))
        val bold = io.github.xhr666.wristchat.data.MdTables.parse("| **粗** | b |\n| --- | --- |\n| 1 | 2 |")
        assertEquals("**粗**", bold!!.header[0])
    }

    @Test fun `K2 233dp 圆屏上四行密码键落在圆内`() {
        assertTrue(io.github.xhr666.wristchat.ui.lock.LockPad.fits(233f))
        assertTrue(io.github.xhr666.wristchat.ui.lock.LockPad.keyDp(233f) <= 32f)
    }

    @Test fun `L8 化学式进公式，杂命令和汉字不会整段打回纯文本`() {
        val tries = io.github.xhr666.wristchat.data.LatexBodies.attempts(
            "\\begin{equation}\\ce{2H2(g) + O2(g) -> 2H2O(l)}\\end{equation}")
        assertTrue(tries.any {
            !it.contains("\\ce") && !it.contains("equation") && it.contains("H_{2}") && it.contains("\\rightarrow")
        })
        val shown = io.github.xhr666.wristchat.data.LatexBodies.forDisplay(
            "\\section{示例}\n\\ce{2H2(g) + O2(g) -> 2H2O(l)}")
        assertFalse(shown.contains("\\section"))
        assertFalse(shown.contains("\\ce"))
        assertTrue(shown.contains("H_{2}"))
        val inside = io.github.xhr666.wristchat.data.LatexBodies.forDisplay("\\[\\ce{2H2O}\\]")
        assertFalse(inside.contains("$"))
        assertTrue(inside.contains("H_{2}"))
        val enthalpy = io.github.xhr666.wristchat.data.LatexBodies.safe(
            "\\Delta_r H^{Θ} = -571.6\\,\\mathrm{kJ\\cdot mol^{-1}}")
        assertFalse(enthalpy.contains("Θ"))
        assertFalse(enthalpy.contains("\\mathrm"))
        assertTrue(enthalpy.contains("\\Theta"))
        assertTrue(enthalpy.contains("kJ"))
        val plot = io.github.xhr666.wristchat.data.LatexBodies.extract(
            "\\begin{axis}\\addplot[domain=-2:2]{x^2};\\end{axis}")
        assertTrue(plot.any { it.contains("addplot") })
    }

    @Test fun `L9 环境结束符配对，公式和文字分成不同块`() {
        val shown = io.github.xhr666.wristchat.data.LatexBodies.forDisplay(
            "滴定曲线\\begin{tikzpicture}\\begin{axis}\\addplot {x};\\end{axis}\\end{tikzpicture}\\end{table}")
        val rs = io.github.xhr666.wristchat.data.LatexBodies.ranges(shown)
        assertEquals(1, rs.size)
        val after = shown.substring(rs[0].first.last + 1)
        assertFalse(after.contains("end{tikzpicture}"))
        assertFalse(shown.contains("end{table}"))
        val laid = io.github.xhr666.wristchat.data.LatexBodies.layout("氢气的燃烧：\\[2H_{2}\\]几点说明：")
        assertEquals(3, laid.blocks.size)
        val head = laid.blocks[0] as io.github.xhr666.wristchat.data.LatexBodies.Block.Md
        val math = laid.blocks[1] as io.github.xhr666.wristchat.data.LatexBodies.Block.Math
        val tail = laid.blocks[2] as io.github.xhr666.wristchat.data.LatexBodies.Block.Md
        assertTrue(head.text.contains("燃烧"))
        assertFalse(head.text.contains("H_"))
        assertTrue(math.body.contains("H_"))
        assertFalse(math.body.contains("几点"))
        assertTrue(tail.text.contains("几点"))
        assertFalse(tail.text.contains("H_"))
    }

    @Test fun `L10 表格线、单位和设置命令不再留成源码`() {
        val table = io.github.xhr666.wristchat.data.LatexBodies.forDisplay(
            "\\begin{tabular}{cc}\\toprule a & b\\\\\\midrule\\end{tabular}")
        assertTrue(table.contains("\\begin{array}"))
        assertTrue(table.contains("\\hline"))
        assertFalse(table.contains("toprule"))
        assertFalse(table.contains("tabular"))
        val line = io.github.xhr666.wristchat.data.LatexBodies.forDisplay(
            "booktabs 的 \\toprule/\\midrule 比 \\hline 好看得多")
        assertFalse(line.contains("\\"))
        assertTrue(line.contains("booktabs"))
        val si = io.github.xhr666.wristchat.data.LatexBodies.forDisplay(
            "\\sisetup{per-mode=symbol}\n电离度（\\SI{298}{K}）")
        assertFalse(si.contains("sisetup"))
        assertFalse(si.contains("\\SI"))
        assertTrue(si.contains("298"))
        assertTrue(si.contains("K"))
        val uni = io.github.xhr666.wristchat.data.LatexBodies.attempts("K_{a} α")
        assertTrue(uni.any { it.contains("\\alpha") && !it.contains("α") })
    }

    @Test fun `F1 长公式保持原宽，超过气泡才横向滑动`() {
        assertEquals(1f, io.github.xhr666.wristchat.ui.FormulaLayout.scale(900, 200), 0.001f)
        assertEquals(900, io.github.xhr666.wristchat.ui.FormulaLayout.placedWidth(900, 200))
        assertTrue(io.github.xhr666.wristchat.ui.FormulaLayout.scrolls(900, 200))
        assertFalse(io.github.xhr666.wristchat.ui.FormulaLayout.scrolls(80, 200))
        assertTrue(io.github.xhr666.wristchat.ui.FormulaLayout.plotWidth(220) >= 400)
    }

    @Test fun `D1 标题换行后内容区仍给底部按钮留高度`() {
        val wrapped = io.github.xhr666.wristchat.ui.DialogFit.contentMax(170f, 44f, 36f, 20f)
        assertEquals(70f, wrapped, 0.01f)
        assertTrue(wrapped + 44f + 36f + 20f <= 170.5f)
        assertTrue(wrapped < io.github.xhr666.wristchat.ui.DialogFit.contentMax(170f, 22f, 36f, 20f))
    }

    @Test fun `L11 分数补花括号，外层方框能拆开，beamer 收成正文`() {
        assertEquals("\\frac{1}{2}", io.github.xhr666.wristchat.data.LatexBodies.braceFrac("\\frac12"))
        assertEquals("\\frac{a}{b}", io.github.xhr666.wristchat.data.LatexBodies.braceFrac("\\frac{a}{b}"))
        assertEquals("a+b", io.github.xhr666.wristchat.data.LatexBodies.unwrapBox("\\boxed{a+b}"))
        assertNull(io.github.xhr666.wristchat.data.LatexBodies.unwrapBox("x+\\boxed{a}"))
        val slide = io.github.xhr666.wristchat.data.LatexBodies.forDisplay(
            "\\begin{frame}\\frametitle{标题}\\begin{block}{块}a+b\\end{block}\\end{frame}")
        assertFalse(slide.contains("\\begin{frame}"))
        assertFalse(slide.contains("\\end{frame}"))
        assertTrue(slide.contains("标题"))
        assertTrue(slide.contains("块"))
        assertTrue(slide.contains("a+b"))
        assertEquals(20f, io.github.xhr666.wristchat.ui.FormulaInk.paintPx(20f), 0.01f)
        assertEquals(80f, io.github.xhr666.wristchat.ui.FormulaInk.paintPx(80f), 0.01f)
        assertEquals(2, io.github.xhr666.wristchat.ui.FormulaInk.PAD)
    }

    @Test fun `G2 chemfig 支链和 tikz 折线能拆成图形`() {
        val water = io.github.xhr666.wristchat.data.ChemFig.parse("\\chemfig{H-O-H}")
        assertNotNull(water)
        assertEquals(3, water!!.atoms.size)
        assertEquals(2, water.bonds.size)
        val acid = io.github.xhr666.wristchat.data.ChemFig.parse("\\chemfig{H-C(=O)-OH}")
        assertNotNull(acid)
        assertEquals(4, acid!!.atoms.size)
        assertTrue(acid.bonds.any { it.order == 2 })
        val group = io.github.xhr666.wristchat.data.ChemFig.parse("\\chemfig{H_3C-CH_2-OH}")
        assertNotNull(group)
        assertEquals(3, group!!.atoms.size)
        assertEquals(2, group.bonds.size)
        assertTrue(group.atoms[0].text.contains("C"))
        val parts = io.github.xhr666.wristchat.data.ChemFig.pieces("H_3C")
        assertEquals(listOf("H", "3", "C"), parts.map { it.text })
        assertEquals(listOf(0, -1, 0), parts.map { it.script })
        val scheme = io.github.xhr666.wristchat.data.LatexBodies.forDisplay(
            "\\schemestart\n\\chemfig{H_3C-C(=[:30]O)-OH}\n\\+\n\\chemfig{HO-CH_2Cl}\n\\arrow{<=>[\$\\Delta\$][0,1.8]}\n\\schemestop")
        assertFalse(scheme.contains("schemestop"))
        assertFalse(scheme.contains("\\arrow"))
        assertFalse(scheme.contains("0,1.8"))
        assertTrue(scheme.contains("\\chemfig{HO-CH_2Cl}"))
        val verb = io.github.xhr666.wristchat.data.LatexBodies.forDisplay("方向用 \\verb|[2]| 和 \\verb|\\arrow{<=>}|")
        assertTrue(verb.contains("[2]"))
        assertTrue(verb.contains("\\arrow{<=>}"))
        assertFalse(verb.contains("\\verb"))
        val boxed = io.github.xhr666.wristchat.data.LatexBodies.layout("升高\\boxed{\\text{增大浓度}}。")
        assertTrue(boxed.blocks.any { it is io.github.xhr666.wristchat.data.LatexBodies.Block.Math && it.body.contains("boxed") })
        assertEquals("增大浓度", io.github.xhr666.wristchat.data.LatexBodies.boxText("\\boxed{\\text{增大浓度}}"))
        val ring = io.github.xhr666.wristchat.data.ChemFig.parse("\\chemfig{*6(-=-=-=)}")
        assertNotNull(ring)
        assertEquals(6, ring!!.atoms.size)
        assertEquals(6, ring.bonds.size)
        assertTrue(ring.bonds.count { it.order == 2 } >= 3)
        val (w, h) = io.github.xhr666.wristchat.data.ChemFig.canvas(water)
        assertTrue("水分子不该撑出大块空白,宽 $w", w < 360)
        assertTrue("水分子不该撑出大块空白,高 $h", h < 180)
        assertNull(io.github.xhr666.wristchat.data.ChemFig.parse("x+\\chemfig{H-O-H}"))
        val ops = io.github.xhr666.wristchat.data.TikzSketch.parse("\\draw (0,0) -- (1,1); \\node at (0,1) {A};")
        assertNotNull(ops)
        val poly = ops!!.filterIsInstance<io.github.xhr666.wristchat.data.TikzSketch.Op.Poly>().single()
        assertEquals(2, poly.pts.size)
        val label = ops.filterIsInstance<io.github.xhr666.wristchat.data.TikzSketch.Op.Label>().single()
        assertEquals("A", label.text)
        assertEquals(0f, label.at.first, 0.01f)
    }

    @Test fun `M1 上下文条数 0 不截断，正数只留最近几条`() {
        val all = (1..5).map { io.github.xhr666.wristchat.data.ChatMessage(role = "user", content = it.toString()) }
        assertEquals(5, io.github.xhr666.wristchat.data.ContextLimit.tail(all, 0).size)
        assertEquals(listOf("4", "5"), io.github.xhr666.wristchat.data.ContextLimit.tail(all, 2).map { it.content })
        assertEquals("", io.github.xhr666.wristchat.data.MessageStamp.text(0L))
        val stamp = io.github.xhr666.wristchat.data.MessageStamp.text(1_704_067_200_000L)
        assertTrue(stamp.matches(Regex("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}")))
    }

    @Test fun `C2 被盖住的列表不能再听表冠，字体只认三种`() {
        assertFalse(io.github.xhr666.wristchat.ui.RotaryGate.listen(true, true))
        assertTrue(io.github.xhr666.wristchat.ui.RotaryGate.listen(true, false))
        assertFalse(io.github.xhr666.wristchat.ui.RotaryGate.listen(false, false))
        assertEquals("衬线体", io.github.xhr666.wristchat.ui.ChatFont.label("serif"))
        assertEquals("等宽字体", io.github.xhr666.wristchat.ui.ChatFont.label("mono"))
        assertEquals("默认", io.github.xhr666.wristchat.ui.ChatFont.label("nope"))
    }

    @Test fun `R2 靠近圆边的左右留白大于圆心`() {
        val atTop = RoundInsets.chordInset(233f, 233f, RoundInsets.topPad(233f))
        val atCenter = RoundInsets.chordInset(233f, 233f, 116.5f)
        assertTrue("顶边留白应明显大于 0,实际 $atTop", atTop > 20f)
        assertTrue("圆心留白应接近 0,实际 $atCenter", atCenter < 1f)
        assertTrue(atTop > atCenter)
    }

    // ---------- 行内 LaTeX / Markdown 混排 / 中文混合方框 / 滑动防翻页 / 同步与脱敏 ----------

    @Test fun `L12 短公式与前后文字同行合并，超宽公式单独成块`() {
        val doc = io.github.xhr666.wristchat.data.RichDoc.parse("当 ${'$'}x > 0${'$'} 时，有 ${'$'}f(x)=x^2${'$'} 成立")
        val inlineBlocks = io.github.xhr666.wristchat.data.RichDoc.layoutForWidth(doc.nodes, 300) { 80 }
        assertEquals("短公式应与前后文字留在同一段里", 1, inlineBlocks.size)
        val para = inlineBlocks[0] as io.github.xhr666.wristchat.data.RichDoc.RenderBlock.Paragraph
        assertEquals(listOf("x > 0", "f(x)=x^2"), para.inlineFormulas.map { it.body })
        assertTrue(para.markdown.contains("当 "))
        assertTrue(para.markdown.contains(" 时，有 "))
        assertTrue(para.markdown.contains(" 成立"))
        para.inlineFormulas.forEach { slot ->
            assertTrue("占位符缺失", para.markdown.contains(slot.placeholder))
            assertFalse("占位符不能含 Markdown 特殊字符", slot.placeholder.any { it in "*_\\[]$`<>~#" })
        }

        val mixedBlocks = io.github.xhr666.wristchat.data.RichDoc.layoutForWidth(doc.nodes, 300) { body ->
            if (body.contains("f(x)")) 360 else 80
        }
        assertEquals("超宽公式必须拆成独立块", 3, mixedBlocks.size)
        assertTrue(mixedBlocks[0] is io.github.xhr666.wristchat.data.RichDoc.RenderBlock.Paragraph)
        val wide = mixedBlocks[1] as io.github.xhr666.wristchat.data.RichDoc.RenderBlock.WideMath
        assertEquals("f(x)=x^2", wide.body)
        val tail = mixedBlocks[2] as io.github.xhr666.wristchat.data.RichDoc.RenderBlock.Paragraph
        assertTrue(tail.markdown.contains("成立"))

        val inlineDisplay = io.github.xhr666.wristchat.data.RichDoc.parse("答案是 \\[x=1\\] 完毕")
        val singleRow = io.github.xhr666.wristchat.data.RichDoc.layoutForWidth(inlineDisplay.nodes, 300) { 60 }
        assertEquals("同行短公式应允许后接文字", 1, singleRow.size)
        val rowPara = singleRow[0] as io.github.xhr666.wristchat.data.RichDoc.RenderBlock.Paragraph
        assertEquals(listOf("x=1"), rowPara.inlineFormulas.map { it.body })
        assertTrue(rowPara.markdown.contains("完毕"))

        val ownLine = io.github.xhr666.wristchat.data.RichDoc.parse("前\n${'$'}${'$'}x^2${'$'}${'$'}\n后")
        val split = io.github.xhr666.wristchat.data.RichDoc.layoutForWidth(ownLine.nodes, 300) { 60 }
        assertTrue("独立行块级公式保持独立块", split.any { it is io.github.xhr666.wristchat.data.RichDoc.RenderBlock.WideMath && it.body == "x^2" })
    }

    @Test fun `L13 Markdown 穿插 LaTeX 不丢失公式也不撕碎格式`() {
        // 1. 粗体/标题/引用/列表包裹行内公式
        val boldDoc = io.github.xhr666.wristchat.data.RichDoc.parse("**重要：当 ${'$'}x^2${'$'} 大于零时**结论成立")
        val boldBlocks = io.github.xhr666.wristchat.data.RichDoc.layoutForWidth(boldDoc.nodes, 300) { 60 }
        assertEquals(1, boldBlocks.size)
        val bp = boldBlocks[0] as io.github.xhr666.wristchat.data.RichDoc.RenderBlock.Paragraph
        assertEquals(listOf("x^2"), bp.inlineFormulas.map { it.body })
        assertTrue("粗体边界必须保持完整", bp.markdown.startsWith("**重要：当 ") && bp.markdown.contains(" 大于零时**结论成立"))

        val mdMix = io.github.xhr666.wristchat.data.RichDoc.parse(
            "### 标题 ${'$'}E=mc^2${'$'}\n> 引用 ${'$'}a+b${'$'} 结论\n- 列表 ${'$'}\\frac{1}{2}${'$'} 结束")
        val mixBlocks = io.github.xhr666.wristchat.data.RichDoc.layoutForWidth(mdMix.nodes, 300) { 60 }
        assertEquals(1, mixBlocks.size)
        val mp = mixBlocks[0] as io.github.xhr666.wristchat.data.RichDoc.RenderBlock.Paragraph
        assertEquals(listOf("E=mc^2", "a+b", "\\frac{1}{2}"), mp.inlineFormulas.map { it.body })
        assertTrue(mp.markdown.contains("### 标题 "))
        assertTrue(mp.markdown.contains("> 引用 "))
        assertTrue(mp.markdown.contains("- 列表 "))

        // 2. 分隔线 ***、金额 $5、转义 \$10 不得截断后续公式
        val afterHr = io.github.xhr666.wristchat.data.RichDoc.parse(
            "单价 ${'$'}5 和 \\${'$'}10\n\n***\n\n公式 ${'$'}x^2 + 1${'$'} 完成")
        assertEquals("", afterHr.pending)
        val hrBlocks = io.github.xhr666.wristchat.data.RichDoc.layoutForWidth(afterHr.nodes, 300) { 60 }
        val allBodies = hrBlocks.flatMap { b ->
            when (b) {
                is io.github.xhr666.wristchat.data.RichDoc.RenderBlock.Paragraph -> b.inlineFormulas.map { it.body }
                is io.github.xhr666.wristchat.data.RichDoc.RenderBlock.WideMath -> listOf(b.body)
                else -> emptyList()
            }
        }
        assertTrue("分隔线与金额后的公式不能丢失: $allBodies", allBodies.contains("x^2 + 1"))
        assertFalse("金额不能误抽成公式: $allBodies", allBodies.any { it.contains("5") })

        // 3. StreamRender 不被 *** 或转义 \$ 卡死
        val sHr = StreamRender.split("上文\n***\n下文 ${'$'}x^2${'$'}")
        assertEquals("", sHr.pending)
        val sEsc = StreamRender.split("价格 \\${'$'}5 和 ${'$'}x^2${'$'}")
        assertEquals("", sEsc.pending)

        // 4. 非 LaTeX 代码块与行内代码内的 $ 保持原样且不吞掉后续公式
        val codeDoc = io.github.xhr666.wristchat.data.RichDoc.parse(
            "```python\ns = \"${'$'}x\"\n```\n行内 `echo ${'$'}HOME` 和公式 ${'$'}y^2${'$'}")
        val codeBlocks = io.github.xhr666.wristchat.data.RichDoc.layoutForWidth(codeDoc.nodes, 300) { 60 }
        val codePara = codeBlocks.filterIsInstance<io.github.xhr666.wristchat.data.RichDoc.RenderBlock.Paragraph>().single()
        assertTrue("代码围栏应保留", codePara.markdown.contains("```python"))
        assertTrue("行内代码应保留", codePara.markdown.contains("`echo ${'$'}HOME`"))
        assertEquals(listOf("y^2"), codePara.inlineFormulas.map { it.body })

        // 5. 表格单元格内的 $|x|$ 不能被竖线劈碎
        val absTable = io.github.xhr666.wristchat.data.MdTables.parse("| 函数 | 定义 |\n| --- | --- |\n| 绝对值 | ${'$'}|x|${'$'} |")
        assertNotNull(absTable)
        assertEquals(2, absTable!!.rows[0].size)
        assertEquals("${'$'}|x|${'$'}", absTable.rows[0][1])

        // 6. visibleSpaces 不能破坏上下标和 \left 语法
        val spPow = io.github.xhr666.wristchat.data.LatexBodies.visibleSpaces("x ^ 2")
        assertFalse("上标后不能插强制空格: $spPow", spPow.contains("^\\ "))
        val spLeft = io.github.xhr666.wristchat.data.LatexBodies.visibleSpaces("\\left ( x \\right )")
        assertFalse("\\left 后不能插强制空格: $spLeft", spLeft.contains("\\left\\ "))
    }

    @Test fun `L14 中文方框混合 Markdown 与 LaTeX 完整提取并渲染`() {
        // 1. 多层花括号嵌套 + 中文 + 分式根号
        val deep = io.github.xhr666.wristchat.data.RichDoc.parse(
            "答案：\\boxed{\\text{解：} x = \\frac{-b \\pm \\sqrt{b^2-4ac}}{2a}}")
        val deepBox = deep.nodes.filterIsInstance<io.github.xhr666.wristchat.data.RichDoc.Node.Box>().singleOrNull()
        assertNotNull("多层嵌套中文方框必须识别为 Box", deepBox)
        assertTrue("中文内容不能丢: ${deepBox!!.content}", deepBox.content.contains("解："))
        assertTrue("分式与根号不能被删掉: ${deepBox.content}", deepBox.content.contains("\\frac") && deepBox.content.contains("\\sqrt"))
        val deepInner = io.github.xhr666.wristchat.data.RichDoc.parse(deepBox.content)
        val deepBlocks = io.github.xhr666.wristchat.data.RichDoc.layoutForWidth(deepInner.nodes, 300) { 80 }
        val deepPara = deepBlocks.filterIsInstance<io.github.xhr666.wristchat.data.RichDoc.RenderBlock.Paragraph>().single()
        assertTrue(deepPara.markdown.contains("解："))
        assertTrue("方框内公式应可抽取渲染", deepPara.inlineFormulas.any { it.body.contains("\\frac") })

        // 2. 方框同时含中文 + Markdown 粗体 + 行内 LaTeX
        val mixed = io.github.xhr666.wristchat.data.RichDoc.parse(
            "\\boxed{**结论**：当 ${'$'}x > 0${'$'} 时，${'$'}\\frac{1}{x} > 0${'$'}}")
        val mixedBox = mixed.nodes.filterIsInstance<io.github.xhr666.wristchat.data.RichDoc.Node.Box>().singleOrNull()
        assertNotNull("中文+Markdown+LaTeX 方框必须识别为 Box", mixedBox)
        val mixedInner = io.github.xhr666.wristchat.data.RichDoc.parse(mixedBox!!.content)
        val mixedBlocks = io.github.xhr666.wristchat.data.RichDoc.layoutForWidth(mixedInner.nodes, 300) { 60 }
        val mixedPara = mixedBlocks.filterIsInstance<io.github.xhr666.wristchat.data.RichDoc.RenderBlock.Paragraph>().single()
        assertTrue("Markdown 粗体应保留: ${mixedPara.markdown}", mixedPara.markdown.contains("**结论**"))
        assertEquals(listOf("x > 0", "\\frac{1}{x} > 0"), mixedPara.inlineFormulas.map { it.body })

        // 3. 数学分隔符包裹的方框含 Markdown 与裸 LaTeX
        val mathBox = io.github.xhr666.wristchat.data.RichDoc.parse(
            "${'$'}${'$'}\\boxed{**结论**：x = \\frac{1}{2}}${'$'}${'$'}")
        val mb = mathBox.nodes.filterIsInstance<io.github.xhr666.wristchat.data.RichDoc.Node.Box>().singleOrNull()
        assertNotNull("$$\\boxed{}$$ 含中文 Markdown+LaTeX 必须识别为 Box", mb)
        assertTrue(mb!!.content.contains("**结论**"))
        val mbInner = io.github.xhr666.wristchat.data.RichDoc.parse(mb.content)
        val mbMath = mbInner.nodes.filterIsInstance<io.github.xhr666.wristchat.data.RichDoc.Node.Math>()
        assertTrue("裸 LaTeX 应转成可渲染公式: ${mb.content}", mbMath.any { it.body.contains("\\frac{1}{2}") })

        // 4. \textbf + 裸 LaTeX 方框
        val tbBox = io.github.xhr666.wristchat.data.RichDoc.parse(
            "${'$'}${'$'}\\boxed{\\textbf{答案：} E = mc^2}${'$'}${'$'}")
        val tb = tbBox.nodes.filterIsInstance<io.github.xhr666.wristchat.data.RichDoc.Node.Box>().singleOrNull()
        assertNotNull(tb)
        assertTrue("textbf 应转为 Markdown 粗体: ${tb!!.content}", tb.content.contains("**答案：**"))
        assertTrue(tb.content.contains("E = mc^2"))

        // 5. tcolorbox 与 fcolorbox 环境含中文、Markdown 和 LaTeX
        val tcb = io.github.xhr666.wristchat.data.RichDoc.parse(
            "\\begin{tcolorbox}[title=核心定理]\n**勾股定理**：${'$'}a^2+b^2=c^2${'$'}\n\\end{tcolorbox}")
        val tcbBox = tcb.nodes.filterIsInstance<io.github.xhr666.wristchat.data.RichDoc.Node.Box>().singleOrNull()
        assertNotNull("tcolorbox 应识别为 Box", tcbBox)
        assertEquals("核心定理", tcbBox!!.title)
        assertTrue(tcbBox.content.contains("**勾股定理**"))
        assertTrue(tcbBox.content.contains("a^2+b^2=c^2"))

        val fcb = io.github.xhr666.wristchat.data.RichDoc.parse(
            "\\fcolorbox{red}{white}{**注意**：${'$'}x = \\frac{1}{2}${'$'}}")
        val fcbBox = fcb.nodes.filterIsInstance<io.github.xhr666.wristchat.data.RichDoc.Node.Box>().singleOrNull()
        assertNotNull("fcolorbox 应识别为 Box", fcbBox)
        assertTrue(fcbBox!!.content.contains("**注意**"))
        assertTrue(fcbBox.content.contains("\\frac{1}{2}"))

        // 6. 纯公式方框仍走数学节点
        val pureBox = io.github.xhr666.wristchat.data.RichDoc.parse("${'$'}${'$'}\\boxed{E = mc^2}${'$'}${'$'}")
        assertTrue("纯数学方框不应误转文字框", pureBox.nodes.none { it is io.github.xhr666.wristchat.data.RichDoc.Node.Box })
        assertTrue(pureBox.nodes.any { it is io.github.xhr666.wristchat.data.RichDoc.Node.Math && it.body.contains("E = mc^2") })

        // 7. 普通公式中顶层 \text{中文} 不被丢弃
        val cnMath = io.github.xhr666.wristchat.data.RichDoc.parse("${'$'}${'$'}\\text{动能} = \\frac{1}{2}mv^2${'$'}${'$'}")
        val cnBlocks = io.github.xhr666.wristchat.data.RichDoc.layoutForWidth(cnMath.nodes, 300) { 80 }
        val cnPara = cnBlocks.filterIsInstance<io.github.xhr666.wristchat.data.RichDoc.RenderBlock.Paragraph>().singleOrNull()
        assertNotNull("顶层中文+公式应合并为可读段落", cnPara)
        assertTrue("中文标签不能消失: ${cnPara!!.markdown}", cnPara.markdown.contains("动能"))
        assertTrue("公式部分应保留", cnPara.inlineFormulas.any { it.body.contains("\\frac{1}{2}mv^2") })
    }

    @Test fun `G3 滑动长公式未到两端时禁止穿透触发左右翻页`() {
        val g = io.github.xhr666.wristchat.ui.HorizontalScrollGate
        // 不可滚动内容:不拦截翻页
        assertEquals(0f, g.consumePostScroll(0, 0, downAtLeft = true, downAtRight = true, movedInside = false, availableX = 30f), 0.001f)
        assertEquals(0f, g.consumePostScroll(0, 0, downAtLeft = true, downAtRight = true, movedInside = false, availableX = -30f), 0.001f)

        // 手指落在中间:两个方向残余滚动与惯性全部吃掉,不允许翻页
        assertEquals(30f, g.consumePostScroll(0, 200, downAtLeft = false, downAtRight = false, movedInside = true, availableX = 30f), 0.001f)
        assertEquals(-30f, g.consumePostScroll(200, 200, downAtLeft = false, downAtRight = false, movedInside = true, availableX = -30f), 0.001f)
        assertEquals(500f, g.consumePostFling(0, 200, downAtLeft = false, downAtRight = false, movedInside = true, availableVx = 500f), 0.001f)
        assertEquals(-500f, g.consumePostFling(200, 200, downAtLeft = false, downAtRight = false, movedInside = true, availableVx = -500f), 0.001f)

        // 起手就在左端:向右拉(availableX > 0)放行翻页;向左拉到右端残余仍拦截
        assertEquals(0f, g.consumePostScroll(0, 200, downAtLeft = true, downAtRight = false, movedInside = false, availableX = 25f), 0.001f)
        assertEquals(0f, g.consumePostFling(0, 200, downAtLeft = true, downAtRight = false, movedInside = false, availableVx = 300f), 0.001f)
        assertEquals(-25f, g.consumePostScroll(200, 200, downAtLeft = true, downAtRight = false, movedInside = true, availableX = -25f), 0.001f)
        // 同一次手势先往里滑过再退回左端:仍拦截,防误触翻页
        assertEquals(20f, g.consumePostScroll(0, 200, downAtLeft = true, downAtRight = false, movedInside = true, availableX = 20f), 0.001f)

        // 起手就在右端:向左拉(availableX < 0)放行翻页;向右拉到左端残余仍拦截
        assertEquals(0f, g.consumePostScroll(200, 200, downAtLeft = false, downAtRight = true, movedInside = false, availableX = -25f), 0.001f)
        assertEquals(0f, g.consumePostFling(200, 200, downAtLeft = false, downAtRight = true, movedInside = false, availableVx = -300f), 0.001f)
        assertEquals(25f, g.consumePostScroll(0, 200, downAtLeft = false, downAtRight = true, movedInside = true, availableX = 25f), 0.001f)
    }

    @Test fun `S8 手机同步按字节读 UTF8 请求体，日志脱敏密钥与 PIN`() {
        val json = """{"customPrompt":"自定义提示词：你好世界","model":"deepseek-flash"}"""
        val bytes = json.toByteArray(Charsets.UTF_8)
        assertTrue("中文 UTF-8 字节数必须大于字符数", bytes.size > json.length)
        val rawReq = ("POST /api/save?pin=1234 HTTP/1.1\r\nContent-Length: ${bytes.size}\r\n\r\n").toByteArray(Charsets.ISO_8859_1) + bytes
        val parsed = io.github.xhr666.wristchat.data.SyncServer.readHttpRequest(java.io.ByteArrayInputStream(rawReq))
        assertNotNull(parsed)
        assertEquals("/api/save?pin=1234", parsed!!.first)
        assertEquals(json, parsed.second)

        val fakeKey = "sk-" + "1234567890"
        val masked = io.github.xhr666.wristchat.data.AppLog.sanitize(
            "GET /api/config?pin=4829&x=1 Authorization: Bearer secret_tok_99 key=$fakeKey")
        assertFalse("PIN 不能留在日志: $masked", masked.contains("4829"))
        assertFalse("Bearer token 不能留在日志: $masked", masked.contains("secret_tok_99"))
        assertFalse("API key 不能留在日志: $masked", masked.contains(fakeKey))
        assertTrue(masked.contains("pin=***"))
        assertTrue(masked.contains("Bearer ***"))
        assertTrue(masked.contains("sk-***"))
    }
}
