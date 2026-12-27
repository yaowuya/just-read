# 只看书 0.3.0 · MuMu 优化与验收记录

2026-12-27，北京时间。基线是远端 `release/v0.3.0` 的 `a5b4a78`，拉取返回 `Already up to date`。本次是本地试装，不是一次新版本发布。下列 APK、对照图、原始记录和补丁都在本机 `artifacts/mumu-20261227/`，不随公开仓库分发。

[最终 APK](../../artifacts/mumu-20261227/just-read-0.3.0-mumu-release.apk) · [校验值](../../artifacts/mumu-20261227/SHA256SUMS.txt) · [设备证据目录](../../artifacts/mumu-20261227/) · [改动补丁](../../artifacts/mumu-20261227/changes.patch) · [工程复核与取舍](../../artifacts/mumu-20261227/logs/engineering.md)

## 用户路径验收

**结论：所列本地阅读路径通过。** 设备留在[最终 Release 的书架](../../artifacts/mumu-20261227/after/54-delivery.png)，保留 2 本自制样本、`Night` 分组、1 条摘记和 1 个书签，方便直接复核。独立 Debug 包用于空书架与大批量试读，已停止运行。两者数据隔离，未卸载或清空任何已有应用。

| 场景 | MuMu 实际操作与通过条件 | 证据 |
| --- | --- | --- |
| 首次使用（Debug） | 从空书架进入「导入本地书」，没有样书，三个入口均可见，底栏下不再浮出页脚文字。只选空白文件，无确认按钮，返回后重新进入能正常浏览。 | [空架对照](../../artifacts/mumu-20261227/empty.png) · [空文件](../../artifacts/mumu-20261227/after/debug-03-empty-file.png) |
| 混合导入（两包） | 先选空白 TXT，再选正常 TXT。旧版把正常书错误标成空白文件和 1 KB。现在预览对应 `JR_雾中渡口.txt`、3 章、12,624 字、34 KB，失败原因单列。关闭系统重选保留预览，明确点取消后书架仍为空。 | [预览和书名，左旧右新](../../artifacts/mumu-20261227/import-grid.png) · [取消未写库](../../artifacts/mumu-20261227/after/debug-06-not-committed.png) |
| 重复与新增（Release） | 再选同一本书，提示已存在；确认未新增。继续选择 `JR_海岸.epub`，解析出《海岸来信》和作者，确认只新增 1 本。打开正文可见 🛶，从 0% · 1/3 翻到 36% · 2/3。 | [重复提示](../../artifacts/mumu-20261227/after/20-mixed.png) · [确认回执](../../artifacts/mumu-20261227/after/22-duplicate.png) · [正文](../../artifacts/mumu-20261227/after/37-epub-read.png) |
| 选择上限（Debug） | 选 6 份文件被拒绝，不能入库；重选 5 份，解析 4 份、1 份空白，确认后书架从 1 本变 5 本。相同前缀的长书名两行后省略，独立更多按钮能准确选中番外，标完读后筛选只剩该书。 | [多选对照](../../artifacts/mumu-20261227/bulk-import.png) · [读完筛选](../../artifacts/mumu-20261227/after/debug-16-filter.png) |
| 选书与分组（Release） | 「未读」只显示新 EPUB；点更多置顶，再创建 `Night` 分组并移入。组内「在读」为空，切回全部，长按整理，全选只在 0 和 1 本间变化。切换列表、阅读、返回、恢复三列、重启后组内仍是 1 本。 | [分组与整理](../../artifacts/mumu-20261227/shelf-flow.png) · [组内空态](../../artifacts/mumu-20261227/after/32-filter-empty.png) · [重启](../../artifacts/mumu-20261227/after/49-group-restored.png) |
| 同章跳转后跨章（Release） | 第二章首页，书内查找 `220`，命中第 67/68 页，翻到 68/68 左滑，进入第三章 1/3。右滑回第二章末页，目录重选第二章回首页，右滑进入第一章 9/9。旧版两个方向都相反；最终包连续 3 轮一致。 | [左右对照](../../artifacts/mumu-20261227/directions.png) · [逐轮记录](../../artifacts/mumu-20261227/logs/edge.txt) |
| 排版和滚动（Release） | 第一章尾页字号 22→23，重排为 10/10，冷启后相同正文和页脚。恢复 22，选浅绿纸、改上下滚动，实际拖动进度从 9% 到 7%，切回分页为 8/9。 | [重排与滚动](../../artifacts/mumu-20261227/reading-flow.png) |
| 日夜与个人页（Release） | 从「我的 → 设置」改为夜晚再恢复跟随系统。EPUB 第二页在原图 `(12,640)` 从 `#E7ECE3` 变为 `#20211F`，再回到 `#E7ECE3`，原页截图去状态栏后恢复一致。 | [日夜对照](../../artifacts/mumu-20261227/themes.png) · [设置](../../artifacts/mumu-20261227/after/43-settings.png) |
| 搜索与记录（Release） | 输入 `JR` 未提交即命中在架 TXT，发现页无书源时给出入口。EPUB 添加书签，重启后「我的笔记」保留摘记与书签各 1 条，再点书签回到 36% · 2/3。 | [本地命中](../../artifacts/mumu-20261227/after/40-search.png) · [发现](../../artifacts/mumu-20261227/after/41-discovery.png) · [笔记](../../artifacts/mumu-20261227/after/51-notes.png) · [回跳](../../artifacts/mumu-20261227/after/53-restored.png) |
| 快速退出与长书（Debug） | 180 章 EPUB 预览 161,172 字。点击确认后设备端间隔 70 ms 发返回，再进导入页只显示选文件，重启共 6 本。倒序目录搜 `180`，打开末章后翻到 99% · 2/8；冷启续读原文和页码一致。间隔是输入指令的等待值，未插桩测量落盘结束时间。 | [长书验收](../../artifacts/mumu-20261227/large-book.png) · [重启前](../../artifacts/mumu-20261227/after/debug-24-late.png) · [重启后](../../artifacts/mumu-20261227/after/debug-25-resumed.png) |

