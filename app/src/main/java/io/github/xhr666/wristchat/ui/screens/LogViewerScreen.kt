package io.github.xhr666.wristchat.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.xhr666.wristchat.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 日志切分规则：结构化崩溃/ANR 按 `===` 分段倒序；运行日志按行倒序展示最新 150 条。 */
object LogFormat {
    private val timePrefix = Regex("""^\d{2}:\d{2}:\d{2}\s+\[""")

    fun splitEntries(text: String): List<List<String>> {
        val raw = text.lines()
        val hasBlocks = raw.any { it.startsWith("===") }
        if (hasBlocks) {
            val entries = mutableListOf<MutableList<String>>()
            var cur: MutableList<String>? = null
            for (line in raw) {
                if (line.startsWith("===")) {
                    cur = mutableListOf(line)
                    entries.add(cur)
                } else {
                    if (cur == null) { cur = mutableListOf(line); entries.add(cur) } else cur.add(line)
                }
            }
            return entries.takeLast(80).reversed()
        }
        val nonBlank = raw.filter { it.isNotBlank() }
        if (nonBlank.isEmpty()) return emptyList()
        val isRunLog = nonBlank.any { timePrefix.containsMatchIn(it) }
        return if (isRunLog) {
            nonBlank.takeLast(150).reversed().map { listOf(it) }
        } else {
            nonBlank.take(150).map { listOf(it) }
        }
    }
}

/**
 * 全屏日志查看页：整页滚动显示。
 * 崩溃日志/ANR 日志/运行日志共用。整段读取放 IO，界面只渲染条目。
 */
@Composable
fun LogViewerScreen(title: String, load: suspend () -> String, onBack: () -> Unit) {
    val c = LocalWrist.current
    val listState = rememberLazyListState()
    var text by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        text = withContext(Dispatchers.IO) { load() }
    }

    SwipeBackContainer(onBack = onBack) {
    ScreenScaffold(title = title,
        actions = { SmallIconAction(Icons.Filled.KeyboardArrowLeft, "返回") { onBack() } },
        onHeaderSwipeBack = onBack,
        scrollIndicator = listState) {
        val t = text
        when {
            t == null -> Box(Modifier.fillMaxSize().padding(horizontal = 28.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                Text("读取中…", color = c.hint, fontSize = 12.sp)
            }
            t.isBlank() -> Box(Modifier.fillMaxSize().padding(horizontal = 28.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                Text("(空)", color = c.hint, fontSize = 12.sp)
            }
            else -> {
                val entries = remember(t) { LogFormat.splitEntries(t) }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
                    contentPadding = PaddingValues(top = 24.dp, bottom = LocalListBottomPad.current),
                ) {
                    items(entries.size) { i ->
                        val e = entries[i]
                        Column(Modifier.fillMaxWidth().padding(bottom = if (e.size > 1) 8.dp else 4.dp)) {
                            Text(
                                e.first(),
                                color = if (e.size > 1) c.accent else c.text,
                                fontSize = 11.sp,
                                fontWeight = if (e.size > 1) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Normal,
                                lineHeight = 14.sp,
                            )
                            e.drop(1).take(80).forEach { line ->
                                Text(line.ifBlank { " " }, color = c.text, fontSize = 11.sp, lineHeight = 14.sp)
                            }
                            if (e.size > 81) Text("…(本条还有 ${e.size - 81} 行)", color = c.hint, fontSize = 10.sp)
                        }
                    }
                }
            }
        }
        RotaryList(listState, enabled = LocalCurrentPage.current == 3)
    }
    }
}
