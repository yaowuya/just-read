# 只看书 0.2.0 · 历史验证记录

> 此页记录 0.2.0 的测试现场，不是当前限制清单。0.2.1 已补齐订阅更新元数据、批量换源、选区标注等。当前验收请查阅 [0.2.1 验证](verification-0.2.1.md)、[迁移对照](migration.md)与[设计对比](design-comparison.md)。

2026-12-12 · [安装 APK](../../artifacts/just-read-0.2.0.apk) · [文件校验值](../../artifacts/SHA256SUMS.txt) · [测试分组和签名结果](../../artifacts/checks.json) · [架构与取舍](implementation.md)

## 安装包

| 字段 | 核验结果 |
| --- | --- |
| 应用 | 只看书，`com.yaowuya.justread`，0.2.0（2），单 APK，非 debuggable |
| 文件 | `just-read-0.2.0.apk`，36,727,330 字节（35.03 MiB） |
| APK SHA-256 | `4293a4b87c9cffa499921cb0d16c360676d41cd298d7d2eadba043ae0fb8d61b` |
| Android | minSdk 26，targetSdk 36，compileSdk 37。测试设备为 MuMu Android 15 / API 35，1080 × 1920、480 dpi（360 × 640 dp） |
| 签名 | Android Build Tools 36.0.0 的 apksigner 通过 v2 验签，zipalign 与 ZIP 完整性检查通过。使用本机 Android Debug 证书，不是商店发布密钥。 |
| 构建 | 关闭构建缓存，在离线模式执行 clean、testDebugUnitTest、lintRelease、assembleRelease、assembleDebug，Gradle 正常退出。19 组 JVM 测试共 129 项，0 失败、0 错误、0 跳过。Release Lint 0 错误、1 条 OldTargetApi 警告（目标 API 36 而非 37）。编译日志另有部分 Kotlin/Compose 弃用与冗余调用提示。 |
| 安装 | 把交付目录内的 APK 直接覆盖安装到已有数据的 MuMu 实例。构建文件、交付文件、设备安装的 base APK 三者 SHA-256 一致。冷启动后仍有 8 本书、1,325 个书源和 9 章已保存的在线正文。 |

首次安装附带 7 本书，覆盖安装测试中的第 8 本来自实际书源检索。下面的截图来自同一台 MuMu；`delivered-` 与 `delivery-finish` 是交付 APK，其余来自本轮开发和独立 Debug 包验收，不是设计稿。未清除用户数据。

## 实际走过的路径

| 方案 B 范围 | 操作与观察 |
| --- | --- |
| B01–B03 书架 | 首次进入 7 本，切换网格和列表、按书名和最近阅读排序、在读和未读筛选、创建分组、给书分组、置顶、移出、撤销。撤销后书架和置顶均恢复。[首次书架](../../artifacts/screenshots/fresh-shelf.png) · [交付版书架](../../artifacts/screenshots/delivery-finish.png) |
| B04–B05 搜书与详情 | 局部搜索只选择一个书源检索 `Alice`，最终包返回 4 个结果，报告 1/1 个来源、0 失败。《剑来》可查 1,317 项目录，只有目录时不进空白正文。[在线搜索](../../artifacts/screenshots/delivered-search.png) · [目录状态](../../artifacts/screenshots/delivered-metadata.png) |
| B06–B08 阅读与排版 | 实际打开《人间词话》《红楼梦》《西游记》《三国演义》，验证翻页、目录查找、刷新、字号变化和上下滚动。TXT 重启后保留第 2 页（段内偏移 134）；《红楼梦》滚动后重启保留偏移 129。跳到只有目录的第三回时提示不可读，返回后仍是第一回。[保留原位置](../../artifacts/screenshots/unavailable-archive.png) |
| B09–B10 换源 | 交付版在《红楼梦》的两份可读归档间双向切换，阅读页来源名和文字一起变更。108 项版本按原版 120 项计进度；121 项仅目录版本无正文切换按钮。章名不唯一、书目不一致、只有序号可匹配时的确认/拒绝走单元测试。[换源](../../artifacts/screenshots/delivered-switch.png) · [目录分母](../../artifacts/screenshots/delivered-108.png) |
| B11–B12 记录 | 新建笔记、保留并重开草稿、保存和编辑，核对编辑后草稿已移除；加书签、长按选字写摘记、删除并撤销、按周和书籍筛选阅读记录。全局和单书 Markdown 均从 Documents 读回核对。[选字](../../artifacts/screenshots/select-char.png) |
| B13–B14 书源 | 真实文件的初次与重复导入、取消全选、筛选后选择、无效原因、关闭不写入；既有 1,325 条全部停用后撤销。另用一条合成书源测试排序及敏感信息提醒，导出后比对原规则。[管理页](../../artifacts/screenshots/delivered-sources.png) |
| B15 本地文件 | 通过 Android 文件选择器预览、加入书架并打开两章 TXT 与无 DRM 的 EPUB《纸上邮局》，包括相对文件引用、换行和补充平面字符。[EPUB 预览](../../artifacts/screenshots/epub-preview.png) |
| B16–B17 备份 | 原生加密文件：错误密码被拒绝，原 9 本书与 2 条笔记/书签未变；正确密码预览并合并，新增 0 本，无重复。换源后导出的文件含新版本正文及被旧书签引用的旧版第一回。Downloads 提供程序拒写时，手动选用 MediaStore 后读回 216,093 字节，10 本书、5 条笔记/书签、纯白设置，未含书源。[恢复结果](../../artifacts/screenshots/encrypted-restored.png) · [下载后备路径](../../artifacts/screenshots/download-fallback.png) |
| B18–B20 交互与边界 | 竖屏窄窗口核对主题、工具、预览列表与固定操作按钮。订阅定义设置“自动识别”后手动导出再导入，预览标出重复 ID，确认后仍只有 1 条。WebDAV 明示只保留配置。[订阅预览](../../artifacts/screenshots/subscription-reimport.png) |

