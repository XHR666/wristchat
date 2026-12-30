# CHANGELOG

## 2026-12-30 · v0.8.37(授权发布)
- 版本:versionCode 77 / versionName 0.8.37
- 底部悬浮输入胶囊与圆屏无切角：`ChatScreen` 主体由 `Column` 改为 `Box` 叠层，消息列表铺满圆屏并预留底部安全 `contentPadding`，彻底消除底部输入栏左右两侧黑块；`RoundInsets` 新增按圆方程精确求解胶囊半圆端帽最远点的 `floatingPillWidth`，改用整屏真实屏径计算悬浮输入胶囊宽度并适当收窄上浮，避免圆屏底弧切角
- 思考内容独立全圆屏阅读弹窗：`ThinkSheetMode` 将已完成消息的思考过程改为点击弹出全圆屏 `CompactDialog`（支持表冠滚动、弧形滚动条与一键复制），彻底根除 `reverseLayout = true` 倒序列表原位展开时「先向上顶、再下跳」及多帧 `scrollBy` 过冲跳到上一条消息的问题；流式生成期间仍保留消息上方实时小窗
- LaTeX 超采样笔画锐度恢复：`FormulaInk` 新增纯 Alpha 通道对比度锐化查找表（`boostAlpha` / `applyAlphaSharpen`），在保留 2× 超采样防中括号细上钩丢线与透明背景零噪点的前提下，将下采样摊薄的细笔画峰值不透明度恢复至全亮并保持彩字 RGB 不变
- 冷启动滑页、会话与余额加载提速：`SessionStore` 新增 2 KB 头部前缀快读（`parseBriefHeaderPrefix`）与 `(文件名, mtime, size)` 级 `SessionBriefCache`，`ChatViewModel` 在加载当前会话后立即后台预填摘要且 `SessionsScreen` 取消 `delay(200)` 人为等待；`BalanceViewModel` 新增非敏感余额持久化快照（`BalanceSnapshot`）实现余额页冷启动 0ms 秒显并辅以后台更新提示，`BalanceRepository` 改为并发拉取官方余额与平台实时用量；`CenterFocusMath.movedVertically` 在水平翻页纵坐标不变时直接早退跳过卡片重算，`HomePager` 错峰延后并在低优先级后台线程预热字体，`AppLog.i` 改为单线程异步写盘避免阻塞主线程
- 导出前绝对路径确认弹窗：新增 `ExportTarget` 统一确认文案与 `MediaStore` 写入目录，「导出会话」与「导出日志到 Download」点击后均先弹出确认/取消弹窗并明确展示目标绝对路径（`/storage/emulated/0/Download/WristChat/<日期>/…`）
- 门禁:./check.sh --offline --rerun-tasks ⇒ 121 通过 / 0 失败 / 0 跳过（退出码 0，结果 XML 晚于 `app/build.gradle.kts` 及全部源码；改前 v0.8.36 为 115 / 0 / 0；隔离副本 7 组变异自证 M39–M45 期望红集 == 实际红集）
- 未验:真机（手表端悬浮输入胶囊尺寸、思考阅读弹窗体验、LaTeX 锐度观感、冷启动/更新后滑页与会话/余额首屏耗时及导出确认交互）

## 2026-12-30 · v0.8.36(授权发布)
- 版本:versionCode 76 / versionName 0.8.36
- 行内 LaTeX 基线精确对齐与 2× 超采样抗锯齿：`RichText` 改用 `TeXFormula.TeXIconBuilder` 直接构建公式图标，行内公式启用 `STYLE_TEXT`（块级保持 `STYLE_DISPLAY`）并去除 `0.18×字号` 冗余留白；新增 `FormulaInk.baselinePx` 与 `alignInlineMetrics` 及自定义 `BaselineAlignedFormulaSpan` 替代系统 `ImageSpan`，使行内数学公式按真实基线与同行中英文对齐而不压低文字；所有常规与中等尺寸公式启用 2× 超采样抗锯齿下采样（超大公式自动回退 1× 防 OOM）、关闭小字号 TrueType hinting 并启用亚像素/线性文本标志，同时预留 ≥3px 上下安全留白，消除中括号与伸缩定界符薄上钩丢线或贴顶裁切；`SpannedTextBlock` 补齐轻微行距留白
- 动作菜单与单选框解耦及消息气泡长按菜单：新增 `UiSemantics`（`ActionGlyph` / `ActionItem` / `UiActions`）、`ActionRows` 与 `WActionSheet`，会话长按菜单改用带语义矢量图标（编辑 / 危险红删除）的动作行替代原先误用的单选圆圈；`CompactRows` 升级为圆角卡片单选行（矢量勾选徽章 + 细环指示），`WConfirm` 与 `WSpec.Confirm` 支持危险操作语义红按钮；聊天消息气泡（含 `TextView` 富文本）新增统一长按动作菜单，支持「复制纯文本」「复制原 Markdown」及「复制思考过程」，并在 AI 回复底部提供「复制 / 已复制」胶囊标签
- 全界面 UI/UX 精致化重构与缺陷修复：扩展 `WristColors` 亮/暗/AMOLED 三主题语义色（`surfaceAlt`、`danger`、`warning`、`warningBg`、`success`）并提升亮色提示文字对比度至 WCAG AA；全应用顶栏与操作栏统一为圆形矢量图标按钮（`SmallIconAction`）与胶囊文字按钮（`SmallPillAction`），聊天页「新会话」由 `⟳` 改为 `＋` 消除与刷新图标歧义，会话页补齐「新建会话」按钮与当前激活会话高亮徽章（`当前`）；消息气泡采用非对称尾角（兼容左右互换），思考过程卡片升级为带左侧强调条的折叠胶囊；`WCard`/`WToggle` 统一图标徽章与右向指示箭头；修复 `BalanceScreen`/`BalanceViewModel` 卡片重复显示标题前缀问题并重塑余额主卡与高峰/空闲状态条；修复 `LockScreen`/`LockPad` 密码圆点逻辑相反问题（已输入实心、未输入空心）；替换设置页存储警告条与全屏输入错误提示中写死的暗色色值
- 门禁:./check.sh --offline --rerun-tasks ⇒ 115 通过 / 0 失败 / 0 跳过（退出码 0，结果 XML 晚于 `app/build.gradle.kts` 及全部源码；改前 v0.8.35 为 110 / 0 / 0；隔离副本 6 组变异自证 M33–M38 期望红集 == 实际红集）
- 未验:真机（手表端行内公式基线观感、中括号/伸缩定界符渲染、三套主题 UI/UX 观感、长按菜单与锁屏交互）

