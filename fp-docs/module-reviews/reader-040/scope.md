# Scope

## Targets

| Target | Type | Resolution evidence | Included behavior |
| --- | --- | --- | --- |
| `app/src/main/java/app/justread/` | 原生 :app 模块 | `MainActivity → JustReadRoot → ShellScreen / ReaderScreen` | 0.4.0 的书库、阅读、搜索与发现、订阅、导入、导出、备份、媒体及直接依赖；重点对比从 cb24ca0 到 2436b07 的迁移 |
| `app/src/test/` | 模块的完整 JVM 测试 | Debug、Release 单元测试任务 | 全集、不限定测试类，核对失败、跳过及变体差异 |

## Direct Integration Points

| Integration | Relation to target | Current-source proof | In-scope reason |
| --- | --- | --- | --- |
| `LibraryViewModel`、`LibraryRepository`、`LibraryStore` | 状态、提交与磁盘 | `LibraryViewModel.kt:109`、`LibraryRepository.kt:1134`、`LibraryStore.kt:45` | 阅读锚点、足迹、书源与媒体进度共用快照 |
| `ReaderScreen`、`ChapterText`、`ReaderText`、`Paginator` | 交互、排版、生命周期 | `ReaderScreen.kt:306`、`ChapterText.kt:11` | 点击、滑动、自动翻页、滚动和显示偏移 |
| 系统文件选择器、语音、MediaPlayer | 平台回调 | `ImportScreen.kt:77`、`LocalMediaPage.kt:39`、`AudioPlayer.kt:76` | 提供方取消、媒体释放、授权边界 |
| `app/build.gradle.kts`、Manifest | 身份、签名、API | `app/build.gradle.kts:13` | 核对真实交付包，区分 Debug 与 Release |

## Review Dimensions

- 结构合理性、实测性能、读写一致性、兼容性、权限与资源释放、触控可达性、阅读连续性、用户可见反馈、自动化覆盖。

## Exclusions

- 不评估网页设计原型和参考工程内部实现；不替换产品架构、不修改源代码或现有测试，不将模拟器数据外推至实体机。

## Fact Precedence

1. 当前源码及本轮安全命令输出。
2. 用户要求与现有行为约定。
3. 测试与当前配置。
4. 可复核的项目事实。
5. CodeGraph 和旧材料仅用于导航。没有独立 issue 编号，以 `docs/port/legado-md3.md` 为功能对照。

## Allowed Write Paths

- Review artifacts: `fp-docs/module-reviews/reader-040/**`；本机设备证据和运行脚本仅放 `artifacts/qa-2436b07/`，构建输出沿用 Gradle 的忽略目录。
- Finding-authorized tests: none
- Finding-authorized production paths: none

## Protected Paths

- 所有产品源文件、现有测试、工程配置、原交付 APK 与其他模拟器数据。只允许在专用 QA8 的测试应用中做普通用户操作，不访问或清除真实书库。

## External-System Authorization

| System | Allowed action | Authorization evidence | Otherwise |
| --- | --- | --- | --- |
| MuMu 8 · JustRead-QA-040 | 仅用隔离样本和既有安装，通过 UI 验收、测量与恢复设置 | 用户要求真实模拟用户；实例为本项目创建的独立环境 | 不切换其他实例 |
| 远程站点、云盘、代码托管 | none | 未授权外发或远程写入 | not-run |
