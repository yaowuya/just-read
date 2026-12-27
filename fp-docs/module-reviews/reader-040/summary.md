# Module Review Summary

**结论为可试用，暂缓正式发布。** `2436b07` 的两套构建与自动化都通过，MuMu 8 暴露了两项直接影响既有数据使用的问题。带净化规则的旧进度和书签可能错页，两份合法的重叠标注合并后会让整库无法导出。保留原有备份，勿将唯一副本作为覆盖目标。

[问题清单](review.md) · [证据与反证](waves.md)

本机证据目录为 `artifacts/qa-2436b07/`。下列截图、日志、脚本和样本路径相对此目录，仅供本机复验，不随 Git 发布。

验收入口（`README.md`） · 53 项设备记录（`acceptance.md`） · 性能原始数据（`perf/overview.json`）

## 架构判断

**保留单模块与仓库的串行提交入口，按职责拆开内部逻辑。** 当前 Kotlin 生产代码 134 文件、32582 行。文件统计（`logs/source.json`） 显示 LibraryViewModel 1013 行、LibraryRepository 1216 行、ReaderScreen 1473 行。需要关注的是导入、换源、媒体和阅读进度各自的写入时序与错误处理集中于少量对象。三个代表性例子如下。

| 关注点 | 当前行为和影响 | 建议的最小边界与复验 |
| --- | --- | --- |
| 导入与恢复 | UI 和仓库各有一套撞名判断，恢复校验只看单份输入。两个合法输入能组合出不可导出的书库 | 在 `data` 中用共享的导入及恢复计划计算接纳、跳过和原因。预览展示计划，提交时基于最新快照重算。新增不变量为每次成功恢复后都能再次导出并读回 |
| 阅读会话 | ReaderContent 同时管理章节装载、缓存、排版、命中、手势与计时。卷页和正文使用相同的加载文案，但定时规则不同 | 先分离章节跳转与计时状态，把正文、卷标题、加载、失败分开，Compose 只消费状态并分发事件。保留 StaticLayout 共享测量与命中机制。给位置语义加版本，验证跨版本、重排和同段多次命中 |
| 持久化与媒体 | VM 的两个无限队列按序接收请求，播放器将入队视为写入完成。仓库单文件原子替换仍有跨文件故障窗口 | 保留统一写锁和落盘后发布，将待写、已提交、失败分开。先按文档给媒体明确回执，再以实际排队时间决定是否合并写入。正文更新用新版本及索引切换，按提交结果清理旧文件 |

不建议现阶段拆多个 Gradle 模块、整体替换持久层或重新实现分页器。优先把可验证的恢复与定位约束写清，随问题收敛逐步拆分。类长与函数数量只用于定位维护成本，不能单独证明性能差。

## Standards

按 `cb24ca0...2436b07` 的独立规范审查保留三项，均为 Medium。跨页生成文本在第二页添加书签后判页仍落在第一页 [MR-F005](findings/MR-F005.md)。标记读完只更新状态，按事件筛选无记录 [MR-F001](findings/MR-F001.md)。计时结算与进度竞争同一完整索引的写入 [MR-F013](findings/MR-F013.md)。前两项是交互和数据一致性问题，第三项是资源成本，三项都不能直接等同于硬性规范违规。

专项复核依据 [P001–P007](../../settings/code-standards.md)。下表同时给出独立功能审查后补充的证据。

| 规范 | 复核结论 |
| --- | --- |
| P001 | 根页面和媒体页按生命周期读取库状态，持久化经 VM 和仓库。已查路径中未见组件直接写库 |
| P002 | QA8 夜间和恢复日间后，手选暖纸保持，见 135–143 和 AppearanceMigrationTest |
| P003 | 生产资源与默认空库检查通过。此前独立 Debug 空库、同包真实覆盖有记录。本轮未清库重测 |
| P004 | 索引成功后发布、书源分槽与损坏索引保护成立。MR-F011 涉及正文与索引跨文件边界；MR-F008 是界面去重过早。两者均未观察到仓库在索引写失败前发布新快照 |
| P005 | **存在旧数据兼容缺口**。旧显示偏移未经迁移直接作为原文偏移读入，具体证据归 MR-F003。当前新写入锚点和代理对边界已有单测，未存页码 |
| P006 | SearchAccumulatorTest 和 SearchResultsTest 覆盖暂停、剩余范围、合并与过滤。没有在生产站点做续搜 |
| P007 | 直接集成仍使用既有受限请求入口。SourceRuleTest、RequestPlannerTest 等使用受控样本，未测试实际重定向站点和线上证书 |