## 2026-12-26 · v0.8.35(授权发布)
- 版本:versionCode 75 / versionName 0.8.35
- 冷启动与首次左右滑动优化：`WristChatApp` 延迟 5 秒执行旧包清理且仅在版本变更时于后台写入 `versionName` 避免主线程同步落盘；新增 `CenterFocusMath` 阈值过滤消除水平翻页每帧无效重绘；`HomePager` 在首帧稳定且空闲后再预创建邻页并在后台轻预热进程级单例 `Markwon` 与 `JLatexMath`；移除 `BalanceViewModel`/`SettingsViewModel` 构造期主动扫盘与请求（改为切入页按需刷新），将「关于」页已下载安装包扫描与赞助页二维码生成移出主线程
- 代码块复制按钮：多行围栏代码块自动拆分为独立可复制代码块，新增 `CodeBlockHeader` 规范标题（如 `HTML`、`PYTHON`、`代码`、`字符图`），在标题栏右侧新增一键「复制 / 已复制」按钮并与下方横向滚动解耦
- 手机同步日志下载与服务商联动：`SyncServer` 为 `/logs`、`/logs/all`、`/logs/app`、`/logs/crash`、`/logs/anr` 新增 `?download=1` 附件下载通道（携带 `Content-Disposition: attachment`，PIN 校验失败严格返回 `HTTP 403`），同步页「运行日志」与汇总页新增下载按钮并放宽同步日志读取上限至 100 KB；新增 `SyncProviderMeta` 使同步页下拉项与手表端一致显示 `（有 API Key）` 标注（绝不下发明文密钥），网页切换服务商实时联动 `API Base URL`、`API 路径`、模型列表提示与密钥状态提示，保存时同步校正全部 6 项任务默认模型
- 亮色主题滚动条修复与全界面滚底优化：新增 `RimScroll.palette(isLight)` 亮/暗分离配色并使滑块略宽于半透明底轨消除亮色主题下的边缘黑缝与锯齿感；`RimScroll.fromKnownSizes` 接入 `canScrollBackward`/`canScrollForward` 端点精确夹紧并在端点跳过 `holdArc` 死区；提升 `listBottomPad` 至 48% 屏高（≥96dp）、拆分余额页多卡合项与会话列表稳定 key、提高聊天页顶部安全留白、优化 `RotaryList`/`RotaryScroll`/`CompactDialog` 表冠串行累加消费与弹窗底部留白；新增 `SwipeBackMath` 方向门控防止左滑或斜向竖滑被右滑返回容器误抢
- 门禁:./check.sh --offline --rerun-tasks ⇒ 110 通过 / 0 失败 / 0 跳过（退出码 0，结果 XML 晚于 `app/build.gradle.kts` 及全部源码；改前 v0.8.34 为 105 / 0 / 0；隔离副本 5 组变异自证 M28–M32 期望红集 == 实际红集）
- 未验:真机（手表端冷启动与滑页手感、代码块复制交互、亮色主题滚动条观感、滚底手感及手机端日志下载/服务商联动）

## 2026-12-26 · v0.8.34(授权发布)
- 版本:versionCode 74 / versionName 0.8.34
- TikZ 与 TikZ-cd 渲染重构：`TikzSketch` 改用顺序路径状态机修复绝对坐标后 `++(dx,dy)` 游标漂移，新增 `\begin{scope}` 嵌套平移/缩放、正交拐角 `|-`/`-|`、正交投影 `(A |- B)`/`(A -| B)`、`to[out,in]`/`bend`、多段链式 `.. controls ..` 贝塞尔与 `plot[smooth]` 样条曲线，改用平衡花括号提取 `\node` 与路径内嵌 `node[midway, above/below/left/right, rotate, draw, circle]`（保留 `$E_{a1}$` → `Eₐ₁`、`ZnSO_4(aq)` → `ZnSO₄(aq)`），并按文字实测宽高动态扩展四边留白防裁切；修复 `LatexBodies.normalize` 误折 `\\[2em]`、`schemes()` 误删 `tikzcd` 内 `\arrow` 及 `replaceCe`/`replacePu` 遇 `\\` 误切数学状态的问题，清理 `\vspace`/`\hspace` 等纯排版命令，`TikzCd` 新增 `from=r-c, to=r-c` 与按列自适应宽度绘制
- 新增离线图表格式与 SVG 增强：新增 PGFPlots 3D 曲面/网格（`\addplot3`，支持双变量表达式、`view={az}{el}` 投影与深度排序高度伪彩）；扩展 Mermaid 支持 `gantt`（甘特图）、`classDiagram`（UML 类图）、`erDiagram`（ER 图）、`mindmap`（思维导图）、`timeline`（时间线）与 `xychart-beta`；SVG 跳过 `<defs>`/`<clipPath>`/`<mask>`/`<marker>` 模板图形并新增虚线、旋转变换与 `marker-end` 箭头
- 消除消息交界处滚动条抖动：新增 `RimScroll.fromKnownSizes`，`SmallScrollIndicator` 按条目稳定 key 缓存实测像素高度，解决跨短/长消息交界与 `contentPadding` 重叠区滑块跳变回弹问题
- 手机同步界面与文件上传升级：重设计分标签卡片式移动页面（快捷输入 / 技能与导入 / 对话与服务 / 运行日志 + 固定底部保存栏）；快捷输入拆为独立卡片支持单独编辑、排序、删除与新增；技能（多选 `.md`/`.txt`/`.zip`）与聊天记录（`.zip`/`.json`/`.txt`）支持直接调用手机系统文件管理器上传，并支持手机端查看、启停与删除已安装技能，HTTP 请求体上限提升至 8 MB
- 门禁:./check.sh --offline --rerun-tasks ⇒ 105 通过 / 0 失败 / 0 跳过（退出码 0，结果 XML 晚于 `app/build.gradle.kts` 及全部源码；改前 v0.8.33 为 100 / 0 / 0；隔离副本 5 组变异自证 M23–M27 期望红集 == 实际红集）
- 未验:真机（手表端 TikZ / 3D 曲面 / Mermaid 新增图表渲染、滚动条手感与手机端文件上传界面）

