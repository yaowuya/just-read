# 只看书 · Android 0.2.2

Kotlin 与 Jetpack Compose 原生阅读器，界面采用「只看书 · 方案 B 清爽蓝」1.4.0，保留原生文件导入、书源搜索和阅读功能。**首次安装直接进入空书架**，APK 不含预置书目和正文。覆盖安装保留已有书籍、阅读位置、笔记和书源。

网页交互稿 `docs/zhikanshu-plan-b/` 仅供本地对照，包含第三方书源配置，不是 APK 的构建或运行依赖。验证文档指向 `artifacts/` 的截图和安装包属于本地交付文件。

## 安装和使用

- 本机交付目录：[0.2.2 安装包](artifacts/0.2.2/just-read-0.2.2.apk) · [校验文件](artifacts/0.2.2/SHA256SUMS.txt) · [验证结果](artifacts/0.2.2/checks.json) · [实拍截图](artifacts/0.2.2/screenshots/)。上版参考：[0.2.1 验证记录](docs/port/verification-0.2.1.md) · [迁移对照](docs/port/migration.md) · [原设计对照](docs/port/design-comparison.md)。
- 支持 Android 8.0（API 26）起。Release 包名为 `com.yaowuya.justread`，Debug 为 `com.yaowuya.justread.debug`，两个应用数据互相隔离。它们不会直接读取旧 Flutter 应用的私有目录。
- **迁移旧数据**：先在 Read Pilot 导出本地备份。打开「我的 → 备份与同步」，如有密码先输入，点「从备份恢复」选择文件；核对预览，按需勾选同时恢复阅读设置，再确认。支持 Read Pilot v1 普通及加密 JSON。新版能读取旧版原生备份；新导出包含外观版本字段，不兼容不识别该字段的旧客户端。
- **外观**：默认跟随系统。可在「我的 → 设置 → 外观」选择跟随系统、白天或夜晚；升级时旧的固定外观会一次性改为跟随系统。阅读纸色独立，在设置的纸色选项，或阅读页「排版 → 纸张与光线」更改。
- **搜索**：从书架或发现进入。可按分组、指定来源或全部可搜索书源检索，停止后能继续。精确搜索匹配完整的书名或作者。无书源时可搜索自己的书架。只有提交关键词才请求书源。
- **我的**：点击头像或昵称，修改仅保存在本机的称呼。工具按阅读记录和设置分组，导入与订阅在「发现」。
- **阅读**：书架续读卡返回上次位置。左右轻触翻页，中间轻触呼出目录、笔记、换源和排版；换源会立即搜索全部书源，候选边搜边显示。长按选字、拖动扩选；可切换上下滚动。手机朗读需要可用的离线中文 TTS 语音。
- **导入**：「发现」可导入 TXT（2 MiB 以内）、无 DRM EPUB（20 MiB 以内）和文字书源（链接、文件或粘贴 JSON，最大 100 MiB，流式解析）。订阅自动拉取的 RuleSub 仍按 20 MiB 上限处理。先预览，确认后才写入。书源较多时，可在搜书页选定搜索范围。
- **整理与换源**：「书架 → 更多 → 批量整理」，选书后可批量换源或移动分组。换源先挑选目标书源，检查预览，再确认；本地书跳过。听书、选区标注和缓存范围在阅读器中操作。
- **订阅**：在「我的 → 订阅 → 订阅定义」导入 RuleSub 文件。自动更新标记和时间会保留；与原版一致，只在按下「手动获取」时联网。若 0.2.0 已将时间或标记丢弃，需重新导入原始定义。
- **数据边界**：本地书、笔记、书签、标注、草稿、分组与阅读设置可以备份；网络书及其缓存和书源不在本地书备份中。书源与订阅定义可以分别导出。书源 JSON 可能含鉴权信息，导出的文件不加密，不要公开分享。WebDAV 仅保存本地地址，不会上传。

## 构建

使用 JDK 17、Android SDK Platform 37、Build Tools 36.0.0 和随项目提供的 Gradle Wrapper。用 `ANDROID_HOME` 或本机 `local.properties` 配置 SDK 路径。在项目根目录执行：

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:lintRelease :app:assembleRelease
```

[Release 产物](app/build/outputs/apk/release/app-release.apk)的版本为 0.2.2（versionCode 4），targetSdk 36。项目的 Release 构建使用本机 Android 调试密钥签名，便于安装测试，**不是商店发布签名**。同包名的覆盖安装需要相同签名；若签名不一致，先从旧应用导出数据，不要直接卸载。

```powershell
.\gradlew.bat :app:assembleDebug
```

[Debug 产物](app/build/outputs/apk/debug/app-debug.apk)用于独立调试。初次构建需要正常的依赖仓库访问权限；依赖已缓存时可加 `--offline`。

[移植与架构](docs/port/implementation.md) · [方案 B 设计对照](docs/port/design-comparison.md) · [素材与许可](THIRD_PARTY_NOTICES.md)