## 安装包与环境

- 最终文件 25,982,635 字节，`com.yaowuya.justread`，0.3.0（5），Release，不允许调试。最低 API 26，目标 API 36，编译 API 37。使用项目默认的 Android Debug 证书，**不能直接覆盖独立发布证书签名的公开版**。不要为试装而清空已有书库。
- SHA-256 为 `fcd3fa91b8a223c91cdbcd6d9829eb21edce49d2f18d0cfdf301c02074a080c6`。构建输出、交付文件与 [MuMu 安装的 base.apk](../../artifacts/mumu-20261227/logs/after-installed.json) 相同。v2 验签、zipalign 和 ZIP 完整性通过，许可原文与仓库一致，资产清单不含验收书籍或书源包。[签名](../../artifacts/mumu-20261227/logs/release-signature.txt) · [包信息](../../artifacts/mumu-20261227/checks.json)
- MuMu 实例 7，Android 15（API 35）、x86_64，1080 × 1920，480 dpi，360 × 640 dp，系统字号 1.0。使用 ADB 点击、长按、滑动和返回，系统文件选择器导入本机生成的样本；没有向应用私有目录注入书库。测试时不修改系统密度、字号或动画设置。
- JDK 17 与仓库自带 Gradle Wrapper，离线、关闭构建缓存，执行 `:app:testDebugUnitTest :app:lintRelease :app:assembleRelease :app:assembleDebug`。43 组共 337 项测试，0 失败、0 错误、0 跳过。Release Lint 0 错误、10 警告、3 提示，包括目标 SDK、依赖版本、Modifier 参数、状态装箱、图标密度；本轮未更换依赖或 SDK。构建仍有编译器提示。[日志](../../artifacts/mumu-20261227/logs/build.log) · [JUnit XML](../../artifacts/mumu-20261227/logs/test-results.zip) · [Lint](../../artifacts/mumu-20261227/logs/lint-results-release.xml)

## 覆盖安装与性能对照

在没有安装只看书的 MuMu 上先安装改动前的 Release，导入三章 TXT，翻到第一章第 2/9 页，长按英文 `river`，保存摘记 `RiverUAT27`。保留书库，依次覆盖安装中间包、最终包，版本号相同。首装时间保持 02:11:26，最终包更新时间 02:47:20。点「继续阅读」恢复到相同正文和 `1% · 2/9`；从笔记点「回到原文」仍为该页。正文和摘记两组原图去掉顶部 85 px 后逐像素一致。[升级对照，左旧右新](../../artifacts/mumu-20261227/upgrade.png) · [首装](../../artifacts/mumu-20261227/logs/before-installed.json) · [操作输出](../../artifacts/mumu-20261227/logs/upgrade-flow.txt)