## 2026-12-26 · v0.8.33(授权发布)
- 版本:versionCode 73 / versionName 0.8.33
- 局域网手机同步超时修复：新增 `SyncNetwork` 局域网选址（优先 `ConnectivityManager` WiFi/以太网私有 IPv4，直接剔除 `rmnet*`/`ccmni*`/`pdp*`/`wwan*`/`seth_lte*`/`clat*`/`v4-*`/`dummy*` 等蜂窝与虚拟网卡及链路本地地址）；`SyncServer` 显式绑定 `0.0.0.0` 并将固定 2 线程池改为带 24 并发信号量的按需线程池（`soTimeout = 6s`、`tcpNoDelay = true`、缓冲读取与请求头长度上限、`/favicon.ico` 直接回 `204`、支持 `HEAD`），消除手机浏览器并发预连接阻塞超时；`SyncOverlay` 停留期间保持亮屏、主动申请 `TRANSPORT_WIFI` 网络并持有低延迟 `WifiLock`（退出即释放），服务启动与二维码生成移出主线程，增加网卡/多 IP 切换、刷新按钮、二维码白边留白与实时连接计数
- 全功能可用性修复：修复内置相册首次无权限打开无授权入口的问题（`GalleryPerm`）；快捷输入支持长按或清空删除（`QuickInputOps`）；在「偏好设置 → 网络」补齐「请求超时（秒）」与「User-Agent」项；长按会话卡片支持重命名与删除；`/new` 与 `/clear` 改为状态提示消除异步写入旧会话竞态；余额页新增 `RefreshGate` 单飞门控防并发刷新重复累加当日消费；记忆弹窗改用 `observeAsState` 与后台 IO 删除并补齐空态提示；离开聊天页或点输入框自动收起快捷面板；聊天导入单会话消息上限提升至 500 条
- 门禁:./check.sh --offline --rerun-tasks ⇒ 100 通过 / 0 失败 / 0 跳过（退出码 0，结果 XML 晚于 `app/build.gradle.kts` 及全部源码；改前 v0.8.32 为 97 / 0 / 0；隔离副本 4 组变异自证 M19–M22 期望红集 == 实际红集）
- 未验:真机（手表端局域网手机同步、WiFi 唤醒与全功能交互）

## 2026-12-26 · v0.8.32(授权发布)
- 版本:versionCode 72 / versionName 0.8.32
- 应用内更新下载修复：显式处理 `301/302/303/307/308` 重定向链、补齐 `User-Agent` 与 `Accept-Encoding: identity`、仅对 `api.github.com` 携带 `Accept: application/octet-stream`、新增 GitHub API 资产下载与 `.sha256` 双通道回退及 16 KB 流式哈希校验；修复首次断点续传误清残包、`HTTP 416` 死循环、`HTTP 200` 进度错位与无 `.sha256` 时未校验 `apkSize` 导致误装残包的问题；完整记录并展示下载失败具体原因
- 检查更新防重复弹窗：新增单飞状态门控（`UpdateFlowGate`），检查期间显示「正在检查更新…」并屏蔽重复点击，杜绝连点弹出多个确认框或并发写入同一安装包
- 运行日志查看修复：`LogViewerScreen` 对不含 `===` 分隔符的运行日志（`app.log`）改为按行倒序展示最新 150 条（修复旧版只截最旧 60 行看不到最新日志的问题），并收紧圆屏四周内边距
- 全功能可用性加固：修复设置页导入 `.zip`（Chatbox 备份）错走文本解析与主线程读写，`filesDir/import/` 支持 `.zip`；设置页缓存/会话/技能/记忆改用 `observeAsState` 实时刷新并移出主线程扫盘；切换非 DeepSeek 服务商自动联动切换默认模型、非 DeepSeek 接口屏蔽专属 `thinking`/`reasoning_effort` 字段并规范化 API 路径前导斜杠；手机同步与手表端统一 `systemPrompt`；字体大小选项改用浮点容差匹配；为缺少文件选择器/浏览器的系统及 `Crypto.decrypt` 密钥失效增加安全兜底
- 门禁:./check.sh --offline --rerun-tasks ⇒ 97 通过 / 0 失败 / 0 跳过（退出码 0，结果 XML 晚于 `app/build.gradle.kts` 及全部源码；改前 v0.8.31 为 93 / 0 / 0；隔离副本 4 组变异自证 M15–M18 期望红集 == 实际红集）
- 未验:真机（手表端应用内更新下载、多服务商请求与全功能交互）