**旧数据迁移**：使用 Flutter 的 Dart 导出器生成合成样本。普通 v1 JSON 在 MuMu 通过系统文件选择器预览并新增《山路》，位置为第二个目录项、第二段。点击迁移笔记“回到原文”后读到“回望来时路。”。加密 v1 的密文、独立认证标签、错误密码及篡改检查通过 JVM 测试，未用私人备份。原生加密备份另在 MuMu 实测。[旧版预览](../../artifacts/screenshots/flutter-preview.png)

**纯白主题**：「我的 → 阅读设置 → 外观 → 纯白」。交付版设置、重启后的书架和阅读页，在完整 PNG 的 `(6, 380)` 采样均为 RGB `(255, 255, 255)`。另测默认暖白 `(247, 246, 242)` 与夜晚 `(34, 35, 32)`。[三主题对比](../../artifacts/screenshots/themes.png) · [设置](../../artifacts/screenshots/delivered-settings.png) · [白纸正文](../../artifacts/screenshots/delivered-honglou.png)

## 用户提供的书源包

- 验证用书源包此前下载成功，11,248,248 字节，SHA-256 `66260db91c962fe82e33de410e54f68daf712d054d07faab1809da4af671624a`。MuMu 上的 JSON 与本地快照校验一致。没有把原文件、请求头或用户配置放入安装包、文档或交付目录。
- 该批次共 1,466 个条目。首次预览：1,325 新增、6 同批重复、135 无效或不支持。交付版已有 1,325 条时再次预览：0 新增、1,331 重复、135 跳过，默认选择 0 条。跳过项包含地址不符合要求 74 条、非文字类型 53 条、评论规则 3 条、受限请求头 5 条。[首次预览](../../artifacts/screenshots/preview-final.png) · [重复预览](../../artifacts/screenshots/delivered-duplicates.png) · [分类原因](../../artifacts/screenshots/delivered-invalid.png)
- 交付版最后一次直连书源包站点时提示“无法连接书源”。保持证书和同源限制，切到「文件」导入以上已校验快照，能预览与取消，原配置未改动。[直连结果](../../artifacts/screenshots/delivered-url.png)
- 包地址和每条规则对应的网站是不同服务。已在指定的英文书源完成联网检索、详情、目录、正文和缓存。《爱丽斯漫游仙境》9 章全部缓存，交付版复查第 2 章并从目录搜索跳到第 1 章，第 2 页以完整 `conversation` 开头。[9 章目录](../../artifacts/screenshots/delivered-alice-catalog.png) · [第 1 页](../../artifacts/screenshots/delivered-alice-first.png) · [第 2 页](../../artifacts/screenshots/delivered-alice-next.png)

## 未覆盖和限制

这些结果证明已列出的用户路径，不代表 Flutter 的所有边界条件、B01–B20 的全部子项或第三方站点都已通过。没有批量联网探测 1,325 个来源；非文字、依赖宿主桥、跨站请求、受限脚本或网站拒绝访问的配置可能不可用。本页记录的是 0.2.0：当时尚未保留 Flutter 的自动更新标记和时间，0.2.1 已修正并完成导入、重启、导出逐字段核对。WebDAV 没有实际云同步。

MuMu 没有适用的中文语音引擎，验证了[缺少引擎提示](../../artifacts/screenshots/tts-unavailable.png)，未核验实际发声。未在 Android 8 实机、其他厂商系统或平板做全量测试；大字号、外接键盘、意外断电、极端并发与全部恢复冲突组合未穷举。APK 未发布至应用市场，项目未提交或推送。
