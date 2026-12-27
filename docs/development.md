# 开发与构建

只看书是单模块（`:app`）原生 Android 应用，使用 Kotlin、Jetpack Compose 和 Material 3。界面参照方案 B「清爽蓝」，APK 无需 Flutter、Web 运行时或自建后端。使用说明见[项目首页](../README.md)。

## 环境

- JDK 17（运行 Gradle）。
- Android SDK Platform 37、Build Tools 36.0.0 和 Platform Tools。在 Android Studio 的 SDK Manager 安装，或用 `sdkmanager` 安装对应组件。
- 使用项目自带的 Gradle Wrapper。用 `ANDROID_HOME` 或仓库根目录本机的 `local.properties`（`sdk.dir`）指定 SDK。

## 构建与验证

在仓库根目录运行。Windows PowerShell 将 `./gradlew` 换成 `.\gradlew.bat`。首次构建需下载依赖；缓存齐全后可加 `--offline`。

```sh
# 生成可与公开版共存的调试包
./gradlew :app:assembleDebug

# 本地单测、Release 静态检查和构建
./gradlew :app:testDebugUnitTest :app:lintRelease :app:assembleRelease
```

| 构建 | 包名 | 构建输出 |
| --- | --- | --- |
| Debug | `com.yaowuya.justread.debug` | `app/build/outputs/apk/debug/app-debug.apk` |
| Release | `com.yaowuya.justread.debug` | `app/build/outputs/apk/release/app-release.apk` |

本地 `debug` 与 `release` 共用 `com.yaowuya.justread.debug` 和本机调试签名，可直接覆盖已部署的旧版 `debug` 并保留数据；后续打包递增 `versionCode` 即可高版本覆盖低版本。两者仍与使用独立包名和发布签名的公开版 `com.yaowuya.justread` 隔离。

选择独立测试设备或模拟器验证。用 `adb devices -l` 找到序列号，将下例中的 `SERIAL` 换成对应设备。

```sh
adb -s SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
```

新装应直接进入空书架。覆盖安装测试用相同包名和签名，检查原有书籍、阅读位置与笔记仍在；不要用日常设备清空数据代替新装测试。JVM 单元测试不能替代设备上的文件导入、阅读手势和返回验证。

## 发布与签名

Android 最低支持 API 26，目标 API 36。用户可见的版本号在 [Gradle 配置](../app/build.gradle.kts) 中维护；每次发布都递增 `versionCode`，Git 标签与 `versionName` 对齐。

项目默认的 `assembleRelease` 产物使用本机调试签名，只供试装。GitHub 公开包应使用维护者的独立发布密钥签名，并在后续公开版沿用同一签名。密钥和凭据留在仓库之外，维护者应单独、安全地备份密钥及恢复所需凭据。

```sh
apksigner sign --ks /secure/path/release.p12 --ks-key-alias ALIAS \
  --out just-read-VERSION.apk app/build/outputs/apk/release/app-release.apk
apksigner verify --verbose --print-certs just-read-VERSION.apk
```

`apksigner` 位于 Android SDK Build Tools 目录。签名后核对包名、版本、证书和 APK 内的许可文件；安装最终签名的文件实测，再在 GitHub Release 上传该 APK 和对应的 `SHA256SUMS.txt`。签名之后不要修改 APK。

## 进一步阅读

- [移植与架构](port/implementation.md)：页面、状态、书库和规则引擎各自的职责。
- [Read Pilot 迁移对照](port/migration.md)：迁移范围、兼容性和数据边界。
- [早期原生版本验证记录](port/verification-0.2.1.md)：命令与设备验证场景，部分证据仅在本地保留。
- [第三方材料与许可](../THIRD_PARTY_NOTICES.md)：字体、依赖和设计素材。

网页设计稿只供对照，不是构建输入。公开截图使用导入的公版选段；APK 不应包含演示书目、正文或可用的书源配置。