## 2026-12-25 · v0.8.31(授权发布)
- 版本:versionCode 71 / versionName 0.8.31
- ASCII / Unicode 字符画与宽代码块：围栏 ASCII 框图、无围栏 Unicode 盒绘/块元素/盲文点阵及宽代码块拆成等宽不换行横滑块
- 横向滑动防误触翻页：升级 `PagerLock` + `PointerEventPass.Initial` + `onPreFling`/`onPostFling` 门控，拖宽表格、长公式与长图未到边缘时锁定外层翻页；表格纯文本单元格改用 Compose 原生 `Text`
- 11 种格式离线原生渲染：升级 `mhchem`（平衡/条件/电荷/沉淀与 `\pu`）、`chemfig`（芳香环内接圆、相对角/数字角与楔形键）、`TikZ`（箭头/虚线/填充/椭圆/圆弧/贝塞尔/命名坐标/`\foreach`）、`PGFPlots`（多系列/柱状图/散点图/网格/图例/隐式乘法）；新增 `TikZ-cd`、`CircuiTikZ`、`SVG`（含 `<path d>` 与深色主题对比度适配）、`Mermaid`（flowchart/sequence/state/pie）、`Graphviz DOT` 与 `Python`（`matplotlib`/`seaborn`/`plotly`）静态子集绘图预览
- 消除消息交界滚动卡顿：移除列表消息内 `BoxWithConstraints`，将富文本排版与公式/图表位图渲染移至后台线程并配合同步 LRU 缓存快读，为 `AndroidView(TextView)` 补齐 `onReset` 复用并增加纯文本快路径与 `contentType`
- 全界面圆屏适配与全圆弹窗：新增 `RoundInsets` 顶栏/底栏/全圆弹窗几何，弹窗改为铺满圆屏的全圆布局并复用表圈弧形滚动条（`RimArc`），修正聊天页、余额页、设置页、日志页、同步页、内置相册页与锁屏页的圆屏边距
- 耗电、长会话冷启动与代码清理：后台挂起 ANR 看门狗与心跳、合并为单一前台分钟对齐时钟、取消聊天页 3 秒轮询与相册 2 秒轮询（改为 `ContentObserver`）；聊天列表默认先渲染最新 30 条并自动向上分页、会话头写入 `msgCount` 摘要快读、所有剩余会话/标题/压缩磁盘写移至后台 IO、内存缓存解密后的敏感配置；修复同名技能导入覆盖旧文件、同毫秒多图命名碰撞与 `.zip` 先读文本缺陷，并完成全仓注释与文档合规清理
- 门禁:./check.sh --offline --rerun-tasks ⇒ 93 通过 / 0 失败 / 0 跳过（退出码 0，结果 XML 晚于 `app/build.gradle.kts` 及全部源码；改前 v0.8.30 为 85 / 0 / 0；隔离副本 8 组变异自证 M7–M14 期望红集 == 实际红集）
- 未验:真机（手表端多格式图表渲染、横滑锁翻页、滚动流畅度、全圆界面/弹窗与续航）

## 2026-12-20 · v0.8.30(授权发布)
- 版本:versionCode 70 / versionName 0.8.30
- 行内短 LaTeX 与前后文字同行混排：宽度不超出气泡可用宽度时嵌入 Markdown 段落内，不再强制独占一行；超宽公式与多行块级环境自动拆成可横向滑动块
- 修复 Markdown 穿插 LaTeX 导致公式不渲染或格式被拆断的问题：已完成消息不再被 `***`、金额 `$` 或转义 `\$` 截断；保留非 LaTeX 代码块与行内代码；修复表格单元格内 `$|x|$` 被竖线劈开及 `visibleSpaces` 破坏 `^`/`\left` 语法的问题
- 修复含中文且混合 Markdown / LaTeX 的方框渲染失败：支持任意层花括号嵌套的 `\boxed`/`\fbox`/`\framebox`/`\fcolorbox` 与 `tcolorbox`/`framed`/`mdframed` 环境，转为原生边框富文本方框递归渲染，同时支持普通公式顶层 `\text{中文}` 保字混排
- 长 LaTeX 与宽表格横向滑动新增翻页门控（`HorizontalScrollGate`）：未滑到对应端点或在同一次手势内发生过内部滚动时，拦截残余拖动与惯性，禁止穿透触发左右翻页
- 优化与清理：修复局域网手机同步按字符数读 UTF-8 请求体导致的中文超时、修复继续生成重连状态非主线程更新与自动标题计费模型错用、增加流式写盘快照与脏去重、增加日志写锁与 PIN 脱敏、补齐 HTTP 连接 `finally` 释放与公式位图缓存、余额页秒级刷新改为仅停留在当前页时运行；移除未使用的 `Core.kt.tmp`、`KatexWebView.kt` 与约 650 KB 废弃静态资源；清理仓库配置、文档与注释中的本机绝对路径与非规范表述
- 门禁:./check.sh --offline --rerun-tasks ⇒ 85 通过 / 0 失败 / 0 跳过（退出码 0，结果 XML 晚于 `app/build.gradle.kts` 及全部源码；改前 v0.8.29 为 80 / 0 / 0；隔离副本 6 组变异自证 M1–M6 期望红集 == 实际红集）
- 未验:真机（手表端行内公式混排、中文混合方框、长公式防误触翻页与手机同步）

## 2026-12-15 · v0.8.29(授权发布)
- 版本:versionCode 69 / versionName 0.8.29
- 去掉按位置来回改左右边距的做法。主界面不再收成一条，卡片不再左右跳
- 聊天、会话、余额、设置、日志恢复固定的左右留白
- 门禁:./check.sh --offline ⇒ 80 通过 / 0 失败 / 0 跳过（退出码 0，结果文件晚于界面源码和版本号。改前 v0.8.28 为 80 / 0 / 0）
- 未验:真机

## 2026-12-14 · v0.8.28(授权发布)
- 版本:versionCode 68 / versionName 0.8.28
- 长条按自己上下边里更靠近圆边的那一侧收宽度，中间仍用更宽的弦；内容宽度至少留 96dp
- 弹窗卡片的四角落在圆上
- 相册格子不再按每格位置来回收宽度；最后一行可以滚到屏幕中部
- 表冠震动按滑过约 48dp 且至少隔 120 毫秒打一下，不再走强度 2 的旧波形
- 可滚动弹窗的表冠每个事件都跟手，速度是设置列表的一半，方向与设置列表一致
- 点发送和点会话不再在主线程上读写整份会话；流式输出约 80 毫秒复制一次全文；已经贴底时不再锁住列表
- 输入框的窗口标志设在弹窗自己的窗口上
- 门禁:./check.sh ⇒ 80 通过 / 0 失败 / 0 跳过（退出码 0，结果文件晚于版本号和界面源码。改前 v0.8.27 为 80 / 0 / 0，本版断言加在原有用例里）
- 未验:真机上的冷启动、圆边、表冠震动和弹窗滑动

## 2026-12-12 · v0.8.27(授权发布)
- 版本:versionCode 67 / versionName 0.8.27
- 继续生成时显示已有内容加上新收到的一段；失败或中途断线留下较长的那段，并可以继续
- 普通发送中途断线也留下已经收到的字，不再只剩一句警告
- 已经收到正文之后不再重试，避免同一段回复拼两遍；空的数据行仍会重连
- 表格先拆开再画公式，单元格里的公式留在格子里
- 带节点的图把文字画出来；只有曲线的图仍用坐标框
- 键盘把输入框压矮时收掉底部留白，光标留在框里
- 继续生成的上下文用最新一次请求的 prompt，输出量和花费累加
- 门禁:./check.sh ⇒ 80 通过 / 0 失败 / 0 跳过（退出码 0，结果文件时间晚于测试源码；改前 v0.8.26 为 80 / 0 / 0，本版断言加在原有用例里）
- 未验:真机上的断线续写、表格公式、输入框和坐标图