| 同一 MuMu、同一份单书库 | 改动前 | 最终包 | 读法 |
| --- | ---: | ---: | --- |
| 5 次进程冷启动 TotalTime 中位数 | 260 ms | 269 ms | 未测出启动提速。不是重启系统或首次安装计时 |
| 24 次翻页，帧时间 P50 / P90 / P95 / P99 | 5 / 8 / 12 / 19 ms | 5 / 7 / 8 / 18 ms | 本轮较慢帧缩短，不能外推所有设备 |
| `gfxinfo` 卡顿帧 | 1 / 192 | 1 / 192 | 同为 0.52% |
| 翻页后 PSS 单次快照 | 108,580 KB | 111,494 KB | 上升 2,914 KB，未证明节省内存，也不据此判定泄漏 |

冷启动每次 `force-stop` 后用 `am start -W` 读取 `COLD`。旧版 469、260、235、252、291 ms；最终版 507、458、246、262、269 ms。两次翻页均从同书第 2 页开始，先重置本应用 `gfxinfo`，向右侧点 6 次、左侧点 6 次，重复两轮，间隔约 0.55 秒，最后回到原页。[基线帧数据](../../artifacts/mumu-20261227/logs/before-gfx.txt) · [最终帧数据](../../artifacts/mumu-20261227/logs/after-gfx.txt) · [采样脚本](../../artifacts/mumu-20261227/work/measure.py)

### 多段 EPUB 的等待时间

中间包和最终包选择同一个超限 EPUB（XHTML 1,575,999 字节、15,007 段）。旧标签扫描方式最后一次尚未看到错误为 44.757 秒，47.897 秒首次观察到错误；复用单个 Matcher 后，第一次检查（2.249 秒）就已出现同一条结构上限提示。计时包括系统选择器返回和 UI 树读取，不是精确的解析器耗时，也不是正常 EPUB 的平均导入速度。超过节点上限仍拒绝入库。选择后立即按返回，再次进入能重新选文件，不再被前一批错误覆盖。[原采样](../../artifacts/mumu-20261227/logs/interim-epub.json) · [最终采样](../../artifacts/mumu-20261227/logs/after-epub.json) · [返回与拒绝对照](../../artifacts/mumu-20261227/epub-return.png)

### 算法对照，不是设备帧率

- 1,000 本在架书、100 组，每书一组。按相同输入对比，根书架对原始列表的读取次数从 201,000 降到 1,000，分桶后仍需处理组成员和排序。旧版计算从基线 Compose 页面抽出，移除了 `remember` 外壳，测的是一次数据变更后的重新计算，不是每一帧。
- 10,000 章本地书，末章单次进度读取从 30,000 降到 10,000。阅读器建立前缀和后，后续 500 次查询未再读取原始章长列表。网络书、无效长度和目录不全仍沿用原估算；已完读的书不创建索引。
- 本机 JDK 17 同一进程中交替测试，8 次预热、各计时 15 次，结果校验一致。最后一轮书架计算中位数为 3.749 → 0.754 ms；进度 500 次合计中位数为 18.287 → 0.113 ms（含一次建表）。是合成样本，不是 Android 端到端耗时。[运行代码](../../artifacts/mumu-20261227/work/Bench.kt) · [第一轮](../../artifacts/mumu-20261227/logs/jvm-bench.txt) · [最终轮](../../artifacts/mumu-20261227/logs/jvm-bench-final.txt)

## 复验入口与边界

