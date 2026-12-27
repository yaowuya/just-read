# Baseline

## Snapshot

以下验收日志与样本仅在本机 `artifacts/qa-2436b07/` 下保留，不随 Git 提交。

- HEAD: `2436b07e025aa9a62c34135468bd255aa8cbb51e`
- Branch: `feature/legado-md3-reader`
- Working-tree fingerprint: 初始 `git status --porcelain` 空，Git tree `38ac39e60035fa392f04652e58d8e9bebd1fc45b`。仅新增本次审查目录和忽略的设备证据。
- Scope/config fingerprints: 对象与规模（`logs/source.json`）。`app/src/main` 9d63ddc、测试 8015ac9、Gradle 31a0881、规范 61ab78e。
- Environment: Windows / JDK 17.0.16 / Gradle 9.3.1 / AGP 9.1.0；MuMu 8，Android 15 x86_64，1080×1920、480 dpi，360×640 dp，初始字号 1.0，系统浅色。
- Captured at: 2026-12-28 05:34 +08:00。

## Observable Compatibility Contracts

| Contract | Current behavior | Source/test evidence | Consumers/impact |
| --- | --- | --- | --- |
| 状态和写入 | 仓库串行提交，成功写索引再发布；正文独立，未更改的书源不重写 | LibraryRepository.kt:1134、LibraryStore.kt:45 | 书架、进度、媒体共用 |
| 阅读 | 按章、段和原文 UTF-16 偏移恢复；旧版本可能使用净化后偏移 | ChapterText.kt:11、ReaderScreen.kt:314、基线 cb24ca0 ReaderScreen.kt:479 | 续读、搜索、书签 |
| 文件 | 系统目录授权、不申请全盘权限，选中预览后才入库，5 份 / 32 MiB | BookDirectoryPage.kt:94、ImportScreen.kt:113 | 读者可取消 |
| 网络和隐私 | 用户发起才请求，严格的来源、公网和 TLS 边界 | SourceQueries.kt:49、SourceHttp.kt、SourceRuleTest | 不使用生产站点做回归 |
| 版本及外观 | `com.yaowuya.justread.debug` 0.4.0（6），手动纸色和日夜分开，原版安装指纹不变 | 交付 APK SHA-256 `1ffbf90cb1f3f4dec6d156bf3e4c254a83ce9121bf54a4df44b097562f1bd1ba` | 未重新安装、不清空模拟器 |

## Existing Test Baseline

- Command: `bash gradlew --offline --no-build-cache --rerun-tasks --continue --max-workers=1 --no-parallel -Pkotlin.compiler.execution.strategy=in-process '-Dorg.gradle.jvmargs=-Xmx1792m -XX:ActiveProcessorCount=3 -Dfile.encoding=UTF-8' --console=plain :app:test :app:check :app:lintDebug :app:lintRelease :app:assembleDebug :app:assembleRelease`
- Environment: JDK 17，原工程默认只注册 `testDebugUnitTest`。用一次性 init 脚本开启 Release 单测后另跑 `:app:testReleaseUnitTest`，不改工程配置。
- Exit code: 0（两次）
- Results: Debug 与 Release 各 `passed=465, failed=0, skipped=0, xfailed=0, xpassed=0, errors=0`，两套各 62 类、方法完全相同；独立用例 465，非 930。106 个默认任务全部执行。
- Warnings/background errors: Debug Lint 6 警告 3 提示，Release 12 警告 3 提示；均无 error/fatal。含平台 EXIF、目标 SDK、依赖版本、图标及 Compose 提示。临时汇总脚本初次误认为默认有 Release 单测，核对任务后独立启用并重新核算。无自动化失败被忽略。
- Freshness: fresh。重建 APK 与实际验收包逐条解压比较仅 `META-INF/version-control-info.textproto` 不同。

## Command Safety Ledger

| Command | Definition inspected | Class | Declared outputs | Result |
| --- | --- | --- | --- | --- |
| 上述 Gradle 全量命令 | wrapper、settings.gradle.kts、app/build.gradle.kts | SAFE | 本地 build/cache、`logs/gradle-all.log` | PASS |
| `bash gradlew --offline --no-build-cache --max-workers=1 --no-parallel -Pkotlin.compiler.execution.strategy=in-process '-Dorg.gradle.jvmargs=-Xmx1792m -XX:ActiveProcessorCount=3 -Dfile.encoding=UTF-8' --console=plain -I artifacts/qa-2436b07/work/release-tests.gradle :app:testReleaseUnitTest` | init 仅启用 Release 测试 | SAFE | `logs/release-extra.log`、测试汇总（`logs/test-summary.json`） | PASS |
| `python -I -X utf8 artifacts/qa-2436b07/work/qa.py` 加受限场景参数 | 只允许 QA8 的指定包和系统文件选择器 | SAFE | 隔离样本和 UI 证据 | 按场景分开报告，非产品代码写入 |
| `python -I -X utf8 artifacts/qa-2436b07/work/probe.py host01` | 本地 JUnit 类路径 + 临时 JVM，单独临时索引 | SAFE | `perf/host01.txt` | PASS，包含故障复现但不是修复通过 |
| `connectedAndroidTest` | 会安装和影响其他已连接设备，`app/src/androidTest` 不存在 | UNSAFE | 不执行 | SKIPPED，无现有设备测试源，不以此声称原生全覆盖 |
| `python -I -X utf8 artifacts/qa-2436b07/work/mark_inputs.py` | 仅创建、校验专用标注样本，推送前检查目标不存在 | SAFE | QA8 的 ReplaysQA28 | PASS，结束时已撤去测试标注 B 并重验导出 |
| `python -I -X utf8 artifacts/qa-2436b07/work/media_probe.py` | 实际对象与临时内存通道，无设备故障注入 | SAFE | `perf/media-probe.txt` | PASS，错误分支的组件对照 |
| `display.py`、`overlap.py` | 校验 QA8，临时修改显示参数，finally 还原 | SAFE | 截图、`logs/display.json` | PASS，首次发现页位置不同导致回到桌面，保护停止，重新启动后复测 |
| `audio_control.py`、长静音轨对照 | 自制静音输入，无外站 | SAFE | `logs/audio-*.json` | 完成采样，倍率现象单列 MR-F016 |
| `measure.py run01 cold`、限定包的滑动与快速重开、`stability.py`、`metrics.py` | 强停目标测试进程、应用级 gfxinfo、只读诊断及计算 | SAFE | `perf/` 与 `logs/` | PASS，退出原因、帧统计和重开位置已核对 |
| `contact.py`、`check.py`、`fp.mjs ledger module-review-check` | 本地拼图、归档及工作区一致性核查 | SAFE | 本次评审目录、截图对照与日志 | 见最后进度事件 |

## Evidence Gaps

- `CANNOT_VERIFY`：真实站点和远程订阅、真实语音合成、真实耳机、公开证书版、物理设备与所有 OS 版本。未获外部接口或试验硬件，不发送个人书库和凭证。模拟器测量不等于真机基准。