## 2026-12-11 · v0.8.26(授权发布)
- 版本:versionCode 66 / versionName 0.8.26
- 表格单元格里的 Markdown 和公式按正文同一套规则画
- 弹窗表冠改在弹窗窗口上拦截，不再走系统滚轮的 64dp；方向与设置列表一致，一格 6 像素
- 输入页最后一行可以再往上滑进圆的宽处，「在此输入」左右多留一圈
- 设置密码只收 4 位数字
- 重连时界面每 1.5 秒对照磁盘补上已经写下的消息；空的流式片段不再把已经写下的字盖住
- 继续生成走官方 beta 前缀续写，带上已有思考内容，用时接着计，整行都能展开思考
- tikz 去掉 center 环境，节点文字不再带命令
- 门禁:./check.sh ⇒ 80 通过 / 0 失败 / 0 跳过（结果文件时间晚于测试源码，改前 v0.8.25 为 80 / 0 / 0，本版断言加在原有用例里）
- 未验:真机上的弹窗表冠、输入页圆边、断线后的消息和 tikz

## 2026-12-09 · v0.8.25(授权发布)
- 版本:versionCode 65 / versionName 0.8.25
- Markdown 表格单独排开，超出宽度可以左右滑动
- 公式里的普通空格改成强制空格，避免有的画出有的被吃掉
- 左右翻页在首帧之后就预创建邻页，松手后更快停住
- 长的 chemfig 按键长展开，不再挤在一块里重叠；可以左右滑动
- pgfplots 总是画出坐标框，smooth 用平滑曲线，siunitx 单位收成可读文字
- 弹窗表冠一格更短、间隔更疏
- tikz 代码块和 `\draw` / 矩形 / 网格会画出来，不再整段留成源码
- 门禁:./check.sh ⇒ 80 通过 / 0 失败 / 0 跳过（改前 v0.8.24 为 79 / 0 / 0）
- 未验:真机上的表格、公式空格、左右滑动、结构式、曲线和弹窗表冠

## 2026-12-07 · v0.8.24(授权发布)
- 版本:versionCode 64 / versionName 0.8.24
- chemfig 下标画低，键在字母前停住；反应方案里的箭头和 schemestop 不再露成源码
- `\verb` 按原样显示；中文 `\boxed` 画成带框文字
- 门禁:./check.sh ⇒ 79 通过 / 0 失败 / 0 跳过（判据已覆盖下标、方案和方框）
- 未验:真机上的结构式、反应方案和中文方框

## 2026-12-07 · v0.8.23(授权发布)
- 版本:versionCode 63 / versionName 0.8.23
- 公式字号改回上一版，不再抬到 52 像素
- chemfig 按分子本身的大小来画，带下标的基团和六元环不再留成大块空白
- 门禁:./check.sh ⇒ 79 通过 / 0 失败 / 0 跳过（与 v0.8.22 相同，判据已改成能抓住字号和空白图）
- 未验:真机上的公式字号和结构式

## 2026-12-07 · v0.8.22(授权发布)
- 版本:versionCode 62 / versionName 0.8.22
- 分数补上花括号并加高公式字号和留白，方框画失败时改画外框
- chemfig 画常见骨架，beamer 幻灯片收成正文，tikz 画折线、圆、节点和已有曲线
- 界面可开关 LaTeX、消息时间、聊天字体；常规可开关流式输出，并设置上下文条数和最大 Token
- 盖住的设置页和同步页不再抢走表冠
- 门禁:./check.sh ⇒ 79 通过 / 0 失败 / 0 跳过（改前 v0.8.21 为 75 / 0 / 0）
- 未验:真机上的公式、结构式、设置项和表冠

## 2026-12-07 · v0.8.21(授权发布)
- 版本:versionCode 61 / versionName 0.8.21
- 公式单独占一行，长公式保持字号并可以左右滑动
- 表格、单位命令和 tikzpicture 的结束符不再整段留成源码
- 弹窗先给底部按钮留高度，更新说明里的下载和取消不再被裁掉
- 门禁:./check.sh ⇒ 75 通过 / 0 失败 / 0 跳过（改前 v0.8.20 为 71 / 0 / 0）
- 未验:真机上的公式行、表格和更新弹窗

## 2026-12-06 · v0.8.20(授权发布)
- 版本:versionCode 60 / versionName 0.8.20
- `\section`、加粗和条目不再整段显示成源码；`\ce` 化学式收成下标后再交给公式库
- 公式库画失败前，会再去掉它不认识的命令、环境和汉字，避免整段退回纯文本
- pgfplots 只画 `coordinates` 和 `domain` 表达式这两类折线，不是完整的 pgfplots
- 密码键按圆屏缩小，四行落在圆内
- 门禁:./check.sh ⇒ 71 通过 / 0 失败 / 0 跳过（改前 v0.8.19 为 67 / 0 / 0）
- 未验:真机上的公式、折线图和密码键盘

## 2026-12-04 · v0.8.19(授权发布)
- 版本:versionCode 59 / versionName 0.8.19
- 左右滑动时页面带着内容移动，不再先变成黑屏再加载
- 邻页在当前页首帧之后预创建，避免第一次滑动才开始创建
- 门禁:./check.sh ⇒ 67 通过 / 0 失败 / 0 跳过
- 未验:真机左右滑动是否仍在冷启动时卡顿

## 2026-12-04 · v0.8.18(授权发布)
- 版本:versionCode 58 / versionName 0.8.18
- 去掉消息文字的软件层，发出的和回复的文字恢复显示
- 表冠震动不再使用手势开始常量，避免只震不滚
- 弹窗表冠 80 毫秒只滚一格、固定 12 像素
- 弹窗进度条按对话框自身大小画在内侧，不再撑到整屏
- 左右滑时只创建已经停稳的那一页，冷启动滑动不在按住时创建邻页
- 门禁:./check.sh ⇒ 67 通过 / 0 失败 / 0 跳过
- 未验:真机消息显示、表冠震动、弹窗滚动、进度条位置和冷启动滑动

