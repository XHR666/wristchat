# CHANGELOG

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
- 表冠:转动后唤醒列表;在 OPPO 上把表冠滚轮轴转换为旋转轴
- 门禁:./check.sh ⇒ 31 通过 / 0 失败 / 0 跳过
- 未验:手表上的滚动、排版、流式输出与金额

## 2026-10-19 · 工程纪律落地(v0.8.4 基础上,未发版)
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
- 归因(R8 三分类):
  - ② **环境变更**:项目目录迁移到 `WatchProgram/WristChat/` 后,keystore 实际位置变了
  - ③ **既有缺陷**:`keystore.properties` 写死了本机绝对路径(搬动即失效)
- 修复:`storeFile` 改为相对 `app/` 的路径 `../../wristchat-keystore/wristchat-release.jks`(该文件已被 .gitignore,不入库)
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
- 归因(R8):**本次改动引入**(编辑脚本按缩进重建时丢失收尾大括号)

### 未验
- 以上 5 项都只做了编译与判据验证,真机行为未验
- item 1(LaTeX 美观排版+长公式横向滚动)、item 3①(累计消费数值)、item 7(逐行右起阅读)未开始,需先确认口径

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
- item 1 LaTeX 精美排版(待重接 KaTeX + 高度测量)未开始
- item 2② 设置页最后一项留白、2③ 设置页实时刷新 未做
- item 3① 累计消费数值:推断为**流式响应未带 usage**(未设 stream_options.include_usage)→ 单条 cost 只算到部分;需查流式解析后修
- item 4 滚动条:已改为固定长度滑块沿边缘移动,但**轨道未绘制**;待加固定轨道

## 2026-10-19 · 第四批(KaTeX 重接 + 设置页 + 滚动条轨道 + 价格判据)
### 已改(编译+判据通过;真机未验)
- item 1 LaTeX:重新接入 KaTeX(透明背景/主题字色/JSON 转义),**用 JS 测量内容高度**决定 WebView 高度;1.8s 内测不到高度则**自动退回原生可读文本**(绝不再空白);长公式 CSS `overflow-x:auto` 横向滚动
- item 2②:设置页两处列表底部 padding +40dp(最后一项完整可见)
- item 2③:列表内容读取 `settings.rev`,改完设置当页立即刷新
- item 4:滚动条=**固定轨道**(α0.20)+ 轨道内移动的滑块(α0.9)
- item 3①:更正我上一轮的推断(R8 留痕)——官方价格表与我们一致(USD 折算 CNY),问题不在单价;新增 `cost` 诊断日志(不含对话内容)与 P5 价格判据(谷 5.02 / 峰 10.04 / 峰谷 2 倍)

### 已证明
- `./check.sh` ⇒ 15 通过 / 0 失败
- 变异自证:M1..M5 全部 PASS,还原后红集 []
- `assembleRelease + assembleDebug` ⇒ BUILD SUCCESSFUL

### 未验
- 真机未验(KaTeX 是否真正渲染、高度是否正确、设置页刷新)
- item 3① 金额偏差仍需一次真机对照:导出日志里 `[cost]` 行 vs 平台"今日消费"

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
- 授权:用户当次明确授权("发布")

## 2026-10-20 · 渲染修复 + 系统提示词 + 应用图标
### 已改(编译+判据通过;真机渲染未验)
- LaTeX(WebView/KaTeX):开启 `allowFileAccessFromFileURLs` / `allowUniversalAccessFromFileURLs`(+allowFileAccess)
  —— Android 10+ 对 file:// 页面默认拦截子资源(JS/字体),这是"部分空白 + 退兜底"的最可能原因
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
### 调研(反编译参考应用)
- 用 jadx 反编译 CE版_微思应用商店_3.7.2.apk,定位到 `ScalingLazyListStateScrollInfoProvider`
  —— 即 Wear/Horologist 官方 PositionIndicator 的滚动信息提供器 → 参考应用用的是官方组件
- 确认本项目依赖 wear-compose **1.4.1 已包含**`androidx.wear.compose.material.PositionIndicator`
  (此前误判为"1.4.1 没有该组件")
### 改动
- ScreenScaffold:自绘滚动条 → `PositionIndicator(lazyListState, Modifier.fillMaxSize())`(短弧、自动淡入淡出、随滚动移动)
- 自绘 `SmallScrollIndicator` 暂留未调用(避免再次误删文件结构;后续清理)
### 已证明
- ./check.sh ⇒ 17 通过 / 0 失败;assembleRelease + assembleDebug ⇒ BUILD SUCCESSFUL
### 未验
- 真机观感(官方组件的长度/位置是否符合预期)

## 2026-10-20 · v0.8.7(授权发布)
- 版本:versionCode 47 / versionName 0.8.7
- 门禁:./check.sh ⇒ 17 通过 / 0 失败
- 内容:滚动条改用 Wear 官方 PositionIndicator(反编译确认参考应用同款)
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

## 2026-11-23 · 项目迁移(工作区分离)
- 迁移原因:用户要求把本项目工作文件从旧工作区 `/root/Desktop/DSHarea/WatchProgram/WristChat/` 分离,迁入桌面 `/root/Desktop/wrist/wrist-chat/`(仓库也在此目录下)。
- 迁移方式:同盘 `mv`(原子 rename,可逆);未删除用户其他项目(`DSHarea/WatchProgram/WristCalculator` 保持原样)。
- 迁移内容:`deepseek-watch/`(仓库,含 `.git`、65 提交、全部 tag)、`wristchat-keystore/`、`WristChat-work/`、`watchstore/`、`wristchat.jpg`;另将本项目研究用参考 APK 复制到 `reference-apks/`(原文件保留在 `DSHarea/Androidapk/`)。
- 环境变更(迁移时实测):原 JDK 路径 `/usr/lib/jvm/java-17-openjdk-arm64` 已不存在;现 JDK 17 位于 `/opt/jdk-17`(Temurin 17.0.21);可用 `source /opt/android-env.sh` 一次配置 JAVA_HOME/ANDROID_HOME/PATH。
- 迁移后验证(实测):
  - `./check.sh` ⇒ `判据: 17 通过 / 0 失败 / 0 跳过 (共 17)` + `PASS(退出码 0)`
  - 清理旧路径构建缓存后 `gradle :app:assembleRelease :app:assembleDebug` ⇒ `BUILD SUCCESSFUL in 1m 24s`
  - `aapt2 dump badging` ⇒ versionCode=48 versionName=0.8.8;debug 26512378 B / release 2754332 B(与迁移前归档一致)
  - 签名相对路径 `../../wristchat-keystore/wristchat-release.jks` 在新位置仍有效
- 同步更新:`AGENTS.md`(新项目根、JDK 路径、`/opt/android-env.sh`)。
- 未验证:手表真机行为(与迁移无关)。
