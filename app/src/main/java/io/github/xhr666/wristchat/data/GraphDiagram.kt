package io.github.xhr666.wristchat.data

/**
 * 纯 Kotlin 离线图表解析与分层布局引擎：
 * - Mermaid: flowchart/graph（TD/TB/LR/RL/BT）、sequenceDiagram、stateDiagram-v2、pie
 * - Graphviz DOT: digraph / graph、rankdir、节点标签与形状、链式边、subgraph cluster
 */
object GraphDiagram {
    enum class NodeShape { RECT, ROUND, DIAMOND, CIRCLE, STADIUM, DOT }
    enum class Direction { TB, LR }

    data class GNode(
        val id: String,
        val label: String,
        val shape: NodeShape = NodeShape.RECT,
        val x: Float = 0f,
        val y: Float = 0f,
        val w: Float = 84f,
        val h: Float = 36f,
    )

    data class GEdge(
        val from: String,
        val to: String,
        val label: String = "",
        val dashed: Boolean = false,
        val directed: Boolean = true,
    )

    data class Subgraph(val title: String, val nodeIds: List<String>)

    data class Participant(val id: String, val label: String)
    data class SeqMsg(val from: String, val to: String, val text: String, val dashed: Boolean)

    sealed class Result {
        data class Flow(
            val nodes: List<GNode>,
            val edges: List<GEdge>,
            val subgraphs: List<Subgraph>,
            val direction: Direction,
            val canvasW: Float,
            val canvasH: Float,
        ) : Result()

        data class Sequence(
            val participants: List<Participant>,
            val messages: List<SeqMsg>,
        ) : Result()

        data class Pie(
            val title: String,
            val slices: List<Pair<String, Float>>,
        ) : Result()
    }