## Spec

独立功能对照同样三项。[功能对照第 31 行](../../../docs/port/legado-md3.md) 承诺保留旧位置，净化改变长度的旧记录可能发生偏移 [MR-F003](findings/MR-F003.md)，High。第 15 行提供自动翻页，进入卷标题后原有定时停止 [MR-F006](findings/MR-F006.md)，Medium。前台计时遵循原有写入次序，大库写入成本上升 [MR-F013](findings/MR-F013.md)，Medium。默认点击区、默认关闭音量接管和默认只读本章符合说明。

规范轴 3 项，最高为 Medium，涉及跨页书签、事件和写入成本。功能轴 3 项，最高为 High 的旧坐标兼容。两轴共享 MR-F013，不能相加作为问题总数。其余专项包括恢复、媒体、导航和性能的交叉复核，统一在下方列出。

## 设计验收

以[项目原生界面要求](../../settings/frontend.md)和[方案 B](../../../docs/port/design-comparison.md)为依据，检查四种组合，即 360 × 640 dp、同尺寸 1.30 字号、640 × 360 dp 横屏、960 × 540 dp 宽屏。未把早先 376 × 790 dp 设计采样的像素误差套用到本轮。

- **首先修正底部触控遮挡。** 实拍对照（`navigation.jpg`） 表明，大字号下首行菜单中心落在「发现」页签内，两次点击都意外跳页。横屏顶部看不到续读按钮。滑动可恢复访问，末项可完整滚出。建议先利用可用高度缩短卡片，避免为首屏操作和底栏分配同一触控区。
- **保留清晰的反馈。** 文件导入和记录（`library.jpg`） 对每个坏文件说明原因，成功项可以继续。相反，两个同名文件没有保留文件夹标识。恢复成功后也应报告冲突及处理结果，避免出现恢复成功和新备份错误两条互相干扰的信息。
- **阅读连续性优先于装饰。** 正文对照（`reading.jpg`） 展示错页和不结束的排版提示。昼夜与控件（`display.jpg`） 中暖纸 `#F6EED9`、自动夜读 `#20211F` 可往返，字号、按键和底栏可还原。四列模式长英文书名断行较碎，宽屏品牌在侧栏和页头重复，归为可用性建议。
- **回退和替代路径。** 无引擎有明确系统设置提示，坏漫画可跳页，坏音轨可另选。长图转屏后重置缩放，页号保留。媒体实拍（`media.jpg`） 和 操作反馈（`interaction.jpg`）。

## 性能实测

### 设备

MuMu 8，Android 15，2 核及 2 GiB 配置，x86_64，实际刷新约 60 Hz，Skia OpenGL。交付 Release，7 本本地测试书，系统字号 1.0，亮色，1080 × 1920，480 dpi。每轮只重置目标应用的图形统计。前后台与退出用实际系统事件，未清除应用数据或系统日志。

| 项目 | 结果 | 解读 |
| --- | --- | --- |
| 10 次进程冷启动 | `TotalTime` 中位 321 ms，P90 439 ms，182–601 ms | 逐次核对无存活进程和 COLD。早期独立两次为 1371、1154 ms，当时库量和宿主负载不同，单列。连续冷启可能受系统文件缓存影响，不等于首次安装或全部内容就绪 |
| 点击翻页 40 次 | 320 帧，0 卡顿，系统 P50/P90/P95/P99 均位于 5 ms 桶 | 第 180 章 1/8 与 6/8 间往返，每 5 次验页，最终正文像素一致。最近 120 帧按时间戳计算中位 2.676 ms，P95 4.360 ms |
| 横滑翻页 24 次 | 980 帧，0 卡顿，系统四个分位均为 5 ms 桶 | 1/8 与 5/8 间往返，每 4 次验页。最近 120 帧中位 2.701 ms，P95 4.206 ms。帧耗时不能当作手指输入到画面显示的总延迟 |
| 快速重开 6 轮 | 6 轮均回到目标页，退出后约 0.41–0.44 秒重开 | 没有复现同章旧位置覆盖。未人为阻塞队列，无法排除慢盘下重开遇到过期快照 |
| 进程 TOTAL PSS | 书架 108.6 MiB，打开 JR 180 为 114.6，40 次点翻后 119.6，返回 3 秒后 115.9 | 漫画放大 148.7 MiB、音频播放 144.2 MiB 来自先前独立场景。只记录时点，未据此认定峰值或泄漏 |
| 稳定性 | 05:34 至 06:44，目标包未记录崩溃或 ANR，11 次历史退出原因均为主动强停 | 1 次进度复验及 10 次冷启。结论限于本次日志窗口 |

