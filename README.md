# 只看书 · Android 0.2.1

Kotlin 与 Jetpack Compose 原生阅读器，界面采用[「只看书 · 方案 B」](docs/port/design-comparison.md)。首次打开有七本书，四本提供公版选段，三本现代作品只有书目与目录。归档来源表示材料收录时的情况，不代表网站当前可用。

原始网页设计包 `docs/zhikanshu-design/` 含第三方书源配置，仅保留在本机。仓库中的 Android 工程可独立构建。验证文档指向 `artifacts/` 的截图和安装包属于本地交付文件。

## 安装和使用

- 本机交付目录：[安装包](artifacts/0.2.1/just-read-0.2.1.apk) · [校验文件](artifacts/0.2.1/SHA256SUMS.txt) · [验证记录](docs/port/verification-0.2.1.md) · [迁移对照](docs/port/migration.md) · [设计对照](docs/port/design-comparison.md)。安装包和截图是本地构建产物，不随 Git 分发。
- 支持 Android 8.0（API 26）起。Release 包名为 `com.yaowuya.justread`，Debug 为 `com.yaowuya.justread.debug`，两个应用数据互相隔离。它们不会直接读取旧 Flutter 应用的私有目录。
- **迁移旧数据**：先在 Read Pilot 导出本地备份。打开「我的 → 备份与同步」，如有密码先输入，点「从备份恢复」选择文件；核对预览，按需勾选同时恢复阅读设置，再确认。支持 Read Pilot v1 普通及加密 JSON。新导出为只看书原生 v1，不保证 Flutter 可反向读取。
- **白底**：「我的 → 阅读设置 → 外观 → 纯白」。在默认暖纸下首次切换会同步换白纸；若之前选过其他纸色，在阅读器点正文中间 → 排版 → 纸张与光线 → 纯白。夜间模式不改写已选的日间纸色。
- **阅读**：书架续读卡返回上次位置。左右轻触翻页，中间轻触呼出目录、换源、笔记和排版。长按选字、拖动扩选；可切换上下滚动。手机朗读需要可用的离线中文 TTS 语音。
- **导入**：「发现」可导入 TXT（2 MiB 以内）、无 DRM EPUB（20 MiB 以内）和文字书源（链接、文件或粘贴 JSON，20 MiB 以内）。先预览，确认后才写入。书源较多时，可在搜书页选定搜索范围。
- **整理与换源**：「书架 → 更多 → 批量整理」，选书后可批量换源或移动分组。换源先挑选目标书源，检查预览，再确认；本地书跳过。听书、选区标注和缓存范围在阅读器中操作。
- **订阅**：在「我的 → 订阅 → 订阅定义」导入 RuleSub 文件。自动更新标记和时间会保留；与原版一致，只在按下「手动获取」时联网。若 0.2.0 已将时间或标记丢弃，需重新导入原始定义。
- **数据边界**：本地书、笔记、书签、标注、草稿、分组与阅读设置可以备份；网络书及其缓存和书源不在本地书备份中。书源与订阅定义可以分别导出。书源 JSON 可能含鉴权信息，导出的文件不加密，不要公开分享。WebDAV 仅保存本地地址，不会上传。

## 构建

使用 JDK 17、Android SDK Platform 37、Build Tools 36.0.0 和随项目提供的 Gradle Wrapper。用 `ANDROID_HOME` 或本机 `local.properties` 配置 SDK 路径。在项目根目录执行：

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:lintRelease :app:assembleRelease
```

[Release 产物](app/build/outputs/apk/release/app-release.apk)的版本为 0.2.1（versionCode 3），targetSdk 36。项目的 Release 构建使用本机 Android 调试密钥签名，便于安装测试，**不是商店发布签名**。同包名的覆盖安装需要相同签名；若签名不一致，先从旧应用导出数据，不要直接卸载。

```powershell
.\gradlew.bat :app:assembleDebug
```

[Debug 产物](app/build/outputs/apk/debug/app-debug.apk)用于独立调试。初次构建需要正常的依赖仓库访问权限；依赖已缓存时可加 `--offline`。

[移植与架构](docs/port/implementation.md) · [方案 B 设计对照](docs/port/design-comparison.md) · [素材与许可](THIRD_PARTY_NOTICES.md)
