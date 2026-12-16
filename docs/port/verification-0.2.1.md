# 只看书 0.2.1 · 验证记录

2026-12-12 · [安装 APK](../../artifacts/0.2.1/just-read-0.2.1.apk) · [SHA-256](../../artifacts/0.2.1/SHA256SUMS.txt) · [测试及签名明细](../../artifacts/0.2.1/checks.json) · [两张设计原图对照](design-comparison.md) · [迁移对照](migration.md) · [架构说明](implementation.md)

## 交付文件

| 项目 | 实测结果 |
| --- | --- |
| 安装包 | `just-read-0.2.1.apk`，36,923,938 字节，35.21 MiB |
| SHA-256 | `466fe3d3da45d3cd95b830fc4921850f52cc076a50ec04a750c2e533da389811` |
| 应用 | 只看书，`com.yaowuya.justread`，版本 0.2.1（3），Release，未启用调试 |
| 环境 | 最低 Android 8.0（API 26），目标 API 36，编译 API 37。MuMu Android 15（API 35），1080 × 1920，480 dpi，360 × 640 dp |
| 验签 | Build Tools 36.0.0 的 apksigner 通过 v2 验签，zipalign 和 ZIP 完整性检查通过。本机 Android Debug 证书用于安装测试，商店发布需另备发布密钥 |
| 打包内容 | 7 本初始书目、随包选段和字体。未包含实际书源包、测试容器或 Flutter 运行时 |
| 构建与测试 | 用 JDK 17 和 Gradle Wrapper 离线执行 clean、testDebugUnitTest、lintRelease、assembleRelease、assembleDebug，禁用构建缓存。28 组 JVM 测试共 165 项，0 失败、0 错误、0 跳过 |
| 静态检查 | Release Lint 为 0 错误、1 条 `OldTargetApi` 警告，targetSdk 仍为 36。构建日志另有 Kotlin/Compose 弃用、冗余安全调用和序列化配置提示 |
| 安装核验 | MuMu 在已有 0.2.0 上安装 0.2.1 试装包，排版修改后再覆盖安装上方最终文件，未清除数据。构建输出、交付 APK、设备上的 base APK、校验文件与检查报告五处 SHA-256 相同 |

## 最终 APK 全屏操作

以下 `installed-` 图片均为交付 APK 在 MuMu 的完整 1080 × 1920 截图。`trial-` 图片保留排版修改前的对照。独立调试包和指定视口测试的证据在下文单列。

| 操作 | 观察结果 |
| --- | --- |
| 升级和切换外观 | [书架](../../artifacts/0.2.1/screenshots/installed-shelf.png)仍为 8 本，其中 1 本由真实书源加入。[设置](../../artifacts/0.2.1/screenshots/installed-settings.png)保留 23 sp、纯白外观和纯白纸色。按「我的 → 阅读设置 → 外观」切换三种外观，最后回到[纯白书架](../../artifacts/0.2.1/screenshots/installed-finish.png)。 |
| 翻页、工具和续读 | 《人间词话》打开到[第 2 / 5 页](../../artifacts/0.2.1/screenshots/installed-reader.png)，轻点中间呼出[目录、换源、笔记和排版](../../artifacts/0.2.1/screenshots/installed-tools.png)，中部正文像素不变。上一页回到[首屏](../../artifacts/0.2.1/screenshots/installed-opening.png)，工具收起。翻回第 2 页，退到书架，冷启动后点继续阅读。[重启后的截图](../../artifacts/0.2.1/screenshots/installed-resumed.png)在 y ≥ 85 的区域与初次进入第 2 页完全相同。 |
| 中英文长按 | 中文首行[选中「最」](../../artifacts/0.2.1/screenshots/installed-zh-selection.png)，打开标注时[引文为「最」](../../artifacts/0.2.1/screenshots/installed-zh-quote.png)。英文[首词选区](../../artifacts/0.2.1/screenshots/installed-latin-selection.png)及[引文](../../artifacts/0.2.1/screenshots/installed-latin-quote.png)均为 `Curiouser`。两次都取消，未写入新标注。 |
| 英文阅读和缓存 | 《爱丽斯漫游仙境》[目录和已缓存正文均为 9](../../artifacts/0.2.1/screenshots/installed-book.png)，可继续读第二章。[调整前](../../artifacts/0.2.1/screenshots/trial-alice.png)首行强制对齐导致词间空白达 109 dp，[交付版](../../artifacts/0.2.1/screenshots/installed-english.png)同位置为 8 dp。第二章受保护，另有 [8 章可选](../../artifacts/0.2.1/screenshots/installed-clean-choice.png)。选择第三章，进入[二次确认](../../artifacts/0.2.1/screenshots/installed-clean-confirm.png)后取消，详情仍显示 9 章缓存。未执行实际删除。 |
| 全局规则 | 在阅读设置底部打开全局替换规则。[新增窗口](../../artifacts/0.2.1/screenshots/installed-rule-editor.png)和[导入窗口](../../artifacts/0.2.1/screenshots/installed-rule-import.png)在空输入时禁用保存和预览。取消后仍为 0 条。范围匹配、导入筛选和排序另由单测覆盖。 |

