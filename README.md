# WristChat

面向圆屏及方屏安卓手表的轻量 AI 助手。

支持对接 DeepSeek、通义千问、智谱 GLM、Kimi、火山方舟及自定义 OpenAI 兼容服务，可查看 DeepSeek 账户余额与峰谷时段计费状态，并通过局域网手机浏览器远程调整参数。

> 本仓库不含任何密钥或 Token。API Key 仅在设备本地输入，经 Android Keystore（AES-GCM）加密保存；请求直连对应服务商 API。

## 功能

- **四页横滑**：`会话历史 | 聊天 | 余额 | 设置`，冷启动默认进入聊天页
- **聊天**
  - 全屏输入页：点击输入框唤起系统输入法，草稿自动落盘，支持剪贴板粘贴与图片附件
  - 多轮对话、流式输出、断线保留与继续生成、深度思考（思维链可折叠展开）
  - **Markdown + LaTeX 原生渲染**：Markwon + JLatexMath；短公式与前后文字同行混排，超宽公式与宽表格可横向滑动（未滑到两端时锁定页面左右翻页），支持含中文/Markdown/LaTeX 的方框、化学结构式与常见坐标草图
  - 快捷输入面板与斜杠命令：`/new` `/clear` `/remember` `/memories` `/forget` `/skills` `/on` `/off`
  - 长期记忆（function calling 自动维护并注入 `<memories>`）与上下文自动压缩
  - 对话详情：统计 tokens、缓存命中率、当前上下文占用与预估消费
- **余额页**：DeepSeek 余额查询、北京时间峰谷时段提示（工作日 9-12 / 14-18 为高峰，其余及法定节假日、周末为空闲）、今日用量与本应用累计消费
- **设置**：服务商与密钥管理、模型与对话参数、联网搜索/阅读、快捷输入、技能与记忆、会话导入导出、存储与缓存清理、GitHub Releases 自更新（含 SHA-256 校验）、局域网手机同步（二维码 + 4 位 PIN）、四位启动密码锁、主题与缩放、本地日志查看与导出
- **圆屏适配与表冠滚动**：适配圆屏安全区与方屏布局，支持表冠滚动、侧边滚动进度弧与顶部时间胶囊

## 页面结构

```text
[ 负一屏:会话 ]  ⇄  [ 聊天 ]  ⇄  [ 余额 ]  ⇄  [ 设置 ]
```

## 构建与测试

环境要求：JDK 17、Android SDK（`platforms;android-30` / `android-34`、`build-tools;34.0.0`）、Gradle 8.9（`gradle` 在 `PATH` 中，或通过 `GRADLE_BIN` 指定）。

```bash
export ANDROID_HOME=/path/to/android-sdk

# 运行单元测试门禁
./check.sh

# 构建 Debug APK
gradle :app:assembleDebug

# 构建 Release APK（需在仓库根放置本地 keystore.properties，已被 .gitignore 排除）
gradle :app:assembleRelease
```

输出位于 `app/build/outputs/apk/<variant>/app-<variant>.apk`，可通过 `adb install` 或系统侧载安装到手表。

## 隐私与安全

- 无账号体系、无云端同步服务器、无遥测；API Key、Token 与密码哈希仅在本地经 Android Keystore AES-GCM 加密保存
- 默认禁用明文流量（`usesCleartextTraffic="false"`）；局域网手机同步仅在进入同步页时临时启动、离开即停，并带 PIN 与错误锁定保护
- 自更新仅从配置的 GitHub Releases 下载 APK，提供 `.sha256` 时先校验哈希再交由系统安装器确认
- 本地日志会对密钥、Bearer 令牌与同步 PIN 进行脱敏处理

## License

MIT © 2026 wristchat contributors

第三方组件与许可：
- AndroidX / Jetpack Compose / Wear Compose（Apache-2.0）
- kotlinx-coroutines（Apache-2.0）
- Markwon（Apache-2.0）
- JLatexMath Android（GPL-2.0 with linking exception；字库 OFL / Knuth）
- ZXing core（Apache-2.0）
- CN Wear Overlay（Apache-2.0，[Star-ZER0/cnwearoverlay](https://github.com/Star-ZER0/cnwearoverlay)）