冷启与点翻（`perf/run01/results.json`） · 点翻原始帧（`perf/run01/gfx.txt`） · 横滑和重开（`perf/swipes/result.json`） · 横滑原始帧（`perf/swipes/gfx.txt`） · 像素对照（`logs/viewport-diff.json`） · 稳定性（`logs/stability.json`）

### 主机上的可复现压力样本

Windows JDK 17，512 MiB JVM，2 个可用处理器，实际 Debug 类和独立临时数据。探针（`work/Probe.kt`） 与 输出（`perf/host01.txt`）。每档预热 4 次，索引写 21 次、规则映射 17 次、书源筛选 31 次。P95 取升序最近秩。没有与 0.3.0 同条件压测，不能判断版本增速或退化百分比。

| 仅改变一条足迹时长，每本 100 章 | 索引字节 | 写入中位 ms | P95 ms |
| --- | ---: | ---: | ---: |
| 1 本 | 8309 | 4.049 | 4.798 |
| 100 本 | 824933 | 9.106 | 10.883 |
| 500 本 | 4168933 | 30.085 | 40.755 |
| 1000 本 | 8348933 | 56.998 | 67.809 |

**建议先限制映射及预排内存，再减少重复索引提交，最后复用书源状态。**

1. 规则先 128 倍展开再删除的受控输入只占 3075 字节，输出一个字，实际保留 1585152 字节偏移数组。建议以总字节控制预排，保持锚点可往返，优先处理整章重算在界面线程的分支。
2. 大库仅改时长也要同步写约 8.35 MB 索引。书源文件未重写。保存位置另有整章读取，不能把上述数字当作整体保存时间。加测写锁等待、队列长度和每次离开阅读器的写入次数，再合并冗余提交。不得丢失退出进度或重复累计跨日时长。
3. 2 万个来源、100 条校验历史时筛选中位 6.674 ms、P95 9.436 ms，无历史为 3.698、7.927 ms。当前全部筛选也会逐来源查检测记录。一次汇总最新状态，普通查询跳过状态计算。这个结论只涉及计算量，无两万源 Android 卡顿证据。

## Scope Reconciliation

| Target/integration | Planned dimensions | Reviewed evidence | Result |
| --- | --- | --- | --- |
| 原生入口、书架、设置、目录、笔记 | 状态、导航、重排、外观 | 真实触摸与截图、行为对照、JVM | covered |
| 备份、正文、仓库、持久性 | 合并、失败原子性、数据升级 | 加密与明文实测、合成旧坐标、代码与 IO 探针。磁盘失败路径按静态证据处理 | partial |
| 本地漫画、音频、语音 | 进度、异常、前后台 | QA8、组件探针。中文离线引擎和真实声音未验 | partial |
| 书源、订阅、换源 | 范围、边界、效率 | 空态实测、受控单测、调用链，未接第三方服务 | partial |
| `app/src/test` 及构建 | 所有现有测试、两套 Lint 和产物 | 62 类 465 个独立方法，两变体相同，各 0 失败、0 错误、0 跳过 | covered |

## Wave Reconciliation

| Wave | Status | Findings/no-finding evidence | Verification |
| --- | --- | --- | --- |
| W01 | complete | MR-F015 | 多尺寸与实际触点 |
| W02 | complete | MR-F002、MR-F004、MR-F011 | 文件往返、异常、代码追踪 |
| W03 | complete | MR-F001、MR-F003、MR-F005、MR-F006 | 锚点探针及页面对照 |
| W04 | complete | MR-F007、MR-F008、MR-F009、MR-F010、MR-F016 | 媒体 UI、回调、时钟与组件对照 |
| W05 | complete | MR-F012、MR-F013、MR-F014 | JVM 定量样本及 MuMu 系统计数 |

## Finding Reconciliation

