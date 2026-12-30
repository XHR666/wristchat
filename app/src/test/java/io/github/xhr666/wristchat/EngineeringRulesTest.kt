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

    @Test fun `L15 ASCII 与 Unicode 字符画及宽代码块拆成不换行横滑块`() {
        val asciiBox = """
            架构图：
            ```
            +------------+      +------------+
            |   Client   | ---> |   Server   |
            +------------+      +------------+
            ```
            结束
        """.trimIndent()
        val doc1 = io.github.xhr666.wristchat.data.RichDoc.parse(asciiBox)
        val blocks1 = io.github.xhr666.wristchat.data.RichDoc.layoutForWidth(doc1.nodes, 300) { 60 }
        val code1 = blocks1.filterIsInstance<io.github.xhr666.wristchat.data.RichDoc.RenderBlock.Code>().singleOrNull()
        assertNotNull("围栏 ASCII 框图必须提取为独立 Code 块", code1)
        assertTrue("应标记为字符画以禁用自动换行", code1!!.isAsciiArt)
        assertTrue(code1.content.contains("|   Client   | ---> |   Server   |"))

        val bareUnicode = "目录树：\n┌───────────────┐\n│ 模块 A ──▶ 模块 B │\n└───────────────┘\n说明文字"
        val doc2 = io.github.xhr666.wristchat.data.RichDoc.parse(bareUnicode)
        val blocks2 = io.github.xhr666.wristchat.data.RichDoc.layoutForWidth(doc2.nodes, 300) { 60 }
        val code2 = blocks2.filterIsInstance<io.github.xhr666.wristchat.data.RichDoc.RenderBlock.Code>().singleOrNull()
        assertNotNull("无围栏 Unicode 盒绘也必须提取为独立等宽横滑块", code2)
        assertTrue(code2!!.isAsciiArt)
        assertTrue(code2.content.contains("┌───────────────┐"))
        assertTrue(blocks2.filterIsInstance<io.github.xhr666.wristchat.data.RichDoc.RenderBlock.Paragraph>().any { it.markdown.contains("说明文字") })

        val wideCode = "```kotlin\nval veryLongLineForHorizontalScrollCheck = listOf(1, 2, 3, 4, 5, 6, 7, 8)\n```"
        val doc3 = io.github.xhr666.wristchat.data.RichDoc.parse(wideCode)
        val blocks3 = io.github.xhr666.wristchat.data.RichDoc.layoutForWidth(doc3.nodes, 300) { 60 }
        val code3 = blocks3.filterIsInstance<io.github.xhr666.wristchat.data.RichDoc.RenderBlock.Code>().singleOrNull()
        assertNotNull("宽代码块应提取为横向可滑动 Code 块", code3)
        assertEquals("kotlin", code3!!.lang)
    }

    @Test fun `G4 宽表格与长图拖动未到边缘时必须锁定外层翻页`() {
        val g = io.github.xhr666.wristchat.ui.HorizontalScrollGate
        // 不可滚动：绝不锁翻页
        assertFalse(g.shouldLockOnDown(0, 0))
        assertFalse(g.shouldLockOnDrag(0, 0, downAtLeft = true, downAtRight = true, dx = -20f))
        assertFalse(g.shouldLockOnDrag(0, 0, downAtLeft = true, downAtRight = true, dx = 20f))

        // 手指落在中间（0 < value < max）：按下即锁定翻页，两个方向都锁
        assertTrue(g.shouldLockOnDown(80, 240))
        assertTrue(g.shouldLockOnDrag(80, 240, downAtLeft = false, downAtRight = false, dx = -10f))
        assertTrue(g.shouldLockOnDrag(80, 240, downAtLeft = false, downAtRight = false, dx = 10f))

        // 手指落在最左端（value == 0）：按下先不锁；向左拖进内容时立即锁；向右拖出边缘时放行翻页
        assertFalse(g.shouldLockOnDown(0, 240))
        assertTrue(g.shouldLockOnDrag(0, 240, downAtLeft = true, downAtRight = false, dx = -10f))
        assertFalse(g.shouldLockOnDrag(0, 240, downAtLeft = true, downAtRight = false, dx = 10f))

        // 手指落在最右端（value == max）：按下先不锁；向右拖回内容时立即锁；向左拖出边缘时放行翻页
        assertFalse(g.shouldLockOnDown(240, 240))
        assertTrue(g.shouldLockOnDrag(240, 240, downAtLeft = false, downAtRight = true, dx = 10f))
        assertFalse(g.shouldLockOnDrag(240, 240, downAtLeft = false, downAtRight = true, dx = -10f))

        // preFling 保护：内部尚可惯性滑行时不截断子滑行；抵住边缘且已内部滑动过时吃掉横向惯性；起手在边缘向外放行
        assertEquals(0f, g.consumePreFling(80, 240, downAtLeft = false, downAtRight = false, movedInside = true, availableVx = -400f), 0.001f)
        assertEquals(400f, g.consumePreFling(0, 240, downAtLeft = false, downAtRight = false, movedInside = true, availableVx = 400f), 0.001f)
        assertEquals(-400f, g.consumePreFling(240, 240, downAtLeft = false, downAtRight = false, movedInside = true, availableVx = -400f), 0.001f)
        assertEquals(0f, g.consumePreFling(0, 240, downAtLeft = true, downAtRight = false, movedInside = false, availableVx = 400f), 0.001f)
    }

    @Test fun `L16 mhchem 化学平衡条件离子电荷与物理单位完整解析`() {
        val eq = io.github.xhr666.wristchat.data.MhChem.formatCe("Fe^2+ + 2OH- ->[\\Delta] Fe(OH)2 v")
        assertTrue("应保留离子电荷上标: $eq", eq.contains("^{2+}") && eq.contains("^{-}"))
        assertTrue("应保留箭头条件: $eq", eq.contains("\\Delta") && eq.contains("xrightarrow"))
        assertTrue("应保留括号下标与沉淀符号: $eq", eq.contains(")_{2}") && eq.contains("\\downarrow"))

        val rev = io.github.xhr666.wristchat.data.MhChem.formatCe("N2 + 3H2 <=> 2NH3")
        assertTrue("可逆箭头应转为 rightleftharpoons: $rev", rev.contains("\\rightleftharpoons"))
        assertTrue("反应物与产物下标正确: $rev", rev.contains("N_{2}") && rev.contains("H_{2}") && rev.contains("NH_{3}"))

        val pu = io.github.xhr666.wristchat.data.MhChem.formatPu("6.02e23 mol^-1")
        assertTrue("科学计数法应展开: $pu", pu.contains("10^{23}") && pu.contains("^{-1}"))

        val display = io.github.xhr666.wristchat.data.LatexBodies.forDisplay("焓变 \\pu{-285.8 kJ/mol}，反应 \\ce{SO4^2- + Ba^2+ -> BaSO4 v}")
        assertFalse("不应残留未展开的 \\pu 或 \\ce: $display", display.contains("\\pu{") || display.contains("\\ce{"))
        assertTrue(display.contains("SO_{4}^{2-}") && display.contains("\\downarrow"))
    }

    @Test fun `G5 升级后的 ChemFig TikZ 与 PGFPlots 解析覆盖芳香环箭头多曲线与柱状图`() {
        // 1. ChemFig 芳香环与相对角度/数字角度
        val benzene = io.github.xhr666.wristchat.data.ChemFig.parse("\\chemfig{**6(------)}")
        assertNotNull("芳香六元环应解析成功", benzene)
        assertEquals(6, benzene!!.atoms.size)
        assertTrue("应标记芳香环圆圈", benzene.rings.any { it.aromatic })

        val angled = io.github.xhr666.wristchat.data.ChemFig.parse("\\chemfig{A-[1]B-[::60]C}")
        assertNotNull("数字角度与相对角度应解析成功", angled)
        assertEquals(3, angled!!.atoms.size)
        assertEquals(2, angled.bonds.size)

        // 2. TikZ 箭头、虚线、命名坐标、圆弧与循环
        val tikz = io.github.xhr666.wristchat.data.TikzSketch.parse("""
            \begin{tikzpicture}
            \coordinate (A) at (0,0);
            \coordinate (B) at (3,0);
            \draw[->, dashed] (A) -- (B);
            \draw (0,0) ellipse (2 and 1);
            \foreach \i in {0,1,2} { \fill (\i, 1) circle (0.1); }
            \end{tikzpicture}
        """.trimIndent())
        assertNotNull(tikz)
        val arrowPoly = tikz!!.filterIsInstance<io.github.xhr666.wristchat.data.TikzSketch.Op.Poly>().firstOrNull { it.arrowEnd }
        assertNotNull("应解析箭头与命名坐标连线", arrowPoly)
        assertTrue("应保留虚线样式", arrowPoly!!.dashed)
        assertTrue("应解析椭圆", tikz.any { it is io.github.xhr666.wristchat.data.TikzSketch.Op.Ellipse })
        assertTrue("应展开 foreach 画出 3 个圆", tikz.count { it is io.github.xhr666.wristchat.data.TikzSketch.Op.Circle } >= 3)

        // 3. PGFPlots 多系列 + ybar 柱状图 + 隐式乘法 2x
        val multi = io.github.xhr666.wristchat.data.PgfPlot.chart("""
            \begin{axis}[title={对比}, ybar, grid=major, legend entries={实测, 理论}]
            \addplot coordinates {(1,2) (2,5) (3,4)};
            \addplot[domain=1:3] {2x + 1};
            \end{axis}
        """.trimIndent())
        assertNotNull(multi)
        assertEquals("对比", multi!!.title)
        assertTrue(multi.grid)
        assertEquals(2, multi.series.size)
        assertEquals(io.github.xhr666.wristchat.data.PgfPlot.PlotStyle.BAR, multi.series[0].style)
        assertEquals("实测", multi.series[0].legend)
        assertEquals("理论", multi.series[1].legend)
        assertEquals(3f, multi.series[1].points.first().second, 0.01f)
        assertEquals(7f, multi.series[1].points.last().second, 0.01f)
    }

    @Test fun `G6 原生解析 TikZ-cd CircuiTikZ 与 SVG 矢量图`() {
        // 1. TikZ-cd 交换图
        val cd = io.github.xhr666.wristchat.data.TikzCd.parse("""
            \begin{tikzcd}
            A \arrow[r, "f"] \arrow[d, "g"'] & B \arrow[d, "h"] \\
            C \arrow[r, "k", dashed] & D
            \end{tikzcd}
        """.trimIndent())
        assertNotNull("tikzcd 交换图应解析成功", cd)
        assertEquals(2, cd!!.rows)
        assertEquals(2, cd.cols)
        assertEquals(4, cd.arrows.size)
        assertTrue(cd.arrows.any { it.fromRow == 0 && it.fromCol == 0 && it.toRow == 0 && it.toCol == 1 && it.label == "f" })
        assertTrue(cd.arrows.any { it.label == "k" && it.dashed })

        // 2. CircuiTikZ 电路图
        val cir = io.github.xhr666.wristchat.data.CircuitDiagram.parse("""
            \begin{circuitikz}
            \draw (0,0) to[V, l=5V] (0,2) to[R, l=1k] (2,2) to[C, l=10uF] (2,0) -- (0,0);
            \draw (0,0) node[ground]{};
            \end{circuitikz}
        """.trimIndent())
        assertNotNull("circuitikz 电路应解析成功", cir)
        assertTrue(cir!!.elements.any { it.kind == io.github.xhr666.wristchat.data.CircuitDiagram.Kind.V_SOURCE && it.label == "5V" })
        assertTrue(cir.elements.any { it.kind == io.github.xhr666.wristchat.data.CircuitDiagram.Kind.RESISTOR && it.label == "1k" })
        assertTrue(cir.elements.any { it.kind == io.github.xhr666.wristchat.data.CircuitDiagram.Kind.CAPACITOR && it.label == "10uF" })
        assertTrue(cir.grounds.isNotEmpty())

        // 3. SVG 矢量解析
        val svg = io.github.xhr666.wristchat.data.SvgGraph.parse("""
            <svg viewBox="0 0 120 80">
              <rect x="10" y="10" width="40" height="20" fill="#3D8BFD" stroke="#ffffff" />
              <circle cx="80" cy="40" r="15" stroke="red" />
              <path d="M 10 60 L 110 60" stroke="currentColor" />
              <text x="60" y="75">测试</text>
            </svg>
        """.trimIndent())
        assertNotNull("SVG 应解析成功", svg)
        assertEquals(120f, svg!!.width, 0.01f)
        assertEquals(80f, svg.height, 0.01f)
        assertEquals(4, svg.shapes.size)
        assertTrue(svg.shapes.any { it is io.github.xhr666.wristchat.data.SvgGraph.Shape.PathShape && it.d.contains("M 10 60") })
        assertTrue(svg.shapes.any { it is io.github.xhr666.wristchat.data.SvgGraph.Shape.TextShape && it.text == "测试" })

        // RichDoc 路由检测
        val doc = io.github.xhr666.wristchat.data.RichDoc.parse("图表如下：\n```svg\n<svg viewBox=\"0 0 40 40\"><circle cx=\"20\" cy=\"20\" r=\"10\"/></svg>\n```")
        assertTrue(doc.nodes.any { it is io.github.xhr666.wristchat.data.RichDoc.Node.Diagram && it.kind == io.github.xhr666.wristchat.data.RichDoc.DiagramKind.SVG })
    }

    @Test fun `G7 原生解析 Mermaid Graphviz DOT 与 Python 静态绘图预览`() {
        // 1. Mermaid 流程图
        val flow = io.github.xhr666.wristchat.data.GraphDiagram.parseMermaid("""
            flowchart LR
            A[输入] --> B{判断}
            B -->|是| C((完成))
            B -->|否| D[重试]
        """.trimIndent())
        assertTrue(flow is io.github.xhr666.wristchat.data.GraphDiagram.Result.Flow)
        val fg = flow as io.github.xhr666.wristchat.data.GraphDiagram.Result.Flow
        assertEquals(4, fg.nodes.size)
        assertEquals(3, fg.edges.size)
        assertTrue(fg.edges.any { it.label == "是" })

        // 2. Mermaid 时序图与饼图
        val seq = io.github.xhr666.wristchat.data.GraphDiagram.parseMermaid("""
            sequenceDiagram
            participant U as 用户
            participant S as 服务
            U->>S: 请求
            S-->>U: 响应
        """.trimIndent())
        assertTrue(seq is io.github.xhr666.wristchat.data.GraphDiagram.Result.Sequence)
        val sq = seq as io.github.xhr666.wristchat.data.GraphDiagram.Result.Sequence
        assertEquals(listOf("用户", "服务"), sq.participants.map { it.label })
        assertEquals(2, sq.messages.size)

        val pie = io.github.xhr666.wristchat.data.GraphDiagram.parseMermaid("""
            pie title 占比
            "CPU" : 40
            "内存" : 60
        """.trimIndent())
        assertTrue(pie is io.github.xhr666.wristchat.data.GraphDiagram.Result.Pie)
        assertEquals(2, (pie as io.github.xhr666.wristchat.data.GraphDiagram.Result.Pie).slices.size)

        // 3. Graphviz DOT
        val dot = io.github.xhr666.wristchat.data.GraphDiagram.parseDot("""
            digraph G {
              rankdir=LR;
              start [label="开始", shape=box];
              end [label="结束", shape=circle];
              start -> mid -> end [label="流转"];
            }
        """.trimIndent())
        assertTrue(dot is io.github.xhr666.wristchat.data.GraphDiagram.Result.Flow)
        val dg = dot as io.github.xhr666.wristchat.data.GraphDiagram.Result.Flow
        assertEquals(3, dg.nodes.size)
        assertEquals(2, dg.edges.size)

        // 4. Python matplotlib 静态绘图预览 & 非绘图脚本返回 null
        val pyPlot = io.github.xhr666.wristchat.data.PythonPlot.parse("""
            import matplotlib.pyplot as plt
            import numpy as np
            x = np.linspace(0, 4, 5)
            y = x**2 + 1
            plt.plot(x, y, label='二次')
            plt.title('抛物线')
            plt.xlabel('x')
            plt.ylabel('y')
        """.trimIndent())
        assertNotNull("常见 matplotlib 绘图脚本应能提取预览", pyPlot)
        val pyChart = pyPlot as io.github.xhr666.wristchat.data.PythonPlot.Preview.Chart
        assertEquals("抛物线", pyChart.chart.title)
        assertEquals(5, pyChart.chart.series.first().points.size)
        assertEquals(17f, pyChart.chart.series.first().points.last().second, 0.01f)

        assertNull("普通无绘图 Python 代码必须返回 null", io.github.xhr666.wristchat.data.PythonPlot.parse("def add(a, b):\n    return a + b"))

        // RichDoc 对可预览 Python 代码块同时产出 Diagram 预览与原始可横滑 Code 块
        val pyMsg = "```python\nimport matplotlib.pyplot as plt\nplt.bar(['A', 'B'], [3, 7])\n```"
        val pyDoc = io.github.xhr666.wristchat.data.RichDoc.parse(pyMsg)
        assertTrue("可预览 Python 应产出 Diagram 节点", pyDoc.nodes.any { it is io.github.xhr666.wristchat.data.RichDoc.Node.Diagram && it.kind == io.github.xhr666.wristchat.data.RichDoc.DiagramKind.PYTHON_PLOT })
        assertTrue("可预览 Python 同时保留原始 Code 节点", pyDoc.nodes.any { it is io.github.xhr666.wristchat.data.RichDoc.Node.Code && it.lang == "python" })
    }

    @Test fun `R3 圆屏顶栏底栏与全圆弹窗几何绝不切边`() {
        val ri = io.github.xhr666.wristchat.ui.common.RoundInsets
        val d = 233f
        // 1. 顶栏按更靠圆边的上沿算内缩，必须严格大于仅按中心线算的旧值（避免子页标题与返回键被圆边裁切）
        val headerSub = ri.headerInset(d, topPad = 18f, headerHeight = 36f)
        val centerOnly = ri.chordInset(d, d, 18f + 18f)
        assertTrue("子页顶栏内缩必须覆盖上沿圆弧: headerSub=$headerSub centerOnly=$centerOnly", headerSub > centerOnly + 5f)
        assertTrue("顶栏内缩后必须保留足够标题宽度", d - 2f * headerSub >= 120f)

        // 2. 底栏（如聊天输入条）按底边圆弧内缩，远大于旧版写死的 46dp
        val bottomBar = ri.bottomBarInset(d, bottomMargin = 12f, barHeight = 40f)
        assertTrue("底栏内缩应覆盖下沿圆弧: $bottomBar", bottomBar > 52f)
        assertTrue("底栏必须保留可读宽度: ${d - 2f * bottomBar}", d - 2f * bottomBar >= 90f)

        // 3. 全圆弹窗布局：顶部标题与底部按钮按上下圆弧内缩，中间正文区最宽且左右均在圆内
        val dlg = ri.roundDialogLayout(d)
        assertTrue("弹窗标题内缩应大于正文内缩: ${dlg.titleInset} vs ${dlg.bodyInset}", dlg.titleInset > dlg.bodyInset)
        assertTrue("弹窗底部按钮内缩应大于正文内缩: ${dlg.actionInset} vs ${dlg.bodyInset}", dlg.actionInset > dlg.bodyInset)
        assertTrue("弹窗正文宽度应充分利用圆屏中段: ${d - 2f * dlg.bodyInset}", d - 2f * dlg.bodyInset >= 170f)
    }

    @Test fun `C6 长会话窗口分页摘要快读时钟对齐与技能导入不覆盖旧文件`() {
        // 1. 长会话窗口分页：200 条消息首次只渲染最新 30 条，向上滑逐步扩容且不越界
        val all = (1..200).map { it }
        val first = io.github.xhr666.wristchat.data.MessageWindow.sliceLatestReversed(all, 30)
        assertEquals(30, first.size)
        assertEquals(200, first.first())
        assertEquals(171, first.last())
        assertEquals(170, io.github.xhr666.wristchat.data.MessageWindow.hiddenCount(200, 30))
        assertEquals(60, io.github.xhr666.wristchat.data.MessageWindow.expand(30, 200))
        assertEquals(200, io.github.xhr666.wristchat.data.MessageWindow.expand(190, 200))

        // 2. 会话摘要快读：带 msgCount 头的会话无需反序列化海量 messages 数组即可提取摘要
        val fastJson = """{"id":"s1","title":"长对话\"测试\"","updatedAt":1700000000000,"totalCost":0.125,"msgCount":180,"messages":"[CORRUPT_IF_PARSED]"}"""
        val brief = io.github.xhr666.wristchat.data.SessionStore.parseBriefHeaderFast(fastJson)
        assertNotNull("含 msgCount 头的会话必须走快速摘要路径", brief)
        assertEquals("s1", brief!!.id)
        assertEquals("长对话\"测试\"", brief.title)
        assertEquals(180, brief.msgCount)
        assertEquals(0.125, brief.totalCost, 0.0001)
        // 旧版无 msgCount 头返回 null，交给完整解析兜底
        assertNull(io.github.xhr666.wristchat.data.SessionStore.parseBriefHeaderFast("""{"id":"old","title":"旧","updatedAt":1,"messages":"[]"}"""))

        // 3. 分钟对齐延时计算（零空闲秒级唤醒）
        assertEquals(60_000L, io.github.xhr666.wristchat.ui.ClockTicker.msUntilNextMinute(0L))
        assertEquals(15_000L, io.github.xhr666.wristchat.ui.ClockTicker.msUntilNextMinute(45_000L))
        assertEquals(1L, io.github.xhr666.wristchat.ui.ClockTicker.msUntilNextMinute(59_999L))

        // 4. 技能同名导入必须生成新文件名而不覆盖/重命名旧文件
        assertEquals("helper.md", io.github.xhr666.wristchat.data.SkillStore.nextAvailableName(emptySet(), "helper.md"))
        assertEquals("helper_1.md", io.github.xhr666.wristchat.data.SkillStore.nextAvailableName(setOf("helper.md"), "helper.md"))
        assertEquals("helper_2.md", io.github.xhr666.wristchat.data.SkillStore.nextAvailableName(setOf("helper.md", "helper_1.md"), "helper.md"))
    }

    @Test fun `U1 检查更新单飞门控防重复弹窗且下载中禁止重入`() {
        val gate = io.github.xhr666.wristchat.data.UpdateFlowGate()
        // 首次点击检查更新获批，弹窗弹出前再次点击必须被拒绝
        val t1 = gate.tryStartCheck()
        assertTrue("首次检查应允许启动", t1 > 0L)
        assertTrue(gate.isBusy())
        assertEquals(-1L, gate.tryStartCheck())
        assertEquals(-1L, gate.tryStartCheck())

        // 过期令牌不能覆盖当前状态
        assertFalse(gate.canShowResult(t1 - 1))
        assertTrue(gate.canShowResult(t1))

        // 进入弹窗确认阶段：弹窗未关闭前再次点击检查更新仍被拒绝
        gate.enterPrompt(t1)
        assertEquals(-1L, gate.tryStartCheck())

        // 点击下载进入下载态：不能重复启动第二次下载，也不能再触发检查更新
        assertTrue(gate.tryStartDownload())
        assertFalse("下载中禁止重入第二次下载", gate.tryStartDownload())
        assertEquals(-1L, gate.tryStartCheck())

        // 下载结束或取消复位后，才能再次发起检查
        gate.finish()
        assertFalse(gate.isBusy())
        val t2 = gate.tryStartCheck()
        assertTrue("复位后应允许重新检查", t2 > t1)
    }

    @Test fun `U2 应用内更新支持多候选地址重定向断点续传与精确错误归因`() {
        val u = io.github.xhr666.wristchat.data.UpdateTransfer
        // 1. 候选地址包含浏览器下载直链与 GitHub API 资产回退地址，去重且过滤空白
        val cands = u.candidateUrls(
            browserUrl = "https://github.com/XHR666/wristchat/releases/download/v0.8.31-rc1/app.apk",
            apiUrl = "https://api.github.com/repos/XHR666/wristchat/releases/assets/941171477",
        )
        assertEquals(2, cands.size)
        assertTrue(u.isGitHubApiUrl(cands[1]))
        assertFalse(u.isGitHubApiUrl(cands[0]))

        // 2. 重定向状态码识别（含 307/308）与相对 Location 解析
        assertTrue(u.isRedirect(302))
        assertTrue(u.isRedirect(307))
        assertTrue(u.isRedirect(308))
        assertFalse(u.isRedirect(200))
        assertEquals(
            "https://release-assets.githubusercontent.com/pkg.apk",
            u.resolveRedirect("https://github.com/a/b", "https://release-assets.githubusercontent.com/pkg.apk"),
        )
        assertEquals(
            "https://github.com/new/path.apk",
            u.resolveRedirect("https://github.com/a/b", "/new/path.apk"),
        )

        // 3. 断点续传与 HTTP 200 进度计算：206 续传累加已有字节，200 整包从 0 算起
        assertEquals(1024L, u.resumeOffset(existingBytes = 1024L, expectedSize = 4096L, allowResume = true))
        assertEquals(0L, u.resumeOffset(existingBytes = 4096L, expectedSize = 4096L, allowResume = true))
        assertEquals(1024L to 4096L, u.initialProgress(code = 206, existingBytes = 1024L, contentLength = 3072L))
        assertEquals(0L to 4096L, u.initialProgress(code = 200, existingBytes = 1024L, contentLength = 4096L))

        // 4. 完整文件判定（含 expectedSize，避免无 sha256 时误装残包）
        assertFalse(u.isCompleteFile(actualSize = 1024L, expectedSize = 4096L))
        assertTrue(u.isCompleteFile(actualSize = 4096L, expectedSize = 4096L))

        // 5. 错误信息可读归因，不再吞成无信息的“失败”
        assertTrue(u.describeHttpError(403).contains("403"))
        assertTrue(u.describeException(java.net.SocketTimeoutException("timeout")).contains("超时"))
        assertTrue(u.describeException(javax.net.ssl.SSLHandshakeException("handshake")).contains("SSL"))
        assertTrue(u.describeException(java.net.UnknownHostException("host")).contains("域名"))
    }

    @Test fun `U3 运行日志必须倒序展示最新行且不截断尾部新日志`() {
        // 1. 无 === 分隔符的运行日志（app.log）：200 行时必须从最新第 200 行排在最前，不能只截最旧 60 行
        val runLog = (1..200).joinToString("\n") { i -> "12:30:${"%02d".format(i % 60)} [upd] event-$i" }
        val runEntries = io.github.xhr666.wristchat.ui.screens.LogFormat.splitEntries(runLog)
        assertTrue("运行日志应拆分多条展示", runEntries.size >= 100)
        assertTrue("最新一条 event-200 必须排在第一条: ${runEntries.first()}", runEntries.first().first().contains("event-200"))
        assertFalse("最旧的 event-1 不应顶在最前面", runEntries.first().first().contains("event-1\n"))

        // 2. 含 === 分隔符的崩溃/ANR 日志：保持按条切分，最新一条排最前
        val crashLog = "=== 2026-12-25 10:00 ===\nerr-old\n=== 2026-12-26 12:30 ===\nerr-new"
        val crashEntries = io.github.xhr666.wristchat.ui.screens.LogFormat.splitEntries(crashLog)
        assertEquals(2, crashEntries.size)
        assertTrue(crashEntries[0][0].contains("2026-12-26"))
        assertEquals("err-new", crashEntries[0][1])
    }

    @Test fun `U4 非 DeepSeek 服务商请求不携带专属字段且路径与模型自动规范化`() {
        // 1. 路径缺少前导斜杠时自动补齐
        assertEquals("/chat/completions", io.github.xhr666.wristchat.data.Providers.normalizePath("chat/completions"))
        assertEquals("/v1/chat/completions", io.github.xhr666.wristchat.data.Providers.normalizePath(" /v1/chat/completions "))
        assertEquals("", io.github.xhr666.wristchat.data.Providers.normalizePath("   "))

        // 2. 切换服务商时，旧模型不在新服务商列表内必须切到新服务商默认模型
        val qwen = io.github.xhr666.wristchat.data.Providers.byId(io.github.xhr666.wristchat.data.Providers.QWEN)
        assertEquals("qwen-max", io.github.xhr666.wristchat.data.Providers.pickModelForProvider("deepseek-flash", qwen))
        assertEquals("qwen-turbo", io.github.xhr666.wristchat.data.Providers.pickModelForProvider("qwen-turbo", qwen))
        val custom = io.github.xhr666.wristchat.data.Providers.byId(io.github.xhr666.wristchat.data.Providers.CUSTOM)
        assertEquals("my-local-model", io.github.xhr666.wristchat.data.Providers.pickModelForProvider("my-local-model", custom))

        // 3. 只有 DeepSeek 服务商发送 thinking/reasoning_effort 字段，其它 OpenAI 兼容服务商不发送
        assertTrue(io.github.xhr666.wristchat.data.Providers.supportsDeepSeekThinking(io.github.xhr666.wristchat.data.Providers.DEEPSEEK))
        assertFalse(io.github.xhr666.wristchat.data.Providers.supportsDeepSeekThinking(io.github.xhr666.wristchat.data.Providers.QWEN))
        assertFalse(io.github.xhr666.wristchat.data.Providers.supportsDeepSeekThinking(io.github.xhr666.wristchat.data.Providers.CUSTOM))

        // 4. 缩放档位浮点容差匹配（避免 1.0500001f 匹配失败高亮 0.90）
        val opts = (0 until 9).map { 0.9f + it * 0.05f }
        assertEquals(3, io.github.xhr666.wristchat.ui.screens.ScaleOptionMatch.nearestIndex(opts, 1.05f))
        assertEquals(2, io.github.xhr666.wristchat.ui.screens.ScaleOptionMatch.nearestIndex(opts, 1.00f))
    }

    @Test fun `S9 局域网同步优先选择 WiFi 局域网 IP 且不被浏览器并发预连接阻塞`() {
        // 1. 网卡优先级：必须跳过 eSIM/VPN/链路本地地址，优先选中 wlan0 局域网私有 IP
        val ranked = io.github.xhr666.wristchat.data.SyncNetwork.rankCandidates(
            listOf(
                io.github.xhr666.wristchat.data.SyncNetwork.NetCandidate("rmnet_data0", "10.12.34.56", isLinkLocal = false),
                io.github.xhr666.wristchat.data.SyncNetwork.NetCandidate("tun0", "10.8.0.2", isLinkLocal = false),
                io.github.xhr666.wristchat.data.SyncNetwork.NetCandidate("wlan0", "169.254.10.2", isLinkLocal = true),
                io.github.xhr666.wristchat.data.SyncNetwork.NetCandidate("bt-pan", "192.168.44.5", isLinkLocal = false),
                io.github.xhr666.wristchat.data.SyncNetwork.NetCandidate("wlan0", "192.168.1.23", isLinkLocal = false),
            )
        )
        assertTrue("应过滤链路本地 169.254 地址", ranked.none { it.ip.startsWith("169.254.") })
        assertTrue("应直接剔除不可从局域网访问的蜂窝网卡", ranked.none { it.iface.startsWith("rmnet") })
        assertEquals("首选地址必须是 wlan0 局域网 IP", "192.168.1.23", ranked.first().ip)
        assertEquals("wlan0", ranked.first().iface)
        val cellOnly = io.github.xhr666.wristchat.data.SyncNetwork.rankCandidates(
            listOf(
                io.github.xhr666.wristchat.data.SyncNetwork.NetCandidate("rmnet_data0", "10.12.34.56"),
                io.github.xhr666.wristchat.data.SyncNetwork.NetCandidate("ccmni0", "10.20.30.40"),
                io.github.xhr666.wristchat.data.SyncNetwork.NetCandidate("clat4", "192.0.0.4"),
                io.github.xhr666.wristchat.data.SyncNetwork.NetCandidate("dummy0", "192.168.99.1"),
            )
        )
        assertTrue("仅存在蜂窝/虚拟网卡时不能生成必超时二维码", cellOnly.isEmpty())

        // 2. 真实并发 Socket 测试：同时挂起 3 条空闲预连接（旧 2 线程池会直接死锁超时），第 4 条 HTTP 请求仍须立即响应
        val srv = io.github.xhr666.wristchat.data.SyncServer(
            pin = "4321",
            readConfig = { """{"model":"deepseek-flash"}""" },
            applyConfig = { "已保存" },
        )
        assertTrue("SyncServer 启动应成功", srv.start())
        val idleSockets = mutableListOf<java.net.Socket>()
        try {
            repeat(3) {
                idleSockets += java.net.Socket("127.0.0.1", srv.port)
            }
            java.net.Socket("127.0.0.1", srv.port).use { reqSock ->
                reqSock.soTimeout = 3000
                reqSock.getOutputStream().write("GET /api/config?pin=4321 HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n".toByteArray())
                reqSock.getOutputStream().flush()
                val resp = reqSock.getInputStream().readBytes().toString(Charsets.UTF_8)
                assertTrue("有 3 条空闲预连接时 API 仍须及时返回 200: $resp", resp.startsWith("HTTP/1.1 200 OK"))
                assertTrue("响应体应含配置 JSON: $resp", resp.contains("deepseek-flash"))
            }
            java.net.Socket("127.0.0.1", srv.port).use { favSock ->
                favSock.soTimeout = 3000
                favSock.getOutputStream().write("GET /favicon.ico HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n".toByteArray())
                favSock.getOutputStream().flush()
                val resp = favSock.getInputStream().readBytes().toString(Charsets.UTF_8)
                assertTrue("favicon 应直接返回 204: $resp", resp.startsWith("HTTP/1.1 204"))
            }
            java.net.Socket("127.0.0.1", srv.port).use { headSock ->
                headSock.soTimeout = 3000
                headSock.getOutputStream().write("HEAD / HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n".toByteArray())
                headSock.getOutputStream().flush()
                val resp = headSock.getInputStream().readBytes().toString(Charsets.UTF_8)
                assertTrue("HEAD 请求应返回 200 且仅含响应头: $resp", resp.startsWith("HTTP/1.1 200 OK") && resp.endsWith("\r\n\r\n"))
            }
        } finally {
            idleSockets.forEach { runCatching { it.close() } }
            srv.stop()
        }
    }

    @Test fun `S10 相册无权限首次打开必须提示去授权，快捷输入支持删除`() {
        assertTrue(
            "未授权且无本地图片时必须展示授权引导",
            io.github.xhr666.wristchat.ui.screens.GalleryPerm.shouldShowPrompt(granted = false, itemCount = 0),
        )
        assertFalse(
            "已授权时不应展示授权引导",
            io.github.xhr666.wristchat.ui.screens.GalleryPerm.shouldShowPrompt(granted = true, itemCount = 0),
        )
        assertTrue(
            "未授权但应用目录已有图时应允许补充授权系统相册",
            io.github.xhr666.wristchat.ui.screens.GalleryPerm.shouldShowBanner(granted = false, itemCount = 2),
        )
        assertEquals(
            listOf("第一条", "第三条"),
            io.github.xhr666.wristchat.ui.screens.QuickInputOps.removeAt(listOf("第一条", "第二条", "第三条"), 1),
        )
        assertEquals(
            listOf("唯一"),
            io.github.xhr666.wristchat.ui.screens.QuickInputOps.removeAt(listOf("唯一"), 5),
        )
    }

    @Test fun `S11 余额刷新单飞防重入与并发保护`() {
        val gate = io.github.xhr666.wristchat.ui.balance.RefreshGate()
        assertTrue(gate.tryEnter())
        assertFalse("刷新进行中禁止并发重入", gate.tryEnter())
        gate.exit()
        assertTrue("结束后允许再次刷新", gate.tryEnter())
        gate.exit()
    }

    @Test fun `D1 TikZ 正确解析相对坐标、scope 平移、多段平滑曲线与嵌套花括号标签`() {
        // 1. 绝对坐标后接 ++ 相对坐标、scope 平移、圆形节点与化学下标标签（原电池示意图场景）
        val cellSrc = """
            \begin{tikzpicture}
              \draw (0,0) rectangle ++(2,3);
              \node[below] at (1,0) {ZnSO_4(aq)};
              \begin{scope}[shift={(5,0)}]
                \draw (0,0) rectangle ++(2,3);
                \node[below] at (1,0) {CuSO_4(aq)};
              \end{scope}
              \draw (1,2) -- ++(0,2) -| (3.5,4);
              \node[draw, circle] (V) at (3.5,4) {V};
            \end{tikzpicture}
        """.trimIndent()
        val cellOps = io.github.xhr666.wristchat.data.TikzSketch.parse(cellSrc)
        assertNotNull(cellOps)
        val polys = cellOps!!.filterIsInstance<io.github.xhr666.wristchat.data.TikzSketch.Op.Poly>()
        assertTrue("scope 平移后的右烧杯应位于 x∈[5,7]: $polys", polys.any { p -> p.pts.any { it.first >= 6.9f } })
        assertTrue("绝对坐标后 ++(0,2) 与 -| 应保持 x=1 上升到 y=4 拐角: $polys",
            polys.any { p -> p.pts.any { kotlin.math.abs(it.first - 1f) < 0.05f && kotlin.math.abs(it.second - 4f) < 0.05f } })
        assertTrue("\\node[draw, circle] 应绘制圆框", cellOps.any { it is io.github.xhr666.wristchat.data.TikzSketch.Op.Circle })
        val cellLabels = cellOps.filterIsInstance<io.github.xhr666.wristchat.data.TikzSketch.Op.Label>()
        assertTrue("化学式下标应渲染为 ZnSO₄(aq): ${cellLabels.map { it.text }}", cellLabels.any { it.text.contains("ZnSO₄(aq)") })

        // 2. 反应能量多段曲线、嵌套花括号标签 {$E_{a1}$} 与 inline node 锚点（能量图场景）
        val energySrc = """
            \begin{tikzpicture}
              \draw[->] (0,0) -- (8,0) node[below] {反应坐标};
              \draw[->] (0,0) -- (0,5) node[left, rotate=90] {能量};
              \draw (0.5,1) to[out=0,in=180] (2,4) to[out=0,in=180] (4,2) to[out=0,in=180] (6,3) to[out=0,in=180] (7.5,0.5);
              \draw[<->, dashed] (2,1) -- node[midway, left] {${'$'}E_{a1}${'$'}} (2,4);
            \end{tikzpicture}
        """.trimIndent()
        val energyOps = io.github.xhr666.wristchat.data.TikzSketch.parse(energySrc)
        assertNotNull(energyOps)
        val cubics = energyOps!!.filterIsInstance<io.github.xhr666.wristchat.data.TikzSketch.Op.Cubic>()
        assertTrue("多段 to[out,in] 应生成 4 段平滑贝塞尔曲线，而非单段直线: count=${cubics.size}", cubics.size >= 4)
        val eaLabel = energyOps.filterIsInstance<io.github.xhr666.wristchat.data.TikzSketch.Op.Label>()
            .firstOrNull { it.text == "Eₐ₁" }
        assertNotNull("嵌套花括号标签 {\$E_{a1}\$} 应保留 E 并渲染为 Eₐ₁: ${energyOps.filterIsInstance<io.github.xhr666.wristchat.data.TikzSketch.Op.Label>()}", eaLabel)
        assertEquals("midway 标签纵坐标应在线段中点 2.5", 2.5f, eaLabel!!.at.second, 0.05f)
    }

    @Test fun `D2 tikz-cd 经 forDisplay 保留箭头与换行间距且清除排版间距命令`() {
        val raw = """
            \begin{tikzcd}
            \ce{C(s) + O2(g)} \arrow[rr, "\Delta H_1"] \arrow[dr, "\Delta H_2"'] & & \ce{CO2(g)} \\[2em]
            & \ce{CO(g) + \frac{1}{2}O2(g)} \arrow[ur, "\Delta H_3"'] &
            \end{tikzcd}
            \vspace{1em}
        """.trimIndent()
        val displayed = io.github.xhr666.wristchat.data.LatexBodies.forDisplay(raw)
        assertFalse("排版命令 \\vspace{1em} 不应残留在正文中: $displayed", displayed.contains("\\vspace"))
        assertTrue("换行间距 \\\\[2em] 必须保持双反斜杠不被误折: $displayed", displayed.contains("\\\\[2em]"))
        val cd = io.github.xhr666.wristchat.data.TikzCd.parse(displayed)
        assertNotNull("forDisplay 后的 tikzcd 必须仍可解析: $displayed", cd)
        assertEquals("应保留 2 行结构", 2, cd!!.rows)
        assertEquals("3 条 \\arrow 不得被 schemes() 误删", 3, cd.arrows.size)
        assertTrue("单元格不能残留 2em]: ${cd.cells}", cd.cells.none { it.text.contains("2em]") })
        assertTrue("第二行应正确保留 CO(g) 与 O₂(g): ${cd.cells}", cd.cells.any { it.row == 1 && it.text.contains("CO(g)") && it.text.contains("O₂(g)") })

        // 也支持 from=r-c, to=r-c 语法
        val fromTo = io.github.xhr666.wristchat.data.TikzCd.parse("""
            \begin{tikzcd}
            A & B \\
            C & D
            \arrow["f", from=1-1, to=2-2]
            \end{tikzcd}
        """.trimIndent())
        assertNotNull(fromTo)
        assertEquals(1, fromTo!!.arrows.size)
        assertEquals(0, fromTo.arrows[0].fromRow)
        assertEquals(1, fromTo.arrows[0].toRow)
        assertEquals(1, fromTo.arrows[0].toCol)
    }

    @Test fun `D3 滚动条跨短长消息交界处保持单调连续不抖动`() {
        // 模拟倒序聊天列表：第 0 条短用户消息(60px)、第 1 条超长 AI 消息(2000px)、第 2 条短消息(100px)
        val known = mapOf(0 to 60, 1 to 2000, 2 to 100)
        val total = 3
        val viewport = 400
        val spacing = 8
        val beforePad = 136
        val afterPad = 16
        val probes = listOf(
            0 to 0,
            0 to 30,
            0 to 59,
            1 to 0,
            1 to 30,
            1 to 600,
            1 to 1400,
        )
        val starts = probes.map { (idx, off) ->
            val arc = RimScroll.fromKnownSizes(
                firstIndex = idx,
                firstOffset = off,
                total = total,
                viewport = viewport,
                spacing = spacing,
                beforePad = beforePad,
                afterPad = afterPad,
                knownSizes = known,
                fromEnd = true,
            )
            assertNotNull("超屏列表必须画出滚动条", arc)
            arc!!.first
        }
        // 1. 严格单调向上（不允许原地停滞或反向回跳）
        for (i in 1 until starts.size) {
            val delta = starts[i - 1] - starts[i]
            assertTrue("倒序向上滚动每一步都必须严格推进: starts=$starts delta[$i]=$delta", delta > 0.05f)
        }
        // 2. 跨短/长消息交界 (0,59) -> (1,0) 平滑过渡无跳变
        val boundaryJump = starts[2] - starts[3]
        assertTrue("消息交界跳变过大: $boundaryJump° (starts=$starts)", boundaryJump in 0.05f..0.6f)
        // 3. 在 2000px 长消息内部滚动必须持续推进滑块覆盖大半轨道
        assertTrue("长消息内部滚动应持续推进滑块: ${starts[3]} -> ${starts[6]}", starts[3] - starts[6] > 12f)
    }

    @Test fun `D4 支持 PGFPlots 3D 曲面、Mermaid 甘特图类图与 SVG defs 过滤`() {
        // 1. PGFPlots 3D 双阱势能面
        val surfSrc = """
            \begin{tikzpicture}
            \begin{axis}[view={55}{30}, xlabel=${'$'}x${'$'}, ylabel=${'$'}y${'$'}, zlabel=${'$'}V${'$'}]
            \addplot3[surf, domain=-2:2, y domain=-2:2, samples=11] {(x^2 - 1)^2 + y^2};
            \end{axis}
            \end{tikzpicture}
        """.trimIndent()
        val surf = io.github.xhr666.wristchat.data.PgfPlot.surface3D(surfSrc)
        assertNotNull("应解析 \\addplot3 双阱势能面", surf)
        assertEquals(55f, surf!!.azDeg, 0.1f)
        assertEquals(30f, surf.elDeg, 0.1f)
        assertEquals(11, surf.gridZ.size)
        assertEquals(11, surf.gridZ[0].size)
        // 中心 (0,0) 势垒为 1.0，势阱 (±1,0) 为 0.0
        assertTrue("中心势垒应高于势阱", surf.gridZ[5][5] > 0.8f)

        // 2. Mermaid 甘特图
        val gantt = io.github.xhr666.wristchat.data.GraphDiagram.parseMermaid("""
            gantt
                title 实验进度
                dateFormat YYYY-MM-DD
                section 制备
                样品前处理 :a1, 2024-01-01, 3d
                溶液配制 :after a1, 2d
        """.trimIndent())
        assertTrue("应解析 Mermaid 甘特图: $gantt", gantt is io.github.xhr666.wristchat.data.GraphDiagram.Result.Gantt)
        val g = gantt as io.github.xhr666.wristchat.data.GraphDiagram.Result.Gantt
        assertEquals("实验进度", g.title)
        assertEquals(2, g.tasks.size)
        assertTrue("依赖任务开始时间应不早于前置任务结束时间", g.tasks[1].startDay >= g.tasks[0].endDay)

        // 3. Mermaid 类图
        val cls = io.github.xhr666.wristchat.data.GraphDiagram.parseMermaid("""
            classDiagram
                class Reaction {
                    +str name
                    +float ΔH
                    +rate(T)
                }
                class CatalyzedReaction {
                    +str catalyst
                }
                Reaction <|-- CatalyzedReaction
        """.trimIndent())
        assertTrue("应解析 Mermaid 类图: $cls", cls is io.github.xhr666.wristchat.data.GraphDiagram.Result.ClassGraph)
        val cg = cls as io.github.xhr666.wristchat.data.GraphDiagram.Result.ClassGraph
        assertEquals(2, cg.classes.size)
        assertEquals(1, cg.relations.size)
        assertTrue("Reaction 类应包含字段与方法", cg.classes[0].fields.size >= 2 && cg.classes[0].methods.size >= 1)

        // 4. SVG 跳过 <defs> 内部不可见模板图形
        val svg = io.github.xhr666.wristchat.data.SvgGraph.parse("""
            <svg viewBox="0 0 200 100">
              <defs><marker id="arr"><path d="M0 0 L10 5 L0 10 z"/></marker></defs>
              <line x1="10" y1="50" x2="180" y2="50" stroke="#fff"/>
            </svg>
        """.trimIndent())
        assertNotNull(svg)
        assertEquals("defs 内 marker 路径不应被当作正文图形直接绘制", 1, svg!!.shapes.size)
    }

    @Test fun `D5 手机同步网页支持独立快捷输入与文件上传并放宽导入载荷上限`() {
        val srv = io.github.xhr666.wristchat.data.SyncServer(
            pin = "5678",
            readConfig = { """{"model":"deepseek-flash","quickInputs":["条目一","条目二"],"skills":[]}""" },
            applyConfig = { "已保存" },
        )
        assertTrue(srv.start())
        try {
            java.net.Socket("127.0.0.1", srv.port).use { sock ->
                sock.soTimeout = 3000
                sock.getOutputStream().write("GET / HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n".toByteArray())
                sock.getOutputStream().flush()
                val html = sock.getInputStream().readBytes().toString(Charsets.UTF_8)
                assertTrue("应提供技能本地文件上传控件", html.contains("id=\"skillFile\"") && html.contains("type=\"file\""))
                assertTrue("应提供聊天记录本地文件上传控件", html.contains("id=\"chatFile\""))
                assertTrue("快捷输入应拆成独立条目列表而非单一文本框", html.contains("id=\"quickList\"") && html.contains("id=\"addQuickBtn\""))
                assertFalse("表单不应使用内联 onclick 属性", html.contains("onclick="))
            }
        } finally {
            srv.stop()
        }
        // 大载荷（1.2 MB）HTTP 请求体读取不应被旧 1 MB 上限静默清空
        val bigBody = "a".repeat(1_200_000)
        val rawReq = "POST /api/save?pin=5678 HTTP/1.1\r\nContent-Length: ${bigBody.length}\r\n\r\n$bigBody"
        val parsed = io.github.xhr666.wristchat.data.SyncServer.readHttpRequest(rawReq.byteInputStream())
        assertNotNull(parsed)
        assertEquals(bigBody.length, parsed!!.second.length)
    }

    @Test fun `E1 代码块解析支持多行围栏拆分为可复制代码块并生成规范标题`() {
        val htmlMd = "示例：\n```html\n<div>\n  <h1>hi</h1>\n</div>\n```"
        val doc = io.github.xhr666.wristchat.data.RichDoc.parse(htmlMd)
        val blocks = io.github.xhr666.wristchat.data.RichDoc.layoutForWidth(doc.nodes, 300) { 60 }
        val code = blocks.filterIsInstance<io.github.xhr666.wristchat.data.RichDoc.RenderBlock.Code>().singleOrNull()
        assertNotNull("多行短 HTML 代码块应拆分为带复制按钮的独立代码块: $blocks", code)
        assertEquals("html", code!!.lang)
        assertEquals("<div>\n  <h1>hi</h1>\n</div>", code.content)
        assertFalse(code.isAsciiArt)

        assertEquals("HTML", io.github.xhr666.wristchat.data.CodeBlockHeader.title("html", false))
        assertEquals("PYTHON", io.github.xhr666.wristchat.data.CodeBlockHeader.title("py", false))
        assertEquals("代码", io.github.xhr666.wristchat.data.CodeBlockHeader.title("", false))
        assertEquals("字符图", io.github.xhr666.wristchat.data.CodeBlockHeader.title("ascii", true))
    }

    @Test fun `E2 手机同步支持日志附件下载头且未通过 PIN 校验返回 403`() {
        val srv = io.github.xhr666.wristchat.data.SyncServer(
            pin = "5678",
            readConfig = { """{"model":"deepseek-flash"}""" },
            applyConfig = { "已保存" },
            readLog = { name -> "LOG:$name:line1\nline2" },
        )
        assertTrue(srv.start())
        try {
            fun fetch(reqPath: String): String {
                java.net.Socket("127.0.0.1", srv.port).use { sock ->
                    sock.soTimeout = 3000
                    sock.getOutputStream().write("GET $reqPath HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n".toByteArray())
                    sock.getOutputStream().flush()
                    return sock.getInputStream().readBytes().toString(Charsets.UTF_8)
                }
            }
            val appDl = fetch("/logs/app?pin=5678&download=1")
            assertTrue("单日志下载应返回 200: ${appDl.take(80)}", appDl.startsWith("HTTP/1.1 200 OK"))
            assertTrue("单日志下载应带附件文件名头", appDl.contains("Content-Disposition: attachment; filename=\"wristchat-app.log\""))
            assertTrue("单日志下载正文应包含 app 日志内容", appDl.contains("LOG:app:line1"))

            val allDl = fetch("/logs/all?pin=5678&download=1")
            assertTrue("汇总日志下载应返回 200", allDl.startsWith("HTTP/1.1 200 OK"))
            assertTrue("汇总日志下载应带 wristchat-logs-all.txt 附件头", allDl.contains("Content-Disposition: attachment; filename=\"wristchat-logs-all.txt\""))
            assertTrue("汇总日志应同时打包 crash/anr/app", allDl.contains("LOG:crash:line1") && allDl.contains("LOG:anr:line1") && allDl.contains("LOG:app:line1"))

            val badPin = fetch("/logs/app?pin=0000&download=1")
            assertTrue("错误 PIN 下载日志必须返回 403: ${badPin.take(80)}", badPin.startsWith("HTTP/1.1 403"))
            assertFalse("错误 PIN 不得触发附件下载头", badPin.contains("Content-Disposition: attachment"))
            assertFalse("错误 PIN 不得泄露日志正文", badPin.contains("LOG:app:line1"))
        } finally {
            srv.stop()
        }
    }

    @Test fun `E3 手机同步服务商元数据含已配置密钥标注与切换联动脚本`() {
        val entries = io.github.xhr666.wristchat.data.SyncProviderMeta.entries { id ->
            id == io.github.xhr666.wristchat.data.Providers.DEEPSEEK || id == io.github.xhr666.wristchat.data.Providers.KIMI
        }
        assertEquals(listOf("deepseek", "qwen", "glm", "kimi", "volcano", "custom"), entries.map { it.id })
        val ds = entries.first { it.id == "deepseek" }
        assertTrue(ds.hasKey)
        assertEquals("DeepSeek（有 API Key）", ds.label)
        assertEquals("https://api.deepseek.com", ds.defaultBaseUrl)
        assertEquals("/chat/completions", ds.defaultPath)

        val qwen = entries.first { it.id == "qwen" }
        assertFalse(qwen.hasKey)
        assertEquals("通义千问", qwen.label)
        assertEquals("https://dashscope.aliyuncs.com/compatible-mode/v1", qwen.defaultBaseUrl)

        val kimi = entries.first { it.id == "kimi" }
        assertTrue(kimi.hasKey)
        assertEquals("Kimi（有 API Key）", kimi.label)
        assertEquals("https://api.moonshot.cn/v1", kimi.defaultBaseUrl)

        val srv = io.github.xhr666.wristchat.data.SyncServer(
            pin = "5678",
            readConfig = { """{"provider":"deepseek"}""" },
            applyConfig = { "已保存" },
        )
        assertTrue(srv.start())
        try {
            java.net.Socket("127.0.0.1", srv.port).use { sock ->
                sock.soTimeout = 3000
                sock.getOutputStream().write("GET / HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n".toByteArray())
                sock.getOutputStream().flush()
                val html = sock.getInputStream().readBytes().toString(Charsets.UTF_8)
                assertTrue("应包含服务商 API Key 状态提示", html.contains("id=\"apiKeyHint\""))
                assertTrue("应包含日志下载按钮入口", html.contains("id=\"dlLogAll\"") && html.contains("id=\"dlLogApp\"") && html.contains("download=1"))
                assertTrue("切换服务商应绑定 change 事件并联动切换 baseUrl 与 apiPath",
                    html.contains("$('provider').addEventListener('change'") &&
                        html.contains("defaultBaseUrl") &&
                        html.contains("defaultPath"))
            }
        } finally {
            srv.stop()
        }
    }

    @Test fun `E4 亮色主题滚动条配色分离且滚动至底端顶端必须精确贴齐轨道两端`() {
        val light = RimScroll.palette(isLight = true)
        val dark = RimScroll.palette(isLight = false)
        org.junit.Assert.assertNotEquals("亮色与暗色轨道色必须分离", dark.track, light.track)
        org.junit.Assert.assertNotEquals("亮色与暗色滑块色必须分离", dark.thumb, light.thumb)
        org.junit.Assert.assertNotEquals("亮色轨道与滑块不能同色", light.track, light.thumb)
        val lightTrackAlpha = (light.track ushr 24) and 0xFF
        assertTrue("亮色轨道应为半透明浅轨避免边缘黑缝: alpha=$lightTrackAlpha", lightTrackAlpha in 0x18..0x55)
        val lightThumbR = ((light.thumb ushr 16) and 0xFF) / 255f
        val darkThumbR = ((dark.thumb ushr 16) and 0xFF) / 255f
        assertTrue("亮色主题滑块应为深色保证白底高对比: r=$lightThumbR", lightThumbR < 0.45f)
        assertTrue("暗色主题滑块应为浅色保证黑底高对比: r=$darkThumbR", darkThumbR > 0.7f)

        // 未测全前序条目高度时，只要已滚至底端（!canScrollForward），滑块必须精确贴齐轨道底端
        val atBottom = RimScroll.fromKnownSizes(
            firstIndex = 8,
            firstOffset = 10,
            total = 10,
            viewport = 400,
            spacing = 8,
            beforePad = 90,
            afterPad = 160,
            knownSizes = mapOf(8 to 110, 9 to 120),
            fromEnd = false,
            canScrollBackward = true,
            canScrollForward = false,
        )
        assertNotNull(atBottom)
        assertEquals("正序滚到底端必须贴齐轨道最底", RimScroll.TRACK_START + RimScroll.TRACK_SWEEP, atBottom!!.first + atBottom.second, 0.01f)

        val atTop = RimScroll.fromKnownSizes(
            firstIndex = 0,
            firstOffset = 0,
            total = 10,
            viewport = 400,
            spacing = 8,
            beforePad = 90,
            afterPad = 160,
            knownSizes = mapOf(0 to 110),
            fromEnd = false,
            canScrollBackward = false,
            canScrollForward = true,
        )
        assertNotNull(atTop)
        assertEquals("正序滚到顶端必须贴齐轨道最顶", RimScroll.TRACK_START, atTop!!.first, 0.01f)

        val revOldest = RimScroll.fromKnownSizes(
            firstIndex = 8,
            firstOffset = 10,
            total = 10,
            viewport = 400,
            spacing = 8,
            beforePad = 40,
            afterPad = 40,
            knownSizes = mapOf(8 to 110, 9 to 120),
            fromEnd = true,
            canScrollBackward = true,
            canScrollForward = false,
        )
        assertNotNull(revOldest)
        assertEquals("倒序滚到最早消息顶端必须贴齐轨道最顶", RimScroll.TRACK_START, revOldest!!.first, 0.01f)

        val revNewest = RimScroll.fromKnownSizes(
            firstIndex = 0,
            firstOffset = 0,
            total = 10,
            viewport = 400,
            spacing = 8,
            beforePad = 40,
            afterPad = 40,
            knownSizes = mapOf(0 to 110),
            fromEnd = true,
            canScrollBackward = false,
            canScrollForward = true,
        )
        assertNotNull(revNewest)
        assertEquals("倒序停在最新消息底端必须贴齐轨道最底", RimScroll.TRACK_START + RimScroll.TRACK_SWEEP, revNewest!!.first + revNewest.second, 0.01f)
    }

    @Test fun `E5 卡片缩放防水平滑帧抖动阈值过滤与右滑返回防竖滑误抢`() {
        val (s1, a1) = io.github.xhr666.wristchat.ui.CenterFocusMath.compute(200f, 466f)
        assertFalse("水平滑页纵坐标不变时不应触发状态写入",
            io.github.xhr666.wristchat.ui.CenterFocusMath.shouldUpdate(s1, a1, s1, a1))
        assertFalse("亚像素微抖动不应触发状态写入",
            io.github.xhr666.wristchat.ui.CenterFocusMath.shouldUpdate(s1, a1, s1 + 0.0005f, a1 + 0.001f))
        val (s2, a2) = io.github.xhr666.wristchat.ui.CenterFocusMath.compute(170f, 466f)
        assertTrue("正常竖向滚动位移应平滑更新缩放与透明度",
            io.github.xhr666.wristchat.ui.CenterFocusMath.shouldUpdate(s1, a1, s2, a2))

        assertTrue("明确右滑手势应触发右滑返回", io.github.xhr666.wristchat.ui.SwipeBackMath.shouldStart(28f, 6f, 16f))
        assertFalse("左滑不得被右滑返回容器吞掉", io.github.xhr666.wristchat.ui.SwipeBackMath.shouldStart(-28f, 4f, 16f))
        assertFalse("斜向竖滑不得被右滑返回容器误抢", io.github.xhr666.wristchat.ui.SwipeBackMath.shouldStart(20f, -30f, 16f))
    }

    @Test fun `V1 行内公式按文本基线精确对齐不压低同行文字且行内使用紧凑样式`() {
        val ink = io.github.xhr666.wristchat.ui.FormulaInk
        // 1. 行内公式使用 TeX STYLE_TEXT(2)，独立块公式使用 STYLE_DISPLAY(0)
        assertEquals(2, ink.texStyle(inline = true))
        assertEquals(0, ink.texStyle(inline = false))

        // 2. 精确从 2x TeXIcon 几何换算 1x 位图内的数学基线像素位置
        // 设 boxHeight=0.75, iconSize=56f, topPadHi=6, hiHeight=68, targetHeight=34 -> baselineHi=48 -> baselinePx=24
        assertEquals(24, ink.baselinePx(boxHeight = 0.75f, iconSize = 56f, topPadHi = 6, hiHeight = 68, targetHeight = 34))
        assertEquals(1, ink.baselinePx(boxHeight = 0f, iconSize = 56f, topPadHi = 0, hiHeight = 20, targetHeight = 10))
        assertEquals(10, ink.baselinePx(boxHeight = 5f, iconSize = 56f, topPadHi = 6, hiHeight = 20, targetHeight = 10))

        // 3. 普通行内公式（30px 高，基线在 22px）与 14sp 文字（ascent=-26, descent=7）混排：
        // 不压低文字基线（descent 保持 >= 7，ascent 保持 -26），drawOffsetY == -22 使数学基线精确落在文字基线 y 上
        val normal = ink.alignInlineMetrics(
            bitmapHeight = 30,
            baselinePx = 22,
            fontAscent = -26,
            fontDescent = 7,
            fontTop = -30,
            fontBottom = 8,
        )
        assertEquals(-26, normal.ascent)
        assertEquals(8, normal.descent)
        assertEquals(-30, normal.top)
        assertEquals(8, normal.bottom)
        assertEquals(-22, normal.drawOffsetY)

        // 4. 较高行内分式（44px 高，基线在 28px）：上下对称扩展行高防止切顶切底，同时保持数学基线与文字基线重合
        val tall = ink.alignInlineMetrics(
            bitmapHeight = 44,
            baselinePx = 28,
            fontAscent = -26,
            fontDescent = 7,
            fontTop = -30,
            fontBottom = 8,
        )
        assertEquals(-28, tall.ascent)
        assertEquals(16, tall.descent)
        assertTrue("top 不得低于 ascent: top=${tall.top}, ascent=${tall.ascent}", tall.top <= tall.ascent)
        assertTrue("bottom 不得小于 descent: bottom=${tall.bottom}, descent=${tall.descent}", tall.bottom >= tall.descent)
        assertEquals(-28, tall.drawOffsetY)
    }

    @Test fun `V2 公式超采样渲染倍率安全留白与超大公式防爆内存回退`() {
        val ink = io.github.xhr666.wristchat.ui.FormulaInk
        assertEquals(2, ink.SUPERSAMPLE)
        assertTrue("上下安全留白须至少 3px 防止 1px 细横钩贴边裁切", ink.VERTICAL_PAD >= 3)
        assertEquals(2, ink.supersampleScale(paintPx = 28f, estWidthPx = 120, estHeightPx = 36))
        assertEquals(2, ink.supersampleScale(paintPx = 28f, estWidthPx = 900, estHeightPx = 240))
        assertEquals("超大公式应自动降回 1x 避免手表内存溢出", 1, ink.supersampleScale(paintPx = 28f, estWidthPx = 2000, estHeightPx = 400))
        assertEquals(56f, ink.renderSizePx(28f, scale = 2), 0.01f)
        assertEquals(28f, ink.renderSizePx(28f, scale = 1), 0.01f)
        assertEquals(34, ink.downsampledDim(hiPx = 68, scale = 2))
        assertEquals(1, ink.downsampledDim(hiPx = 1, scale = 2))
    }

    @Test fun `V3 会话长按与消息长按动作菜单不含单选符号且准确区分危险操作`() {
        val sessionMenu = io.github.xhr666.wristchat.ui.UiActions.sessionMenuItems()
        assertEquals(2, sessionMenu.size)
        assertEquals("重命名", sessionMenu[0].label)
        assertEquals(io.github.xhr666.wristchat.ui.ActionGlyph.EDIT, sessionMenu[0].glyph)
        assertFalse(sessionMenu[0].danger)
        assertEquals("删除会话", sessionMenu[1].label)
        assertEquals(io.github.xhr666.wristchat.ui.ActionGlyph.DELETE, sessionMenu[1].glyph)
        assertTrue("删除会话必须标记为危险操作", sessionMenu[1].danger)
        sessionMenu.forEach { item ->
            assertFalse("动作菜单不得含单选圆圈: ${item.label}", item.label.contains("○") || item.label.contains("●"))
        }

        val msgNoThink = io.github.xhr666.wristchat.ui.UiActions.messageMenuItems(hasReasoning = false)
        assertEquals(listOf("复制纯文本", "复制原 Markdown"), msgNoThink.map { it.label })
        assertTrue(msgNoThink.none { it.danger })
        val msgWithThink = io.github.xhr666.wristchat.ui.UiActions.messageMenuItems(hasReasoning = true)
        assertEquals(listOf("复制纯文本", "复制原 Markdown", "复制思考过程"), msgWithThink.map { it.label })

        // 危险确认识别（双向）
        assertTrue(io.github.xhr666.wristchat.ui.UiActions.isDangerConfirm("删除会话", "删除"))
        assertTrue(io.github.xhr666.wristchat.ui.UiActions.isDangerConfirm("清理全部数据", "确定"))
        assertTrue(io.github.xhr666.wristchat.ui.UiActions.isDangerConfirm("关闭密码", "关闭"))
        assertFalse("普通信息弹窗关闭按钮不是危险操作", io.github.xhr666.wristchat.ui.UiActions.isDangerConfirm("对话详情", "关闭"))
        assertFalse("新会话确认按钮不是危险操作", io.github.xhr666.wristchat.ui.UiActions.isDangerConfirm("新会话", "确定"))

        // 复制纯文本去掉 Markdown 标记并把公式转为可读文本
        val plain = io.github.xhr666.wristchat.ui.UiActions.messagePlainText("### 结论\n**答案**：${'$'}\\sqrt{2}${'$'} 与 `code`")
        assertTrue(plain.contains("结论") && plain.contains("答案") && plain.contains("√(2)") && plain.contains("code"))
        assertFalse("纯文本不应残留 Markdown 井号/星号/反引号: $plain", plain.contains("###") || plain.contains("**") || plain.contains("`"))
    }

    @Test fun `V4 锁屏密码圆点方向正确余额卡片文案不重复且亮暗主题语义色对比度达标`() {
        // 1. 锁屏密码圆点：已输入位为实心(true)，未输入位为空心(false)
        assertEquals(listOf(false, false, false, false), io.github.xhr666.wristchat.ui.lock.LockPad.pinSlots(0, 4))
        assertEquals(listOf(true, true, false, false), io.github.xhr666.wristchat.ui.lock.LockPad.pinSlots(2, 4))
        assertEquals(listOf(true, true, true, true), io.github.xhr666.wristchat.ui.lock.LockPad.pinSlots(5, 4))

        // 2. 余额卡片文案剥离与标题重复的前缀
        val bf = io.github.xhr666.wristchat.ui.balance.BalanceFormat
        assertEquals("12.34", bf.cardValue("充值余额", "充值余额:12.34"))
        assertEquals("0.00", bf.cardValue("赠送余额", "赠送余额：0.00"))
        assertEquals("平台实时用量", bf.cardValue("用量来源", "来源:平台实时用量"))
        assertEquals("¥0.0123", bf.cardValue("今日已用", "¥0.0123"))

        // 3. 亮色/暗色/AMOLED 语义色对比度均达 WCAG AA (>= 4.5)
        fun contrast(fgArgb: Int, bgArgb: Int): Double {
            fun ch(c: Int): Double {
                val s = c / 255.0
                return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
            }
            fun lum(argb: Int): Double =
                0.2126 * ch((argb ushr 16) and 0xFF) +
                    0.7152 * ch((argb ushr 8) and 0xFF) +
                    0.0722 * ch(argb and 0xFF)
            val l1 = lum(fgArgb)
            val l2 = lum(bgArgb)
            return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
        }
        fun toArgb(c: androidx.compose.ui.graphics.Color): Int =
            ((c.alpha * 255f + 0.5f).toInt() shl 24) or
                ((c.red * 255f + 0.5f).toInt() shl 16) or
                ((c.green * 255f + 0.5f).toInt() shl 8) or
                (c.blue * 255f + 0.5f).toInt()

        val light = io.github.xhr666.wristchat.ui.Light
        val dark = io.github.xhr666.wristchat.ui.Dark
        val amoled = io.github.xhr666.wristchat.ui.Amoled
        assertTrue("亮色危险色在卡片白底上对比度须 >= 4.5", contrast(toArgb(light.danger), toArgb(light.surface)) >= 4.5)
        assertTrue("亮色警告色在警告底色上对比度须 >= 4.5", contrast(toArgb(light.warning), toArgb(light.warningBg)) >= 4.5)
        assertTrue("亮色提示文字在卡片白底上对比度须 >= 4.5", contrast(toArgb(light.hint), toArgb(light.surface)) >= 4.5)
        assertTrue("暗色危险色在暗底上对比度须 >= 4.5", contrast(toArgb(dark.danger), toArgb(dark.bg)) >= 4.5)
        assertTrue("AMOLED 危险色在纯黑底上对比度须 >= 4.5", contrast(toArgb(amoled.danger), toArgb(amoled.bg)) >= 4.5)
        assertTrue("亮色警告背景须为浅色而非暗棕", toArgb(light.warningBg).let { ((it ushr 16) and 0xFF) > 220 })
    }

    @Test fun `V5 气泡非对称圆角与左右互换语义一致且会话列表高亮当前激活会话`() {
        val b = io.github.xhr666.wristchat.ui.ChatBubbleLayout
        assertTrue(b.alignRight(isUser = true, messageSwap = false))
        assertFalse(b.alignRight(isUser = false, messageSwap = false))
        assertFalse(b.alignRight(isUser = true, messageSwap = true))
        assertTrue(b.alignRight(isUser = false, messageSwap = true))

        val rightTail = b.cornerRadiiDp(alignRight = true)
        assertTrue("右对齐气泡右下角应小圆角形成尾巴", rightTail.bottomEnd < rightTail.bottomStart)
        assertEquals(rightTail.topStart, rightTail.topEnd, 0.01f)
        val leftTail = b.cornerRadiiDp(alignRight = false)
        assertTrue("左对齐气泡左下角应小圆角形成尾巴", leftTail.bottomStart < leftTail.bottomEnd)

        val sr = io.github.xhr666.wristchat.ui.SessionRowState
        assertTrue(sr.isCurrent("s2", "s2"))
        assertFalse(sr.isCurrent("s1", "s2"))
        assertFalse(sr.isCurrent("s1", null))
        assertEquals("当前", sr.badgeText(true))
        assertEquals("", sr.badgeText(false))
    }

    @Test fun `X1 底部悬浮输入胶囊按圆屏内切几何完全落在圆内且不超界`() {
        val ri = io.github.xhr666.wristchat.ui.common.RoundInsets
        val d = 233f
        val h = 32f
        val bottomMargin = 14f
        val safety = 5f
        val w = ri.floatingPillWidth(d, h, bottomMargin, safety)
        assertTrue("233dp 圆屏悬浮输入胶囊应有可用宽度: $w", w >= 96f)
        assertTrue("悬浮输入胶囊宽度须严控防圆边切角: $w", w <= 136f)
        // 独立解析圆方程验证胶囊圆弧最远点距圆心 <= R - safety
        val r = d / 2f
        val capR = h / 2f
        val dx = (w / 2f - capR).coerceAtLeast(0f)
        val dy = r - bottomMargin - capR
        val furthest = kotlin.math.sqrt(dx * dx + dy * dy) + capR
        assertTrue("胶囊圆弧最远点 $furthest 超出圆屏安全半径 ${r - safety}", furthest <= r - safety + 0.05f)

        // 更大表盘可容纳更宽胶囊，非正屏径返回 0
        val wBig = ri.floatingPillWidth(260f, h, bottomMargin, safety)
        assertTrue("260dp 表盘胶囊宽度应大于 233dp: $wBig vs $w", wBig > w + 4f)
        assertEquals(0f, ri.floatingPillWidth(0f, h, bottomMargin, safety), 0.001f)
    }

    @Test fun `X2 LaTeX 超采样锐化曲线恢复细笔画全亮对比度并保持透明背景零噪点`() {
        val ink = io.github.xhr666.wristchat.ui.FormulaInk
        assertEquals("纯透明背景必须严格保持 0", 0, ink.boostAlpha(0))
        assertTrue("极低边缘噪点不得被过度拉亮: ${ink.boostAlpha(8)}", ink.boostAlpha(8) <= 14)
        assertTrue("中灰细笔画(140)须明显提亮恢复清晰度: ${ink.boostAlpha(140)}", ink.boostAlpha(140) >= 210)
        assertEquals("主干笔画(190)须恢复全亮 255", 255, ink.boostAlpha(190))
        assertEquals(255, ink.boostAlpha(255))
        for (a in 1..255) {
            assertTrue("锐化曲线必须单调非递减: a=$a", ink.boostAlpha(a) >= ink.boostAlpha(a - 1))
        }

        // 批量像素处理仅强化 Alpha 通道，保留白字与彩字原始 RGB
        val pixels = intArrayOf(0x00FFFFFF, 0x8CFFFFFF.toInt(), 0xBEFF4040.toInt())
        ink.applyAlphaSharpen(pixels)
        assertEquals(0x00FFFFFF, pixels[0])
        assertEquals(0xFFFFFF, pixels[1] and 0x00FFFFFF)
        assertTrue("像素[1] Alpha 应被提亮", (pixels[1] ushr 24) >= 210)
        assertEquals(0xFF4040, pixels[2] and 0x00FFFFFF)
        assertEquals(255, pixels[2] ushr 24)
    }

    @Test fun `X3 会话摘要前缀快读仅凭截断头部解析且文件元信息缓存命中与失效准确`() {
        val truncatedHead = """{"id":"s99","title":"三角形\"周长\"","createdAt":1700000000000,"updatedAt":1700000009000,"msgCount":42,"totalTokens":8000,"totalCost":0.2345,"messages":"[{\"role\":\"user\",\"content\":\"很长的截断内容"""
        val brief = io.github.xhr666.wristchat.data.SessionStore.parseBriefHeaderPrefix(truncatedHead)
        assertNotNull("仅凭截断的前 2KB 头部也必须解析出完整摘要", brief)
        assertEquals("s99", brief!!.id)
        assertEquals("三角形\"周长\"", brief.title)
        assertEquals(42, brief.msgCount)
        assertEquals(1700000009000L, brief.updatedAt)
        assertEquals(0.2345, brief.totalCost, 0.0001)

        val legacyHead = """{"id":"old1","title":"旧会话","updatedAt":1000,"messages":"[TRUNCATED"""
        assertNull("无 msgCount 头的旧格式前缀必须返回 null 交完整解析兜底",
            io.github.xhr666.wristchat.data.SessionStore.parseBriefHeaderPrefix(legacyHead))

        val cache = io.github.xhr666.wristchat.data.SessionBriefCache()
        var reads = 0
        val b1 = cache.getOrLoad("a.json", mtime = 100L, length = 500L) {
            reads++
            io.github.xhr666.wristchat.data.SessionStore.SessionBrief("a", "一", 100L, 0.1, 2)
        }
        val b2 = cache.getOrLoad("a.json", mtime = 100L, length = 500L) {
            reads++
            io.github.xhr666.wristchat.data.SessionStore.SessionBrief("a", "二", 100L, 0.2, 3)
        }
        assertEquals("mtime 与长度未变时必须命中缓存不重复读盘", 1, reads)
        assertEquals(b1, b2)
        val b3 = cache.getOrLoad("a.json", mtime = 200L, length = 600L) {
            reads++
            io.github.xhr666.wristchat.data.SessionStore.SessionBrief("a", "改后", 200L, 0.3, 4)
        }
        assertEquals("文件变更后必须重新读取并刷新缓存", 2, reads)
        assertEquals("改后", b3!!.title)
    }

    @Test fun `X4 余额快照序列化往返无损支持冷启动秒显且兼容损坏缓存`() {
        val snap = io.github.xhr666.wristchat.ui.balance.BalanceSnapshot(
            providerId = "deepseek",
            isAvailable = true,
            currency = "CNY",
            totalBalance = "42.85",
            grantedBalance = "2.00",
            toppedUpBalance = "40.85",
            todayUsageAmount = 0.1234,
            todayTokens = 98765L,
            usageSource = "platform",
            appTotalCost = 1.5678,
            updatedAtText = "22:30:15",
            updatedAtMillis = 1798641015000L,
        )
        val encoded = io.github.xhr666.wristchat.ui.balance.BalanceSnapshot.encode(snap)
        assertFalse("快照绝不能包含密钥字段", encoded.contains("apiKey") || encoded.contains("platformToken"))
        val decoded = io.github.xhr666.wristchat.ui.balance.BalanceSnapshot.decode(encoded)
        assertEquals(snap, decoded)
        assertNull(io.github.xhr666.wristchat.ui.balance.BalanceSnapshot.decode(""))
        assertNull(io.github.xhr666.wristchat.ui.balance.BalanceSnapshot.decode("{not-json"))
    }

    @Test fun `X5 导出绝对路径格式化与确认弹窗文案包含完整存储路径及正确文件名`() {
        val t = io.github.xhr666.wristchat.ui.screens.ExportTarget
        assertEquals("Download/WristChat/2026-12-30", t.relativeDir("2026-12-30"))
        assertEquals(
            "/storage/emulated/0/Download/WristChat/2026-12-30/230501-sessions.json",
            t.sessionsPath("2026-12-30", "230501"),
        )
        assertEquals(
            "/storage/emulated/0/Download/WristChat/2026-12-30/",
            t.logsDirPath("2026-12-30"),
        )
        val msg = t.confirmMessage(
            absPath = t.sessionsPath("2026-12-30", "230501"),
            summary = "全部会话（不含密钥）",
        )
        assertTrue("确认文案必须包含完整绝对路径: $msg",
            msg.contains("/storage/emulated/0/Download/WristChat/2026-12-30/230501-sessions.json"))
        assertTrue("确认文案必须说明导出内容: $msg", msg.contains("全部会话"))
    }

    @Test fun `X6 思考完成态走独立弹窗不引起列表跳动且中焦点纵坐标早退防横滑空跑`() {
        assertTrue("已完成思考点击必须打开独立阅读弹窗", io.github.xhr666.wristchat.ui.ThinkSheetMode.shouldOpenDialog(streaming = false))
        assertFalse("流式生成中保留消息内实时预览", io.github.xhr666.wristchat.ui.ThinkSheetMode.shouldOpenDialog(streaming = true))

        val cf = io.github.xhr666.wristchat.ui.CenterFocusMath
        assertTrue("首次未知纵坐标必须参与计算", cf.movedVertically(Float.NaN, 200f))
        assertFalse("水平翻页纵坐标不变或亚像素抖动时直接早退", cf.movedVertically(200f, 200.4f))
        assertTrue("竖向滚动纵坐标变化超过阈值时触发更新", cf.movedVertically(200f, 203f))
    }
}