## 2026-12-04 · v0.8.17(授权发布)
- 版本:versionCode 57 / versionName 0.8.17
- 右侧滚动指示的白条长度固定，不再随看见的条数变短、闪动
- 表冠震动改到滚动送进列表之后，避免只震不滚
- 弹窗进度条回到方框右侧；表冠一格大约一行，轴值过大时夹住
- 公式绘制会去掉对齐符，并改用软件层把公式图嵌进文字
- 门禁:./check.sh ⇒ 64 通过 / 0 失败 / 0 跳过
- 未验:真机白条、表冠震动、弹窗滚动和公式

## 2026-12-01 · v0.8.16(授权发布)
- 版本:versionCode 56 / versionName 0.8.16
- 搜索短句按出现位置留在思考里，引用标题不再挂在消息气泡下面
- 文档导言和代码围栏不再当公式显示；公式绘制失败时改为可读文本
- 矩阵换行的双反斜杠不再被收成一个
- 右侧滚动指示按条目位置计算，滚到一半不再整段熄灭
- 设置写入改为立即落盘并刷新当前页
- 切换主题只改颜色，不再重建界面退回设置列表
- 门禁:./check.sh ⇒ 63 通过 / 0 失败 / 0 跳过
- 未验:真机搜索位置、公式、滚动条和设置刷新

## 2026-11-30 · v0.8.15(授权发布)
- 版本:versionCode 55 / versionName 0.8.15
- 设置和余额卡片的缩放重新逐帧跟着滚动，不再一截一截地跳
- 回到前台或重新拿到焦点后，表冠监听会重新接上
- 流式输出时向上翻不再被拽回底部；滑回最底下才继续跟随
- 工具调用按出现时刻插在思考中间，收起时一起收起
- 收起思考时按倒序列表的反方向把标题拉回原位
- 右侧滚动指示加粗到 4dp，并避免下半段来回闪
- 快捷输入接在已有草稿后面
- 全屏输入按第一行的圆边留白，不再多推一截
- 日志和赞助从关于中拆出，放在设置最下面
- 门禁:./check.sh ⇒ 60 通过 / 0 失败 / 0 跳过
- 未验:真机卡片缩放、表冠恢复、流式上翻、思考收起、滚动条、快捷输入和输入框留白

## 2026-11-28 · v0.8.14(授权发布)
- 版本:versionCode 54 / versionName 0.8.14
- 收起思考时按标题原来的屏幕位置回拉，不再跳到消息末尾
- 思考框滑到边缘后，继续滑动交给整页
- 设置图标限制在 16dp 内，文字过长时截断
- 流式文字随每一行到达界面，不再等整段结束
- 公式在绘制前把连续反斜杠收成一个
- 关于里增加爱发电赞助二维码
- 安全里可在离开应用时遮住内容
- 恢复安装包所需的安装权限声明；下载中的取消会断开连接；已下载的包会重新扫描
- 门禁:./check.sh ⇒ 54 通过 / 0 失败 / 0 跳过
- 未验:真机收起思考、流式逐字、图标尺寸和赞助二维码

## 2026-11-28 · v0.8.13(授权发布)
- 版本:versionCode 53 / versionName 0.8.13
- 输入框避开圆边;快捷输入条目之间加分隔线
- 表冠停手后不再继续滑;弹窗有滚动条,表冠按行滚动
- 设置修改后当前页立即刷新;每个服务商单独保存密钥
- 常规改为启动新会话、自动压缩、自动滚动、表冠震动
- 连接失败按次数重连并显示次数;未完成的回复可以继续生成
- 流式输出先显示文字;公式多认几种环境
- 返回时按圆形移出;会话自检和运行日志分开
- 门禁:./check.sh ⇒ 51 通过 / 0 失败 / 0 跳过
- 未验:真机流式输出、公式、表冠震动、弹窗滚动和圆形返回

## 2026-11-28 · v0.8.12(授权发布)
- 版本:versionCode 52 / versionName 0.8.12
- 搜索和阅读链接分开声明,开着时这一轮使用 deepseek-flash;搜索步骤显示在回复上方
- 思考收起后保持当前这条消息的位置
- 去掉翻页时的整页缩放;会话读取和技能扫描延后
- 设置按偏好、助手、模型与服务、数据、关于重排;改完立即反映
- 按压效果铺满整张圆角卡片
- 更新提醒和离开应用后的回复完成通知不包含正文
- 门禁:./check.sh ⇒ 48 通过 / 0 失败 / 0 跳过
- 未验:真机搜索、思考收起、冷启动滑动和设置刷新

## 2026-11-28 · v0.8.11(授权发布)
- 版本:versionCode 51 / versionName 0.8.11
- 发给接口前整理消息顺序:去掉报错气泡和没有紧跟用户消息的助手回复,连续的用户消息合并成一条
- 压缩摘要放进 system,不再单独占一条
- 开启工具时回传 reasoning_content,并带回 server_tool_calls
- 右侧滚动指示改为贴边的 44° 短弧
- 同步 PIN 连续失败 5 次后锁定 5 分钟;日志不再写入对话框标题和异常原文
- 门禁:./check.sh ⇒ 45 通过 / 0 失败 / 0 跳过
- 未验:真机发送、滚动指示与同步锁定

## 2026-11-28 · v0.8.10(授权发布)
- 版本:versionCode 50 / versionName 0.8.10
- 页面边距退回标题行内缩,不再把内容收成中间一条
- 表冠向下转时,内容向下走
- 思考结束后默认收起;输出中在两条线之间滚动,可拉高并跟随,上滑后不再被拽回
- 流式增量里的 JSON 空值不再写成 null
- 公式画不出时改为可读文本;统计图显示为无法绘制
- 接入官方联网搜索与链接阅读
- 列表末项可以滚到靠近屏幕中线
- 版本与检查更新合成一处
- 右侧弧形滚动进度条
- 门禁:./check.sh ⇒ 39 通过 / 0 失败 / 0 跳过
- 未验:真机滚动、排版、流式输出与联网