| State | Critical | High | Medium | Low | Exact IDs | Total |
| --- | ---: | ---: | ---: | ---: | --- | ---: |
| candidate | 0 | 0 | 0 | 0 | `none` | 0 |
| confirmed | 0 | 0 | 0 | 0 | `none` | 0 |
| awaiting-user-confirmation | 0 | 2 | 12 | 2 | MR-F001、MR-F002、MR-F003、MR-F004、MR-F005、MR-F006、MR-F007、MR-F008、MR-F009、MR-F010、MR-F011、MR-F012、MR-F013、MR-F014、MR-F015、MR-F016 | 16 |
| approved | 0 | 0 | 0 | 0 | `none` | 0 |
| fixed | 0 | 0 | 0 | 0 | `none` | 0 |
| rejected | 0 | 0 | 0 | 0 | `none` | 0 |
| blocked | 0 | 0 | 0 | 0 | `none` | 0 |

## Verification Commands

| Command | Safety | Result | Key evidence |
| --- | --- | --- | --- |
| 两条 Gradle 命令，完整参数见 [baseline.md](baseline.md) | SAFE | PASS | 默认 106 任务全部执行，Release 通过临时 init 脚本补跑，未改工程。Debug Lint 6 警告 3 提示，Release 12 警告 3 提示，两者无错误 |
| `git diff --check cb24ca0...HEAD` | SAFE | PASS | 96 文件，分支单提交 |
| `python -I -X utf8 artifacts/qa-2436b07/work/qa.py` 加 操作记录（`logs/steps.jsonl`） 中场景 | SAFE | FAIL | 53 项（`acceptance.md`） 含 42 通过、9 失败、1 项仅 MuMu 的异常、1 项缺语音未验。失败为产品观察结论，原始证据已保存 |
| `python -I -X utf8 artifacts/qa-2436b07/work/probe.py host01` 与 `python -I -X utf8 artifacts/qa-2436b07/work/media_probe.py` | SAFE | PASS | 复现断言成立，未执行修复测试 |
| `python -I -X utf8 artifacts/qa-2436b07/work/measure.py run01 cold`、`python -I -X utf8 artifacts/qa-2436b07/work/metrics.py` | SAFE | PASS | 冷启动、点击、另行横滑及重开结果，测量命令要求独立新输出目录 |
| `python -I -X utf8 artifacts/qa-2436b07/work/stability.py` | SAFE | PASS | 交付包、退出原因、系统设置复核 |
| `python -I -X utf8 artifacts/qa-2436b07/work/check.py` | SAFE | PASS | 归档用例、双构建 Lint、关键 UI 断言、193 份 PNG、191 份 XML、链接、Git 和 APK 指纹皆可核验 |
| `fp.mjs ledger module-review-check --workspace fp-docs/module-reviews/reader-040` | SAFE | PASS | VERIFYING 阶段核对 16 份问题记录，0 错误，可带待确认项结束 |
| `connectedAndroidTest` | UNSAFE | SKIPPED | 仓库没有 androidTest 源，未对其他实例批量安装 |

首次汇总误将未注册的 Release 单测当作执行结果。已单独运行并比较所有方法名。两变体 Lint 共同提示平台 EXIF、目标 API、Compose 参数与图标尺寸，另有 3 个状态装箱提示。Release 另有 6 条依赖新版提示。测试记录（`logs/test-summary.json`）。

## Changed and Protected Paths

| Path | Classification | Finding authorization | Disposition |
| --- | --- | --- | --- |
| `fp-docs/module-reviews/reader-040/` | review artifact | N/A | accepted |
| `artifacts/qa-2436b07/`、本地构建输出 | review artifact | N/A | accepted |
| `app/src/main`、`app/src/test`、构建配置、既有交付包 | protected | N/A | accepted，均未改动 |

## Awaiting Approval

- Exact IDs: MR-F001、MR-F002、MR-F003、MR-F004、MR-F005、MR-F006、MR-F007、MR-F008、MR-F009、MR-F010、MR-F011、MR-F012、MR-F013、MR-F014、MR-F015、MR-F016。
- Decisions: 如下，各项可独立决策。范围、具体回退与相邻回归详见对应文件。未获授权即保持现行为。