- **回到真机交互**：打开 MuMu 当前的只看书，点「继续阅读」应到《海岸来信》2/3 页。回到书架，点 `Night` 可看分组，点「我的 → 笔记与书签」可从 `river` 摘记或《海岸来信》书签跳转。独立 `.debug` 应用内有 6 本试读书，与当前前台的 2 本书库不同。
- **复测混合导入**：从书架右上角进入「导入本地书」，长按选择 `JR_空白.txt`，再勾选 `JR_雾中渡口.txt`，查看预览，点「取消」即可不改书库。[8 份本机样本](../../artifacts/mumu-20261227/samples/) 留在项目和 MuMu 的 Download 中；`JR_delayed_error.epub` 与空白文件是故意制作的反例，不是可读书籍。
- **原始记录**：改动前 [32 张原图](../../artifacts/mumu-20261227/before/)，最终 [88 张原图](../../artifacts/mumu-20261227/after/)（Release 63 张，`debug-` 25 张），另存 18 张中间构建原图。图片旁的 XML 是 UI 层级，不是应用数据文件。[触控时间线](../../artifacts/mumu-20261227/logs/steps.jsonl) · [29 项关键断言](../../artifacts/mumu-20261227/logs/acceptance-checks.json) · [31 项补充断言](../../artifacts/mumu-20261227/logs/extra-checks.json) · [性能与样本摘要](../../artifacts/mumu-20261227/evidence.json) · [代码指纹](../../artifacts/mumu-20261227/logs/src-sha256.json) · [拉取记录](../../artifacts/mumu-20261227/logs/git-base.txt)。
- **稳定性**：检查时 `logcat` 的 crash 缓冲和 `am_crash` / `am_anr` 事件未找到两个测试包的崩溃或 ANR，退出历史只看到测试中主动停止。[运行时记录](../../artifacts/mumu-20261227/logs/runtime-check.json)。系统日志可能轮转，不代表所有环境都不会崩溃。
- **未覆盖**：未连接真实第三方书源或 WebDAV，未在公开证书版、实体手机、其他 Android 版本、平板、系统放大字号或 TalkBack 上验收；未强制模拟 Activity 在确认入库中重建。设备只验证本地阅读主路径，JVM 用例不等同于线上换源或网络兼容性验证。未替换线上 `v0.3.0` 公开 Release，也未更换独立发布密钥。

## 补充：统一包名后的 Release 打包与原地升级

为直接覆盖已部署的旧版 `justread-0.2.2-debug-f1e8846.apk`（`com.yaowuya.justread.debug`、`versionCode=4`、证书 `eea69711...8dbb8b5`）并保留全部数据，`app/build.gradle.kts` 已将 `defaultConfig.applicationId` 统一为 `com.yaowuya.justread.debug` 并移除 `debug` 的 `applicationIdSuffix`。`debug` 与 `release` 共用本机调试签名，后续只需递增 `versionCode` 即可高版本覆盖低版本。

- 新构建产物：[just-read-0.3.0-debug-pkg-release.apk](../../artifacts/mumu-20261227/just-read-0.3.0-debug-pkg-release.apk)（25,982,643 字节 / 24.78 MiB，非调试 Release，SHA-256 `7f5772ef9acf9118f53a9a4261dc07e0c1173cfcd73410a959fc8da7cbdc9eb1`），与 `app/build/outputs/apk/release/app-release.apk` 一致；v2 验签、`zipalign -c -P 16 4`、ZIP CRC 与许可原文比对均通过。[校验值](../../artifacts/mumu-20261227/just-read-0.3.0-debug-pkg-release.apk.sha256)
- 构建与检查：离线执行 `:app:testDebugUnitTest :app:lintRelease :app:assembleRelease :app:assembleDebug` 成功（3m 18s）；337 项单测 0 失败（`debug` 未改动故为 `UP-TO-DATE`），Release Lint 0 错误、10 警告、3 提示。
- MuMu 原地升级：在已有 `com.yaowuya.justread.debug`（`0.3.0-debug`，`DEBUGGABLE`，6 本书，`firstInstallTime=2026-12-27 02:59:08`）上 `adb install -r` 后变为 `0.3.0`（去掉 `DEBUGGABLE`），`firstInstallTime` 不变，设备 `base.apk` 摘要一致。冷启后 6 本藏书和 `JR 180`（`180 / 180`、`99% · 2/8`）保持一致，`y ≥ 85` 区域与升级前 `debug-25-resumed.png` 逐像素一致，无崩溃记录。[书架截图](../../artifacts/mumu-20261227/unified/01-shelf.png) · [正文截图](../../artifacts/mumu-20261227/unified/02-resume.png)
- 验证边界：与 `0.2.2-debug-f1e8846.apk`（`versionCode=4`）的兼容性已通过包名、证书与 `versionCode`（`5 > 4`）静态核验，未另起空白实例实测 `4 → 5`。线上公开 Release `v0.3.0`（`com.yaowuya.justread`，独立发布证书 `5325cae8...`）保持未改动。
