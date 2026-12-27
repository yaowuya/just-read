# FeaturePilot Project Code Standards

## Rules

下列规则只适用于 `app/` 原生 Android 模块。证据路径相对仓库根目录。行号用于定位，审查时以当前实现和测试为准。

### P001 — 界面按生命周期读取书库状态

- Rule ID: P001
- Applies to: appRoot `app/`，使用共享书库的 Compose 页面
- Rule: 通过 `LibraryViewModel` 获取书库状态，在页面中用 `collectAsStateWithLifecycle()` 订阅。将持久化修改交给已有仓库入口，不在组件中直接写书库文件。
- Evidence: `app/src/main/java/app/justread/ui/LibraryViewModel.kt:44-45` 暴露仓库状态。`app/src/main/java/app/justread/ui/JustReadRoot.kt:53` 和 `app/src/main/java/app/justread/ui/screens/ShellScreen.kt:102` 按生命周期订阅。

### P002 — 默认跟随系统，外观与纸色分开保存

- Rule ID: P002
- Applies to: appRoot `app/`，应用主题、阅读器和偏好恢复
- Rule: 外观默认跟随系统；用户在设置中明确选择白天或夜晚时固定该模式。手选阅读纸色单独保存且不被外观切换改写；默认开启「自动切换夜间纸色」，应用进入夜晚时临时使用夜读纸色、回到白天恢复手选纸色，关闭后始终使用手选纸色。升级时旧版固定外观一次性改为跟随系统，不把系统当下的明暗写成用户偏好。
- Evidence: `app/src/main/java/app/justread/ui/theme/Theme.kt:402-408` 按保存的外观决定应用明暗。`app/src/main/java/app/justread/domain/Models.kt:123-126` 定义 `autoNightPaper` 与 `displayedPaper`，`app/src/main/java/app/justread/domain/Models.kt:216-222` 在 `withAppearance` 中保留手选纸色并一次性迁移旧外观。`app/src/main/java/app/justread/ui/reader/ReaderScreen.kt:187` 按 `displayedPaper` 取纸色。`app/src/main/java/app/justread/ui/screens/SettingsScreen.kt:197-199` 与 `app/src/main/java/app/justread/ui/screens/SettingsScreen.kt:242-263` 提供「自动切换夜间纸色」与外观选项。`app/src/test/java/app/justread/PortRegressionTest.kt:60-79` 覆盖自动夜间纸色及关闭后固定纸色。

### P003 — 首次安装不注入样书

- Rule ID: P003
- Applies to: appRoot `app/`，启动、书库初始化、生产资源和测试样本
- Rule: 新安装直接进入空书架，不随 APK 分发示例书目或正文。旧版样本仅用于兼容性测试。覆盖安装不得为实现空书架而删除用户已有书目、进度或笔记。
- Evidence: `README.md:3` 明确区分新装和升级。`app/src/main/java/app/justread/data/LibraryStore.kt:24-32` 区分无索引与已有索引。`app/src/test/java/app/justread/data/FlowContractTest.kt:15-25` 检查默认状态和生产资源。

### P004 — 书库写入成功后才发布新状态

- Rule ID: P004
- Applies to: appRoot `app/`，书库索引和书源文件写入
- Rule: 由仓库串行提交书库变更，落盘成功后才更新可观察状态。书源变更先写非活动文件，再原子替换索引。失败时保留上次可读状态；读取损坏索引时报告错误，不以空库覆盖。
- Evidence: `app/src/main/java/app/justread/data/LibraryRepository.kt:914-920` 约束写入和发布次序。`app/src/main/java/app/justread/data/LibraryStore.kt:45-74` 处理文件切换。`app/src/test/java/app/justread/data/LibraryStoreTest.kt:36-45` 和 `app/src/test/java/app/justread/data/LibraryStoreTest.kt:82-86` 覆盖写失败与损坏索引。

### P005 — 阅读位置绑定原文，不绑定页码

- Rule ID: P005
- Applies to: appRoot `app/`，分页、滚动、重排和阅读位置保存
- Rule: 使用章节、段落和原文 UTF-16 偏移定位。换字号或重排后按锚点求页码。缩进不得写入原文，分页不得拆开 UTF-16 代理对。
- Evidence: `app/src/main/java/app/justread/reader/Paginator.kt:11-30` 定义正文切片和锚点。`app/src/main/java/app/justread/ui/reader/ReaderScreen.kt:379-383` 保存位置，`app/src/main/java/app/justread/ui/reader/ReaderScreen.kt:420-426` 重新定位。`app/src/test/java/app/justread/reader/ReaderContinuityTest.kt:22-28` 验证补充平面字符。

### P006 — 续搜只派发未完成且仍启用的书源

- Rule ID: P006
- Applies to: appRoot `app/`，书源检索、暂停、继续和结果聚合
- Rule: 在同一轮搜索的同一页内，已返回结果、空结果或失败的来源只计一次。停止时保留已收到的结果。继续时只查询原范围内未完成且仍启用的来源，不将空范围扩大到全部来源，不接收旧任务的迟到结果。
- Evidence: `app/src/main/java/app/justread/data/SearchAccumulator.kt:24-47` 维护未完成集合。`app/src/main/java/app/justread/ui/LibraryViewModel.kt:640-698` 检查任务归属并处理停止和继续。`app/src/test/java/app/justread/data/SearchAccumulatorTest.kt:18-57` 覆盖空结果、失败、停用和同书多源合并。

### P007 — 书源请求不得绕过网络边界

- Rule ID: P007
- Applies to: appRoot `app/`，生产环境书源、目录、正文和封面请求
- Rule: 经受限传输层发送请求。检查目标及重定向的来源与公网地址，保留 TLS 证书校验，不允许 HTTPS 重定向降级为 HTTP。不得为解决个别站点不可用而放宽这些限制。
- Evidence: `app/src/main/java/app/justread/data/SourceQueries.kt:45-53` 和 `app/src/main/java/app/justread/data/SourceQueries.kt:137-138` 使用同源校验与统一请求入口。`app/src/main/java/app/justread/source/SourceHttp.kt:94-125` 校验来源、地址和重定向。`app/src/test/java/app/justread/source/SourceRuleTest.kt:348-349` 验证来源匹配。

## Rule Entry Format

新增规则沿用递增的 `Pxxx` 编号，逐条填写 `Rule ID`、`Applies to`、`Rule` 和 `Evidence`。只登记用户已确认的约束或多个独立实现、测试能共同证明的规则。