| 问题及证据级别 | 目前影响 | 建议行为与回退边界 |
| --- | --- | --- |
| [MR-F003](findings/MR-F003.md) 高 · 合成备份设备复现 | 旧进度、书签错页 | 给新坐标标记版本，旧值只在规则和引文可验证时转换一次，不确定时保留原值，避免二次迁移 |
| [MR-F004](findings/MR-F004.md) 高 · 设备复现 | 合并后整库无法导出 | 预检冲突，默认保留本机、列出待跳过项，已冲突由用户选择，保留原始备份和严格校验 |
| [MR-F001](findings/MR-F001.md) 中 · 设备 | 读完事件缺失 | 初次完读同事务追加一次，明确批量和撤销；可撤回追加逻辑 |
| [MR-F002](findings/MR-F002.md) 中 · 设备 | 同名预览误导 | 提示勾选顺序、文件夹和冲突，保留不覆盖策略 |
| [MR-F005](findings/MR-F005.md) 中 · 设备 | 新加书签判错页 | 在原文定位上附加可失效的显示落点，回退只读原文 |
| [MR-F006](findings/MR-F006.md) 中 · 设备 | 卷页阻断自动翻页 | 卷页单独计翻页周期，保持不计正文时长，可独立关闭 |
| [MR-F007](findings/MR-F007.md) 低 · 设备 | 漫画转屏失去放大位置 | 同页保留中心和适宽意图，仅改临时状态 |
| [MR-F008](findings/MR-F008.md) 中 · 组件 | 异步保存错误后不补交 | 用成功回执更新去重值，保留文档键 |
| [MR-F009](findings/MR-F009.md) 中 · 组件和静态 | 音频解码失败可能保存错误目标 | 定位失败回到可信进度，保留主动退出语义 |
| [MR-F010](findings/MR-F010.md) 中 · 组件和静态 | 目录未关闭时扣除连读额度 | 记录待续章，手动播放才续，选章优先 |
| [MR-F011](findings/MR-F011.md) 中 · 静态 | 特定写入失败留下新正文旧索引 | 版本化暂存和切换，保留旧路径可恢复 |
| [MR-F012](findings/MR-F012.md) 中 · 主机测量 | 中间偏移表放大 | 先做等价压缩与缓存字节预算，可回退算法 |
| [MR-F013](findings/MR-F013.md) 中 · 主机测量 | 大库小变更仍写全索引 | 同书同章合并冗余提交，保留退出时落盘和逐笔回退路径 |
| [MR-F014](findings/MR-F014.md) 低 · 主机测量 | 书源重复扫描 | 共用最新检测索引，保留查询范围与顺序 |
| [MR-F015](findings/MR-F015.md) 中 · 设备 | 书籍菜单误触底栏 | 调整短屏卡片高度和可点击视口，不改用户列数 |
| [MR-F016](findings/MR-F016.md) 中 · 设备现象 | MuMu 播放进度近两倍 | 先做实体机对照，未归因前保留系统原生倍率逻辑 |

## Completion Status

- State: `COMPLETE_WITH_AWAITING`
- Current HEAD: `2436b07e025aa9a62c34135468bd255aa8cbb51e`
- Current working tree fingerprint: `38ac39e60035fa392f04652e58d8e9bebd1fc45b`，已跟踪文件和暂存区与 HEAD 一致，新增未跟踪评审目录。本机忽略输出见上表。
- Rationale: 审查、场景执行及取证完成，所需构建与测试通过，产品验收有明确失败。所有修复仍待决策，未修改产品，也未将复现测试视为修复通过。

## CANNOT_VERIFY Claims

- 有规则的旧 APK 实际原地升级尚未重新执行。本轮证据来自合成旧坐标、实际恢复与新旧源码。未启用长度变换规则的同签名升级对照见前一轮记录（`artifacts/0.4.0-md3/README.md`）。无版本字段的数据可能来自旧版或本版，不能一律转换。
- 无物理机、真实耳机和离线中文语音引擎。没有验证语音引擎回调、音质和物理设备播放速度。MuMu 相对调速方向正确，但绝对值异常。
- 未验证真实外站、远程订阅、云端上传和独立发布签名。WebDAV 目前仅保存配置。未用真实数据制造磁盘满或重启故障，未验证所有系统版本、输入法和无障碍服务。

## Delivery Boundaries

本报告记录的是 `2436b07` 的验收快照。审查期间未提交或推送修改，未重发 APK，未修改业务代码或既有测试。专用 QA8 有合成书和本轮导出测试文件，冲突标注 B 已移除。正式验收建议先确认 MR-F003、MR-F004。当前未关联独立 issue，需求依据为用户要求与 [0.4.0 功能对照](../../../docs/port/legado-md3.md)。