    fun parseMermaid(src: String): Result? {
        val lines = src.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("%%") }
        if (lines.isEmpty()) return null
        val head = lines.first().lowercase()
        return when {
            head.startsWith("sequencediagram") -> parseMermaidSequence(lines.drop(1))
            head.startsWith("pie") -> parseMermaidPie(lines)
            head.startsWith("statediagram") -> parseMermaidState(lines.drop(1))
            head.startsWith("flowchart") || head.startsWith("graph") -> parseMermaidFlow(lines)
            else -> null
        }
    }

    private fun parseMermaidFlow(lines: List<String>): Result.Flow? {
        val headTokens = lines.first().split(Regex("\\s+"))
        val dirTok = headTokens.getOrNull(1)?.uppercase() ?: "TD"
        val dir = if (dirTok == "LR" || dirTok == "RL") Direction.LR else Direction.TB

        val nodeMap = LinkedHashMap<String, GNode>()
        val edges = ArrayList<GEdge>()
        val subgraphs = ArrayList<Subgraph>()
        val activeSub = ArrayDeque<Pair<String, MutableList<String>>>()

        fun registerNode(id: String, label: String?, shape: NodeShape?): String {
            val prev = nodeMap[id]
            if (prev == null) {
                nodeMap[id] = GNode(id, label?.ifBlank { id } ?: id, shape ?: NodeShape.RECT)
            } else if (label != null && label.isNotBlank() && prev.label == prev.id) {
                nodeMap[id] = prev.copy(label = label, shape = shape ?: prev.shape)
            }
            activeSub.lastOrNull()?.second?.let { if (id !in it) it += id }
            return id
        }

        val edgeOpRegex = Regex("""(-->\|([^|]*)\||-\.->\|([^|]*)\||==>\|([^|]*)\||--\s+([^->]+?)\s+-->|-\.->|-->|==>|---)""")

        for (rawLine in lines.drop(1)) {
            val line = rawLine.trimEnd(';').trim()
            if (line.isEmpty()) continue
            val lower = line.lowercase()
            if (lower.startsWith("subgraph ")) {
                val title = line.substring(9).trim().trim('"', '[', ']')
                activeSub.addLast(title to mutableListOf())
                continue
            }
            if (lower == "end") {
                activeSub.removeLastOrNull()?.let { (t, ids) ->
                    if (ids.isNotEmpty()) subgraphs += Subgraph(t, ids)
                }
                continue
            }
            if (lower.startsWith("style ") || lower.startsWith("classdef ") || lower.startsWith("class ") || lower.startsWith("linkstyle ")) {
                continue
            }
            val opMatches = edgeOpRegex.findAll(line).toList()
            if (opMatches.isEmpty()) {
                parseMermaidNodeToken(line)?.let { (id, lbl, shp) -> registerNode(id, lbl, shp) }
                continue
            }
            // 支持链式边 A --> B --> C
            var startPos = 0
            val segments = ArrayList<String>()
            for (om in opMatches) {
                segments += line.substring(startPos, om.range.first).trim()
                startPos = om.range.last + 1
            }
            segments += line.substring(startPos).trim()

            val nodeIds = segments.mapNotNull { seg ->
                parseMermaidNodeToken(seg)?.let { (id, lbl, shp) -> registerNode(id, lbl, shp) }
            }
            if (nodeIds.size == opMatches.size + 1) {
                for (k in opMatches.indices) {
                    val om = opMatches[k]
                    val rawOp = om.value
                    val label = listOf(om.groupValues[2], om.groupValues[3], om.groupValues[4], om.groupValues[5])
                        .firstOrNull { it.isNotBlank() }?.trim().orEmpty()
                    val dashed = rawOp.contains("-.")
                    val directed = !rawOp.startsWith("---")
                    edges += GEdge(nodeIds[k], nodeIds[k + 1], label, dashed, directed)
                }
            }
        }
        if (nodeMap.isEmpty()) return null
        return layoutFlow(nodeMap.values.toList(), edges, subgraphs, dir)
    }

    private fun parseMermaidNodeToken(raw: String): Triple<String, String?, NodeShape?>? {
        val t = raw.trim()
        if (t.isEmpty()) return null
        val patterns: List<Pair<Regex, NodeShape>> = listOf(
            Regex("""^([A-Za-z0-9_\u4E00-\u9FFF-]+)\s*\(\((.+)\)\)$""") to NodeShape.CIRCLE,
            Regex("""^([A-Za-z0-9_\u4E00-\u9FFF-]+)\s*\(\[(.+)\]\)$""") to NodeShape.STADIUM,
            Regex("""^([A-Za-z0-9_\u4E00-\u9FFF-]+)\s*\{(.+)\}$""") to NodeShape.DIAMOND,
            Regex("""^([A-Za-z0-9_\u4E00-\u9FFF-]+)\s*\[(.+)\]$""") to NodeShape.RECT,
            Regex("""^([A-Za-z0-9_\u4E00-\u9FFF-]+)\s*\((.+)\)$""") to NodeShape.ROUND,
        )
        for ((rx, shape) in patterns) {
            val m = rx.matchEntire(t)
            if (m != null) {
                val id = m.groupValues[1].trim()
                val lbl = m.groupValues[2].trim().trim('"')
                return Triple(id, lbl, shape)
            }
        }
        val bare = Regex("""^([A-Za-z0-9_\u4E00-\u9FFF-]+)$""").matchEntire(t) ?: return null
        return Triple(bare.groupValues[1], null, null)
    }

    private fun parseMermaidState(lines: List<String>): Result.Flow? {
        val nodeMap = LinkedHashMap<String, GNode>()
        val edges = ArrayList<GEdge>()
        var endCounter = 0

        fun reg(raw: String, isTarget: Boolean): String {
            val t = raw.trim()
            if (t == "[*]") {
                val id = if (isTarget) "__end_${endCounter++}" else "__start"
                nodeMap.putIfAbsent(id, GNode(id, if (isTarget) "结束" else "开始", NodeShape.DOT))
                return id
            }
            nodeMap.putIfAbsent(t, GNode(t, t, NodeShape.ROUND))
            return t
        }

        val edgeRx = Regex("""^(.+?)\s*-->\s*([^:]+?)(?:\s*:\s*(.+))?$""")
        val descRx = Regex("""^([A-Za-z0-9_-]+)\s*:\s*(.+)$""")
        for (line in lines) {
            val m = edgeRx.matchEntire(line)
            if (m != null) {
                val from = reg(m.groupValues[1], isTarget = false)
                val to = reg(m.groupValues[2], isTarget = true)
                val lbl = m.groupValues[3].trim()
                edges += GEdge(from, to, lbl, dashed = false, directed = true)
                continue
            }
            val dm = descRx.matchEntire(line)
            if (dm != null) {
                val id = dm.groupValues[1]
                val lbl = dm.groupValues[2].trim()
                nodeMap[id] = GNode(id, lbl, NodeShape.ROUND)
            }
        }
        if (nodeMap.isEmpty()) return null
        return layoutFlow(nodeMap.values.toList(), edges, emptyList(), Direction.TB)
    }

    private fun parseMermaidSequence(lines: List<String>): Result.Sequence? {
        val participants = LinkedHashMap<String, Participant>()
        val messages = ArrayList<SeqMsg>()

        fun ensure(id: String) {
            participants.putIfAbsent(id, Participant(id, id))
        }

        val partRx = Regex("""^(?:participant|actor)\s+([A-Za-z0-9_\u4E00-\u9FFF-]+)(?:\s+as\s+(.+))?$""", RegexOption.IGNORE_CASE)
        val msgRx = Regex("""^([A-Za-z0-9_\u4E00-\u9FFF]+(?:-[A-Za-z0-9_\u4E00-\u9FFF]+)*)\s*(-->>|->>|-->|->)\s*([A-Za-z0-9_\u4E00-\u9FFF]+(?:-[A-Za-z0-9_\u4E00-\u9FFF]+)*)\s*:\s*(.*)$""")

        for (line in lines) {
            val pm = partRx.matchEntire(line)
            if (pm != null) {
                val id = pm.groupValues[1].trim()
                val label = pm.groupValues[2].trim().ifEmpty { id }
                participants[id] = Participant(id, label)
                continue
            }
            val mm = msgRx.matchEntire(line)
            if (mm != null) {
                val from = mm.groupValues[1].trim()
                val arrow = mm.groupValues[2]
                val to = mm.groupValues[3].trim()
                val text = mm.groupValues[4].trim()
                ensure(from); ensure(to)
                messages += SeqMsg(from, to, text, dashed = arrow.startsWith("--"))
            }
        }
        if (participants.isEmpty() || messages.isEmpty()) return null
        return Result.Sequence(participants.values.toList(), messages)
    }

    private fun parseMermaidPie(lines: List<String>): Result.Pie? {
        var title = ""
        val first = lines.first()
        val inlineTitle = Regex("""^pie(?:\s+showData)?\s+title\s+(.+)$""", RegexOption.IGNORE_CASE).matchEntire(first)
        if (inlineTitle != null) title = inlineTitle.groupValues[1].trim()
        val slices = ArrayList<Pair<String, Float>>()
        for (line in lines.drop(1)) {
            if (line.lowercase().startsWith("title ")) {
                title = line.substring(6).trim()
                continue
            }
            val m = Regex("""^"([^"]+)"\s*:\s*([+-]?\d+(?:\.\d+)?)$""").matchEntire(line)
            if (m != null) {
                val v = m.groupValues[2].toFloatOrNull() ?: continue
                if (v > 0f) slices += m.groupValues[1].trim() to v
            }
        }
        if (slices.isEmpty()) return null
        return Result.Pie(title, slices)
    }

    fun parseDot(src: String): Result.Flow? {
        val cleaned = src
            .replace(Regex("""//[^\n]*"""), "")
            .replace(Regex("""/\*[\s\S]*?\*/"""), "")
        val head = Regex("""(?:strict\s+)?(di)?graph\b[^{]*\{([\s\S]*)\}""", RegexOption.IGNORE_CASE).find(cleaned)
            ?: return null
        val directed = head.groupValues[1].equals("di", true)
        val body = head.groupValues[2]

        var dir = Direction.TB
        Regex("""rankdir\s*=\s*"?(LR|RL|TB|BT)"?""", RegexOption.IGNORE_CASE).find(body)?.let { m ->
            val rd = m.groupValues[1].uppercase()
            if (rd == "LR" || rd == "RL") dir = Direction.LR
        }

        val nodeMap = LinkedHashMap<String, GNode>()
        val edges = ArrayList<GEdge>()
        val subgraphs = ArrayList<Subgraph>()

        fun regNode(idRaw: String, attrs: Map<String, String> = emptyMap()): String {
            val id = idRaw.trim().trim('"')
            val label = attrs["label"]?.replace("\\n", " ")?.trim()
            val shape = when (attrs["shape"]?.lowercase()) {
                "circle", "doublecircle", "point" -> NodeShape.CIRCLE
                "diamond" -> NodeShape.DIAMOND
                "ellipse", "oval" -> NodeShape.ROUND
                "box", "rect", "rectangle", "record" -> NodeShape.RECT
                else -> null
            }
            val prev = nodeMap[id]
            if (prev == null) {
                nodeMap[id] = GNode(id, label?.ifBlank { id } ?: id, shape ?: NodeShape.ROUND)
            } else {
                nodeMap[id] = prev.copy(
                    label = label?.ifBlank { prev.label } ?: prev.label,
                    shape = shape ?: prev.shape,
                )
            }
            return id
        }

        // 先提取 subgraph cluster 节点归属
        val bodyNoSub = Regex("""subgraph\s+[^{]*\{([^{}]*)\}""").replace(body) { sm ->
            val inner = sm.groupValues[1]
            val subTitle = Regex("""label\s*=\s*"([^"]*)"""").find(inner)?.groupValues?.get(1)?.trim().orEmpty()
            val beforeKeys = nodeMap.keys.toSet()
            parseDotStatements(inner, directed, ::regNode, edges)
            val added = nodeMap.keys.filter { it !in beforeKeys }
            if (added.isNotEmpty()) subgraphs += Subgraph(subTitle, added)
            ""
        }
        parseDotStatements(bodyNoSub, directed, ::regNode, edges)
        if (nodeMap.isEmpty()) return null
        return layoutFlow(nodeMap.values.toList(), edges, subgraphs, dir)
    }

    private fun parseDotStatements(
        body: String,
        directed: Boolean,
        regNode: (String, Map<String, String>) -> String,
        edges: MutableList<GEdge>,
    ) {
        val stmts = body.split(';', '\n').map { it.trim() }.filter { it.isNotEmpty() }
        for (stmt in stmts) {
            val lower = stmt.lowercase()
            if (lower.startsWith("rankdir") || lower.startsWith("graph ") || lower.startsWith("graph[") ||
                lower.startsWith("node ") || lower.startsWith("node[") ||
                lower.startsWith("edge ") || lower.startsWith("edge[") ||
                lower.startsWith("label") || lower.startsWith("bgcolor") || lower.startsWith("rank=")
            ) continue

            val attrMatch = Regex("""\[([^\]]*)\]\s*$""").find(stmt)
            val attrs = if (attrMatch != null) parseDotAttrs(attrMatch.groupValues[1]) else emptyMap()
            val head = if (attrMatch != null) stmt.substring(0, attrMatch.range.first).trim() else stmt

            val op = if (head.contains("->")) "->" else if (head.contains("--")) "--" else null
            if (op != null) {
                val chain = head.split(op).map { it.trim().trim('"') }.filter { it.isNotEmpty() }
                if (chain.size >= 2) {
                    val ids = chain.map { regNode(it, emptyMap()) }
                    val lbl = attrs["label"]?.replace("\\n", " ")?.trim().orEmpty()
                    val dashed = attrs["style"]?.lowercase()?.let { it.contains("dashed") || it.contains("dotted") } == true
                    for (k in 0 until ids.lastIndex) {
                        edges += GEdge(ids[k], ids[k + 1], lbl, dashed, directed || op == "->")
                    }
                }
            } else if (head.matches(Regex("""^"?[A-Za-z0-9_\u4E00-\u9FFF-]+"?$"""))) {
                regNode(head, attrs)
            }
        }
    }

    private fun parseDotAttrs(raw: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        Regex("""([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(?:"([^"]*)"|([^\s,\]]+))""").findAll(raw).forEach { m ->
            out[m.groupValues[1].lowercase()] = m.groupValues[2].ifEmpty { m.groupValues[3] }
        }
        return out
    }

    /** 确定性分层拓扑布局（支持环路容错），为每个节点算出不重叠坐标与画布尺寸。 */
    private fun layoutFlow(
        rawNodes: List<GNode>,
        edges: List<GEdge>,
        subgraphs: List<Subgraph>,
        dir: Direction,
    ): Result.Flow {
        val adj = LinkedHashMap<String, MutableList<String>>()
        val indeg = LinkedHashMap<String, Int>()
        rawNodes.forEach {
            adj[it.id] = mutableListOf()
            indeg[it.id] = 0
        }
        edges.forEach { e ->
            if (e.from in adj && e.to in adj && e.from != e.to) {
                adj[e.from]!!.add(e.to)
                indeg[e.to] = (indeg[e.to] ?: 0) + 1
            }
        }

        // Kahn 拓扑分层；遇到环路时按剩余节点入度最小继续推进
        val layer = LinkedHashMap<String, Int>()
        val remaining = rawNodes.map { it.id }.toMutableList()
        val curIndeg = indeg.toMutableMap()
        val queue = ArrayDeque<String>()
        remaining.filter { (curIndeg[it] ?: 0) == 0 }.forEach { queue.addLast(it); layer[it] = 0 }

        while (layer.size < rawNodes.size) {
            if (queue.isEmpty()) {
                val pick = remaining.firstOrNull { it !in layer } ?: break
                layer[pick] = (layer.values.maxOrNull() ?: 0)
                queue.addLast(pick)
            }
            while (queue.isNotEmpty()) {
                val u = queue.removeFirst()
                val lu = layer[u] ?: 0
                for (v in adj[u].orEmpty()) {
                    if (v in layer) continue
                    val nextD = (curIndeg[v] ?: 1) - 1
                    curIndeg[v] = nextD
                    if (nextD <= 0) {
                        layer[v] = lu + 1
                        queue.addLast(v)
                    }
                }
            }
        }

        val groups = rawNodes.groupBy { layer[it.id] ?: 0 }.toSortedMap()
        val gapMain = if (dir == Direction.LR) 42f else 38f
        val gapCross = 24f
        val pad = 24f

        fun measureNode(n: GNode): Pair<Float, Float> {
            if (n.shape == NodeShape.DOT) return 24f to 24f
            var units = 0f
            for (ch in n.label) units += if (ch.code in 0x4E00..0x9FFF) 1.7f else 1f
            val w = (units * 9f + 26f).coerceIn(58f, 160f)
            val h = when (n.shape) {
                NodeShape.DIAMOND -> 46f
                NodeShape.CIRCLE -> w.coerceIn(48f, 76f)
                else -> 36f
            }
            return w to h
        }

        val sized = rawNodes.associate { n ->
            val (w, h) = measureNode(n)
            n.id to n.copy(w = w, h = h)
        }

        val placed = ArrayList<GNode>(rawNodes.size)
        var mainCursor = pad
        var maxCross = 0f

        for ((_, list) in groups) {
            val items = list.map { sized[it.id]!! }
            val crossTotal = items.sumOf { (if (dir == Direction.LR) it.h else it.w).toDouble() }.toFloat() +
                gapCross * (items.size - 1).coerceAtLeast(0)
            if (crossTotal > maxCross) maxCross = crossTotal
        }

        for ((_, list) in groups) {
            val items = list.map { sized[it.id]!! }
            val bandThickness = items.maxOf { if (dir == Direction.LR) it.w else it.h }
            val crossTotal = items.sumOf { (if (dir == Direction.LR) it.h else it.w).toDouble() }.toFloat() +
                gapCross * (items.size - 1).coerceAtLeast(0)
            var crossCursor = pad + (maxCross - crossTotal) / 2f
            for (item in items) {
                val nx: Float
                val ny: Float
                if (dir == Direction.LR) {
                    nx = mainCursor + bandThickness / 2f
                    ny = crossCursor + item.h / 2f
                    crossCursor += item.h + gapCross
                } else {
                    nx = crossCursor + item.w / 2f
                    ny = mainCursor + bandThickness / 2f
                    crossCursor += item.w + gapCross
                }
                placed += item.copy(x = nx, y = ny)
            }
            mainCursor += bandThickness + gapMain
        }

        val mainEnd = (mainCursor - gapMain + pad).coerceAtLeast(120f)
        val crossEnd = (maxCross + pad * 2f).coerceAtLeast(120f)
        val canvasW = if (dir == Direction.LR) mainEnd else crossEnd
        val canvasH = if (dir == Direction.LR) crossEnd else mainEnd
        return Result.Flow(placed, edges, subgraphs, dir, canvasW, canvasH)
    }
}
