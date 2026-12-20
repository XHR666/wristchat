# AGENTS.md — WristChat 开发与验证入口

## 项目结构
- `app/` — Android 应用（Jetpack Compose + Wear Compose + Material3，minSdk 30 / targetSdk 34，兼容圆屏与方屏）
- 纯逻辑可测模块：`data/RichDoc.kt`（Markdown + LaTeX + 富文本方框编排）、`data/LatexBodies.kt`、`data/MdTables.kt`、`data/StreamRender.kt`、`ui/HorizontalScrollGate.kt`、`data/Pricing.kt`、`data/SessionStore.kt`、`data/SyncServer.kt`、`ui/chat/Latex.kt`

## 验证（可失败单测门禁）
```bash
./check.sh --offline       # 执行 gradle :app:testDebugUnitTest，统计通过/失败数并返回真实退出码
```
- 单测位于 `app/src/test/java/io/github/xhr666/wristchat/EngineeringRulesTest.kt`，每条用例均应能在实现改坏时失败。
- 环境要求：JDK 17（`JAVA_HOME`）、Android SDK（`ANDROID_HOME`，含 build-tools 34 与 platforms 30/34）、`gradle` 在 `PATH` 中（或通过 `GRADLE_BIN` 指定）。
- 若宿主机需要覆写 `aapt2`，请配置在用户级 `~/.gradle/gradle.properties` 中，不要把本机绝对路径写进仓库的 `gradle.properties`。

## 构建
```bash
gradle --offline --console=plain :app:assembleRelease :app:assembleDebug
```
产物位于 `app/build/outputs/apk/<variant>/app-<variant>.apk`。正式签名配置通过本地 `keystore.properties` 提供（已在 `.gitignore` 中排除，禁止提交）。

## 协作约束
- 改动前先跑一次门禁并记录基线通过数；改完后确认退出码为 0 且测试结果 XML 时间晚于修改后的源码。
- 发布、打 tag、删除数据等不可逆操作需先获明确确认。
- 对外发布说明、文档与代码注释只写客观技术描述，不得包含本机绝对路径、密钥、临时凭据或个人对话原文。
