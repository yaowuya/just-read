# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## 项目与规范

只看书是单模块 `:app` 的原生 Android 阅读器（Kotlin、Jetpack Compose、Material 3）。它用本机书库和用户导入的书源，不需要 Flutter、网页运行时或自建后端。[README](README.md) 说明使用路径、兼容范围和构建前提；[移植与架构](docs/port/implementation.md) 记录跨模块取舍。

- **修改 `app/`**：按 [项目代码规范](fp-docs/settings/code-standards.md) 的适用范围检查。运行 FeaturePilot 工作流时从 [清单](fp-docs/manifest.md) 定位相关配置。
- **界面**：按 README 指向的当前方案 B 设计和 [原生客户端设置](fp-docs/settings/frontend.md) 做设备验证。`docs/zhikanshu-plan-b/` 是可能含书源配置的本地对照稿，不是构建输入；`artifacts/` 是本机交付物。
- **代码定位**：有 `.codegraph/` 时先用 `codegraph_explore` 看符号和调用链；无索引时直接查源码。仓库不要求建立索引才能构建。

## 构建与验证

使用 JDK 17、Android SDK Platform 37、Build Tools 36.0.0。通过 `ANDROID_HOME` 或本机 `local.properties` 指定 SDK。以下命令从仓库根目录运行；Git Bash、Linux 和 macOS 用 `./gradlew` 替代 `.\gradlew.bat`。首次构建需要下载依赖，缓存齐全后可加 `--offline`。

构建 Debug APK：

```powershell
.\gradlew.bat :app:assembleDebug
```

运行全部 JVM 单元测试：

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

只运行一个测试方法（筛选整个类时去掉最后的方法名）：

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "app.justread.data.LibraryStoreTest.failedRuleWritePreservesLastCommittedState"
```

检查 Release Lint 并构建 Release APK：

```powershell
.\gradlew.bat :app:lintRelease :app:assembleRelease
```

Debug APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。将 `$serial` 设为选定 Android 设备或 MuMu 实例的序列号，安装后从设备桌面启动：

```powershell
adb -s $serial install -r app/build/outputs/apk/debug/app-debug.apk
```

Debug（`com.yaowuya.justread.debug`）与 Release（`com.yaowuya.justread`）的数据互相隔离。Release APK 在 `app/build/outputs/apk/release/app-release.apk`，默认用调试证书签名，仅供试装。空库测试使用独立的干净应用数据；升级测试保留原数据并使用同包名、同签名的 APK。`app/src/test/` 是本地 JUnit 套件，不能代替原生界面验证。

## 关键调用链

以下 Kotlin 路径相对 `app/src/main/java/app/justread/`。

- **应用与界面状态**：`JustReadApplication` 持有应用级 `LibraryRepository`；`MainActivity` 将 `LibraryViewModel` 交给 `ui/JustReadRoot.kt`。根 `NavHost` 管理页面导航，`ShellScreen` 承载书架、发现、我的；书架和发现共用搜书页。页面通过 `collectAsStateWithLifecycle()` 订阅书库 `StateFlow`，ViewModel 管理搜索、导入预览和恢复等暂态。
- **书库**：`data/LibraryRepository.kt` 串行提交写入，落盘成功后发布 `LibrarySnapshot`。`LibraryStore` 以应用私有目录下的 `library.json` 为提交点；书源变更先写备用槽，再原子切换索引。记录阅读位置不重写整包书源，正文独立按章存放。只有索引不存在才初始化空库；解析失败保留旧数据。旧版归档样本只在测试资源中。
- **外观与阅读器**：`LibraryFile.appearance` 默认跟随系统，也可固定为白天或夜晚；旧版固定外观一次性迁回跟随系统，不改 `ReaderSettings.theme` 的纸色。`ui/reader/ReaderScreen.kt` 管理章节与位置，`reader/Paginator.kt` 依据测量结果切片，`ui/reader/ReaderText.kt` 在测量、Canvas 绘制和文字命中间复用 `StaticLayout`。进度保存章节、段落和 UTF-16 偏移，重排后从锚点定位而不是持久化页码。改动清理或替换规则时，区分显示文本偏移和标注使用的原文偏移。
- **搜索与换源**：搜索草稿只筛在架书；提交后由 `LibraryViewModel` 和仓库按范围查询。`data/SearchAccumulator.kt` 的 `SearchPage` 保留每页结果和未完成来源，继续时只查原范围内仍启用的剩余来源；空范围不扩大到全部。换源由 `SourceChangeSession` 查找候选，`data/SourceChange.kt` 与 `data/EditionMatch.kt` 负责计划和章节匹配，单书与批量共用仓库提交逻辑，写入前复核原章和来源身份。
- **书源与网络**：`data/SourceQueries.kt` 串起搜索、目录和正文；`source/RuleEngine.kt` 解释规则，`source/SourceHttp.kt` 集中处理有界网络请求及来源、公网地址、重定向和 TLS 检查；规则脚本在受限 Rhino 中执行。`SearchAccumulatorTest`、`SourceChangeTest`、`SourceRuleTest` 使用受控结果或内联样本，不依赖真实书源站点。
- **导入与备份**：TXT/EPUB 通过 Android 文件选择器进入 `importing/` 解析，确认预览后才写入书库。`data/BackupCodec.kt` 解码原生备份，`ReadPilotBackup` 兼容旧 Flutter v1（明文及加密），`BackupValidation` 检查引用。书源、订阅定义分别导出，不在本地书备份中。RuleSub 的自动更新标记仅为元数据，实际获取由用户发起；WebDAV 只保存配置。
