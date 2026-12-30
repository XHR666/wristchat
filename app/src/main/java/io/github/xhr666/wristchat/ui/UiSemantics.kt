package io.github.xhr666.wristchat.ui

import io.github.xhr666.wristchat.ui.chat.Latex

/** 动作菜单项图标语义，与单选圆圈彻底解耦。 */
enum class ActionGlyph {
    EDIT,
    DELETE,
    COPY,
    RAW,
    INFO,
    ADD,
    REFRESH,
}

data class ActionItem(
    val label: String,
    val glyph: ActionGlyph,
    val danger: Boolean = false,
)

/** 动作菜单、危险确认判定与纯文本复制格式化。 */
object UiActions {
    private val blockMath = Regex("""\$\$([\s\S]+?)\$\$|\\\[([\s\S]+?)\\\]""")
    private val inlineMath = Regex("""(?<!\\)\$([^$\n]+?)(?<!\\)\$|\\\((.+?)\\\)""")
    private val fenceLine = Regex("""(?m)^\s*```[a-zA-Z0-9_+-]*\s*$""")
    private val headingPrefix = Regex("""(?m)^\s{0,3}#{1,6}\s+""")
    private val quotePrefix = Regex("""(?m)^\s*>\s?""")
    private val mdLink = Regex("""\[([^\]\n]+)\]\([^)\n]+\)""")

    fun sessionMenuItems(): List<ActionItem> = listOf(
        ActionItem("重命名", ActionGlyph.EDIT, danger = false),
        ActionItem("删除会话", ActionGlyph.DELETE, danger = true),
    )

    fun messageMenuItems(hasReasoning: Boolean): List<ActionItem> = buildList {
        add(ActionItem("复制纯文本", ActionGlyph.COPY, danger = false))
        add(ActionItem("复制原 Markdown", ActionGlyph.RAW, danger = false))
        if (hasReasoning) {
            add(ActionItem("复制思考过程", ActionGlyph.INFO, danger = false))
        }
    }

    fun isDangerConfirm(title: String, okText: String): Boolean {
        val ok = okText.trim()
        val t = title.trim()
        if (ok.contains("删除") || ok.contains("清空") || ok.contains("清理") || ok.contains("清除")) return true
        if (t.contains("删除") || t.contains("清空") || t.contains("清理全部") || t.contains("关闭密码")) return true
        return false
    }

    /** 将含 Markdown 与 LaTeX 的消息转换为适合剪贴板直接粘贴的纯文本。 */
    fun messagePlainText(markdown: String): String {
        if (markdown.isBlank()) return ""
        var out = fenceLine.replace(markdown, "")
        out = blockMath.replace(out) { m ->
            val body = m.groupValues[1].ifEmpty { m.groupValues[2] }
            Latex.pretty(body).trim()
        }
        out = inlineMath.replace(out) { m ->
            val body = m.groupValues[1].ifEmpty { m.groupValues[2] }
            Latex.pretty(body).trim()
        }
        out = mdLink.replace(out, "$1")
        out = headingPrefix.replace(out, "")
        out = quotePrefix.replace(out, "")
        out = out.replace("**", "").replace("__", "").replace("`", "")
        return out.lines().joinToString("\n") { it.trimEnd() }.trim()
    }
}

data class BubbleCorners(
    val topStart: Float,
    val topEnd: Float,
    val bottomStart: Float,
    val bottomEnd: Float,
)

/** 消息气泡左右对齐与非对称尾角几何。 */
object ChatBubbleLayout {
    fun alignRight(isUser: Boolean, messageSwap: Boolean): Boolean = isUser != messageSwap

    fun cornerRadiiDp(alignRight: Boolean): BubbleCorners =
        if (alignRight) BubbleCorners(14f, 14f, 14f, 5f)
        else BubbleCorners(14f, 14f, 5f, 14f)
}

/** 会话列表当前激活会话高亮与徽章状态。 */
object SessionRowState {
    fun isCurrent(sessionId: String, currentId: String?): Boolean =
        currentId != null && sessionId == currentId

    fun badgeText(current: Boolean): String = if (current) "当前" else ""
}

/** 思考过程交互模式：已完成消息打开全圆屏独立阅读弹窗避免倒序列表高度突变跳动，流式生成中保留消息内实时预览。 */
object ThinkSheetMode {
    fun shouldOpenDialog(streaming: Boolean): Boolean = !streaming
}