## 2026-11-25 · v0.8.9(授权发布)
- 版本:versionCode 49 / versionName 0.8.9
- 圆屏内容边距:顶为直径的 12%,底为 8%,左右按顶边弦宽内缩
- 消息排版改为原生文本:Markdown 用 Markwon,闭合公式用 JLatexMath 嵌入;未闭合分隔符先按原文显示
- 回复改为流式输出;思考过程限制在 64dp 高的区域内滚动
- 打开会话直接停在最后一条
- 会话额度、缓存命中率、本应用累计消费改为计入每条消息上的花费
- 会话文件与附件合计超过 50MB 时提示清理,可关闭
- 去掉每条回复下的翻译入口
- 表冠:转动后唤醒列表;把表冠滚轮轴转换为旋转轴
- 门禁:./check.sh ⇒ 31 通过 / 0 失败 / 0 跳过
- 未验:手表上的滚动、排版、流式输出与金额

## 2026-10-19 · 测试门禁建设(v0.8.4 基础上,未发版)
### 新增
- `check.sh` + `app/src/test/.../EngineeringRulesTest.kt`:**11 条可失败判据**
  - LaTeX:A1 根号 / A2 分数 / A3 上标 / A4 希腊与运算符 / A5 整份文档脚手架必须消失 / A6 源码不得原样出现 / A7 hasMath 双向
  - 计费:P1 工作日高峰 / P2 工作日非高峰 / P3 法定节假日全天空闲 / P4 周末(含调休上班周末)空闲
- `AGENTS.md`(入口与验证说明)、本 CHANGELOG

### 修复(判据发现)
- `Latex.replaceBraced` 解析花括号参数时多跳一位:`\sqrt{2}` 输出 `√()2`、`\frac{1}{2}` 输出 `/12` → 已修为正确 `√(2)` / `(1)/(2)`

### 读数
- 改前:可失败判据 0 条;`check.sh` 不存在
- 改后:11 通过 / 0 失败;变异自证 M1/M2/M3 期望红集 == 实际红集;还原后红集 []
- 编译(debug+release):通过

### 未验
- 真机渲染效果未验(LaTeX 显示需在手表上确认)
- 全量门禁仅有本判据集(尚无 instrumented 测试 / lint 门禁)

## 2026-10-19 · 补充:发布构建修复(环境变更 + 既有缺陷)
- 现象:`gradle :app:assembleRelease` 失败,`validateSigningRelease` 报 keystore 不存在
- 归因:
  - ② **环境变更**:工作区目录调整后,本地 keystore 相对位置变化
  - ③ **既有缺陷**:本地 `keystore.properties` 写死了本机绝对路径(搬动即失效)
- 修复:`storeFile` 改为相对路径(本地 `keystore.properties` 已被 `.gitignore` 排除,不入库)
- 读数:`assembleRelease + assembleDebug` BUILD SUCCESSFUL;`./check.sh` 11 通过 / 0 失败
- 未验:无(密钥值未改动)

## 2026-10-19 · 第二批(部分交付;设置页改动已回滚待重做)
### 已改(代码+编译+判据通过;**真机未验**)
- 滚动条:改为"固定长度滑块 + 位置随进度移动"(修"从中间向两边扩张"的错误形态)
- 更新:启动时清理 `cacheDir/updates/*.apk`(装完不再保留已下载包)
- 会话余额自愈:`briefs()` 在 `totalCost<=0` 时从消息 cost 求和(修列表余额恒为 0 的老会话)
- 消息:新增"用户/智能体左右互换"设置;智能体气泡上限 175dp→200dp(一行显示更多字)
- 锁屏:键盘 64dp→46dp、外边距 24→8dp(修只显示 123、下面键看不到)

### 已回滚(未交付)
- 设置页"偏好设置"拉平、设置页底部留白、`rev` 刷新、主题页黑屏修复:编辑过程破坏了 `SettingsScreen.kt` 结构(行构建函数被误编成局部函数),**已 `git checkout` 还原**,待重做
- 归因:本次改动引入(编辑过程丢失收尾大括号)

### 未验
- 以上 5 项都只做了编译与判据验证,真机行为未验
- LaTeX 排版与长公式横向滚动、累计消费数值核对、逐行右起阅读尚未开始

## 2026-10-19 · 第三批(主题页 + 逐行右起阅读)
### 已改(编译+判据通过;真机未验)
- 主题页空白:根因 `themePrefRows()` 函数体为空(0 项列表)→ 已补"主题/显示大小"两项
- 逐行从右往左读:新增 `TextTransform.reversePerLine()`(按码点逐行倒序),仅对**不含公式**的消息生效;公式保持 LaTeX 顺序
- 判据新增 A8/A9/A10(倒序中文、行序不变、含公式不倒序),变异自证 M4 期望红集 == 实际红集

### 已证明
- `./check.sh` ⇒ 14 通过 / 0 失败
- 变异自证:M1/M2/M3/M4 全部 PASS,还原后红集 []
- `assembleRelease + assembleDebug` ⇒ BUILD SUCCESSFUL

### 未验 / 未做
- 真机未验(主题页渲染、倒序显示)
- LaTeX 排版与高度测量尚未开始
- 设置页最后一项留白与实时刷新尚未开始
- 累计消费数值:推断为流式响应未带 usage(未设 `stream_options.include_usage`)，待排查流式解析后修复
- 滚动条:已改为固定长度滑块沿边缘移动,但轨道未绘制;待加固定轨道

## 2026-10-19 · 第四批(KaTeX 接入 + 设置页 + 滚动条轨道 + 价格判据)
### 已改(编译+判据通过;真机未验)
- LaTeX:重新接入 KaTeX(透明背景/主题字色/JSON 转义),通过高度测量动态适配容器高度;1.8s 内测不到高度则自动退回原生可读文本;长公式支持横向滚动
- 设置页:两处列表底部 padding +40dp(最后一项完整可见),列表内容读取 `settings.rev`,改完设置当页立即刷新
- 滚动条:固定轨道(α0.20)+ 轨道内移动的滑块(α0.9)
- 计费核对:核对价格表与官方一致(USD 折算 CNY),问题不在单价;新增 `cost` 诊断日志(不含对话内容)与 P5 价格判据(谷 5.02 / 峰 10.04 / 峰谷 2 倍)