在原始 PNG 坐标 `(6, 380)` 取色，暖白、纯白、夜晚分别为 `#F7F6F2`、`#FFFFFF`、`#222320`。纯白设置页、书架、中文和英文正文四处均为 `#FFFFFF`。[三主题并排实拍](../../artifacts/0.2.1/screenshots/themes.png)

## 真实书源验证

- 验证用书源包曾成功下载，共 11,248,248 字节。设备文件与本地快照的 SHA-256 均为 `66260db91c962fe82e33de410e54f68daf712d054d07faab1809da4af671624a`。最终 APK 再次直连时[提示无法连接](../../artifacts/0.2.1/screenshots/installed-url.png)。此前电脑侧也出现证书验证错误。保留系统证书校验，全程没有绕过站点限制。
- 快照 1,466 条，[初次导入](../../artifacts/screenshots/preview-final.png)接受 1,325 条、同批重复 6 条、跳过 135 条。跳过的分别是 74 条地址不符合要求、53 条非文字类型、3 条不支持的评论规则和 5 条受限请求头配置。最终 APK 通过系统选择器打开同一文件，[重复预览](../../artifacts/0.2.1/screenshots/installed-duplicates.png)为 0 新增、1,331 重复、135 无效、默认选中 0 条。取消后[仍有 1,325 个启用书源](../../artifacts/0.2.1/screenshots/installed-sources.png)，其中 1,324 个带搜索地址。
- 实际检索限定每次 1 个来源。两个配置指向同一英文网站，配置标识不同。试装时第二个配置[返回 4 本](../../artifacts/0.2.1/screenshots/trial-search.png)，在最终包上重试遇到[请求超时](../../artifacts/0.2.1/screenshots/installed-search.png)。切换到原书源后，最终包检索 `Alice` [返回 4 本，1/1 来源，0 失败](../../artifacts/0.2.1/screenshots/installed-primary.png)。点开未入架的《爱丽丝镜中世界奇遇记》，选择「仅预览目录」，[返回 10 章](../../artifacts/0.2.1/screenshots/installed-preview.png)。取消后书架仍有 8 本。未批量联网测试其余站点。

## 迁移与设计的独立验证

[迁移对照表](migration.md)按 16 类功能列出 Flutter 依据、原生实现和证据。下列写入测试使用单独的 Debug 数据目录。

- **批量换源**。勾选一本网络书和一本本地书，选择目标配置，预览后确认。[结果](../../artifacts/0.2.1/screenshots/batch-applied.png)为成功 1、跳过 1、失败 0。重启后[按新来源继续阅读](../../artifacts/0.2.1/screenshots/batch-reader.png)，9 章目录、6 条笔记和书签保留，复读存储确认原书签仍带旧来源。两条配置属于同一网站，本次实测覆盖配置切换。跨版本正文差异另见[两份《红楼梦》归档验证](verification.md)。
- **订阅定义**。导入类型 0、1、2、3 各一条，重启并导出，原有的第五条也在。复读导出文件，按 ID 比较 `id`、`name`、`url`、`type`、`customOrder`、`autoUpdate`、`update`，28 个值及类型都一致，包含两种布尔值和非零毫秒时间戳。与原工程一致，标记只作记录，按「手动获取」才联网。[导入预览](../../artifacts/0.2.1/screenshots/rulesub-review.png) · [筛选后批量操作](../../artifacts/0.2.1/screenshots/subscriptions-filtered.png)
- **记录与旧版数据**。滚动阅读长按 `beginning` 并标注薄荷色。重启、重排后[仅目标单词高亮](../../artifacts/0.2.1/screenshots/debug-scroll.png)，长按可[重开原备注](../../artifacts/0.2.1/screenshots/debug-word-edit.png)。原版 Dart 导出的普通 v1 样本经 Android 文件选择器恢复，加密 v1 样本由 JVM 测试验证认证和密码错误。TXT、EPUB、笔记草稿、Markdown、加密本地备份等操作保留在[上一轮记录](verification.md)。
- **方案 B**。用独立包将 Compose 容器限制到原图尺寸，实际运行同一套原生书架和阅读代码。见[书架三列图](../../artifacts/0.2.1/screenshots/shelf-comparison.png)、[阅读器三列图](../../artifacts/0.2.1/screenshots/reader-comparison.png)与[逐项测量](design-comparison.md)。指定尺寸截图与交付 APK 全屏图分别记录。

## 验证边界

MuMu 缺少可用的离线中文语音，验证了[听书控制和不可用提示](../../artifacts/0.2.1/screenshots/listen-chapter.png)，没有验证实际发声。WebDAV 按原版仅保存本地配置。脚本只支持受限 Rhino 环境。同源、网络地址及证书校验仍生效。未测试 Android 8 实机、所有字号、无障碍读屏、平板和全部第三方网站。APK 仅供本地安装验证，未向外发布。