### 已证明
- `./check.sh` ⇒ 15 通过 / 0 失败
- 变异自证:M1..M5 全部 PASS,还原后红集 []
- `assembleRelease + assembleDebug` ⇒ BUILD SUCCESSFUL

### 未验
- 真机未验(KaTeX 是否真正渲染、高度是否正确、设置页刷新)
- 累计消费金额偏差仍需真机日志对照

## 2026-10-19 · v0.8.5(授权发布)
- 版本:versionCode 45 / versionName 0.8.5
- 门禁:./check.sh ⇒ 15 通过 / 0 失败
- 构建:assembleRelease ×1 + assembleDebug ×1 ⇒ BUILD SUCCESSFUL
- 内容:KaTeX 重接(高度测量+兜底)、设置页留白与即时刷新、滚动条固定轨道+滑块、价格判据 P5、cost 诊断日志
- 未验:真机渲染与设置页行为;累计消费金额偏差待日志对照

### 发布记录(v0.8.5-rc1)
- tag:v0.8.5(annotated) · GitHub prerelease v0.8.5-rc1 · 提交 41039a9
- 产物:release 2703751B / debug 26450377B;sha256 文件 103B/101B
- 发布后验证:GitHub API assets=4 全部 uploaded;下载端点第 1 次即 HTTP 206(无传播延迟);
  release APK sha256 = 2177e0f0…(本地与发布 sha256 文件一致)

## 2026-10-20 · 渲染修复 + 系统提示词 + 应用图标
### 已改(编译+判据通过;真机渲染未验)
- LaTeX(KaTeX):开启本地文件子资源访问选项,解决 Android 10+ 对本地字体/脚本子资源的默认拦截
- 原生兜底扩展:\vec/\overrightarrow/\bar/\overline/\hat/\dot/\ddot/\tilde(组合字符)、
  \triangle/\square/\ominus/\odot/\oplus/\otimes/角括号等;清理空上标 `^()` 残留
- 应用级系统提示词:设置→模型与对话→"系统提示词(应用级)",作为**第一条 system 消息**注入
- 应用图标:用 wristchat.jpg 生成 5 档密度 ic_launcher.png + 圆形 ic_launcher_round.png
### 参考
- KaTeX 官方 API 文档(katex.render/renderToString、throwOnError、字体相对路径 fonts/)
### 已证明
- ./check.sh ⇒ 17 通过 / 0 失败(新增 A11 向量/三角、A12 空上标)
- assembleRelease + assembleDebug ⇒ BUILD SUCCESSFUL;APK 内 mipmap ic_launcher 资源已更新
### 未验
- 真机 KaTeX 是否恢复渲染、Markdown 行内代码显示、系统提示词生效、图标在表盘/列表中显示

## 2026-10-20 · v0.8.6(授权发布)
- 版本:versionCode 46 / versionName 0.8.6
- 门禁:./check.sh ⇒ 17 通过 / 0 失败
- 构建:assembleRelease + assembleDebug ⇒ BUILD SUCCESSFUL
- 内容:KaTeX file:// 子资源授权、原生兜底符号扩展(向量/三角/圆圈运算符/空上标清理)、应用级系统提示词、应用图标替换
- 未验:真机渲染/系统提示词/图标显示

## 2026-10-20 · 滚动条改用 Wear 官方 PositionIndicator
### 调研
- 确认本项目依赖 wear-compose **1.4.1 已包含** `androidx.wear.compose.material.PositionIndicator`
### 改动
- ScreenScaffold:自绘滚动条 → `PositionIndicator(lazyListState, Modifier.fillMaxSize())`(短弧、自动淡入淡出、随滚动移动)
- 自绘 `SmallScrollIndicator` 暂留未调用(后续清理)
### 已证明
- ./check.sh ⇒ 17 通过 / 0 失败;assembleRelease + assembleDebug ⇒ BUILD SUCCESSFUL
### 未验
- 真机观感(官方组件的长度/位置是否符合预期)

## 2026-10-20 · v0.8.7(授权发布)
- 版本:versionCode 47 / versionName 0.8.7
- 门禁:./check.sh ⇒ 17 通过 / 0 失败
- 内容:滚动条改用 Wear 官方 PositionIndicator
- 未验:真机观感

## 2026-10-20 · KaTeX 稳定性加固(按排查建议逐条落实)
### 已改
1. `throwOnError:false` + `strict:false` + `errorColor`:错误公式显示红色源码,不再整块空白(此前已有 throwOnError,现补 strict/errorColor)
2. 改用 **官方 `renderMathInElement`(auto-render 扩展 0.16.11)** 替换自写分隔符解析;`ignoredTags` 排除 pre/code
3. `setLayerType(LAYER_TYPE_SOFTWARE, null)`:排除硬件加速合成层丢内容
4. `WebChromeClient.onConsoleMessage`:JS 错误记入 app.log(仅级别+行号+源文件名,**不记消息内容**)
5. 诊断:测高成功后记录 `katexNodes=N`(0 表示 KaTeX 未渲染、走了纯文本降级)
6. CSS 顺序核对:katex.min.css → katex.min.js → auto-render.min.js → marked.min.js ✓
### 已证明
- ./check.sh ⇒ 17 通过 / 0 失败;assembleRelease + assembleDebug ⇒ BUILD SUCCESSFUL
### 未验
- 真机:Rocket.Chat 式 CSS 细节、软件渲染下的观感

## 2026-10-20 · v0.8.8(授权发布)
- 版本:versionCode 48 / versionName 0.8.8
- 门禁:./check.sh ⇒ 17 通过 / 0 失败
- 内容:KaTeX 官方 auto-render + 软件渲染 + 控制台诊断(katexNodes/js-error)
- 未验:真机渲染与性能

## 2026-11-23 · 项目目录整理与构建环境复验
- 整理工作区目录并在 JDK 17 环境下重新验证单测与双包构建:
  - `./check.sh` ⇒ `判据: 17 通过 / 0 失败 / 0 跳过 (共 17)` + `PASS(退出码 0)`
  - `gradle :app:assembleRelease :app:assembleDebug` ⇒ `BUILD SUCCESSFUL`
  - `aapt2 dump badging` ⇒ versionCode=48 versionName=0.8.8;debug 26512378 B / release 2754332 B
- 未验:手表真机行为。
