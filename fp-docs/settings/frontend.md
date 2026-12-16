# FeaturePilot Frontend Settings

## Frontend Framework and Source Locations

- Framework: 只看书是 Android 原生客户端。使用 Kotlin、Jetpack Compose 和 Material 3，不依赖浏览器运行时。
- Source roots: `app/src/main/java/app/justread/`、`app/src/main/res/`。本地测试位于 `app/src/test/`。
- Route locations: `app/src/main/java/app/justread/MainActivity.kt` 启动 `ui/JustReadRoot.kt` 中的 `NavHost`。`ui/screens/ShellScreen.kt` 管理书架、发现和我的三个主标签。

## Code Standards

- Built-in preset: none
- Rule resources: N/A
- Applies to: appRoot `app/`（Gradle 模块 `:app`），Android 原生客户端，含界面、应用内数据与网络代码及测试。`settings.gradle.kts:10-12` 声明 Android Gradle Plugin 9.1.0 和 Kotlin Compose 插件 2.4.0。`app/build.gradle.kts:48-68` 指定 JVM 17、Compose BOM 2026.12.00 和 Material 3。入口见 `app/src/main/AndroidManifest.xml:25` 和 `app/src/main/java/app/justread/MainActivity.kt:17`。
- Project rule sources: `fp-docs/settings/code-standards.md`（相对仓库根目录，适用于 `app/`，按各条规则的子范围执行）
- Confirmed overrides: none

## Component Library and Imports

- Library: AndroidX Compose Foundation、Material 3、Navigation Compose 和 Lifecycle Compose。
- Import patterns: 从 `app.justread.ui` 和 `app.justread.ui.screens` 复用已有组件。书库状态与页面事件经过 `LibraryViewModel`，数据持久化由仓库处理。
- Component prefix: Unknown。未确认强制的组件名前缀。

## Design Tokens and Styling

- Token/style sources: `app/src/main/java/app/justread/ui/theme/Theme.kt` 定义应用配色、字体和布局常量。阅读纸色见 `app/src/main/java/app/justread/ui/reader/ReaderTones.kt`。
- Layout/responsive rules: 遵循主界面窄屏底栏和宽屏侧栏的切换逻辑。核对系统栏、输入法和悬浮导航是否遮挡内容或操作。

## Figma / Screenshot Handling

- Design sources: 书架、阅读和我的参照方案 B，搜索参照 Read Pilot，当前约定见 `README.md:3`。原始设计包是本地参考材料，不是构建依赖。
- Mapping rules: 先核对视口、密度、字号和主题，再比较控件位置与层级。书籍、来源数量和阅读进度使用运行数据，不为匹配截图写入示例值。

## Prototype Base Reference

- Selected app and root: `:app`，`app/`，非 Web 客户端。
- Base manifest: not initialized
- Source/build/preview rules: 使用 Android 工程和设备验证，不用网页原型替代原生运行结果。

## Preview and Visual Verification

- Local preview command: 在仓库根目录使用 JDK 17 和 Android SDK 构建调试包。构建命令见 `README.md:32`，再安装到独立的 Android 测试环境。
- Browser/visual checks: 浏览器不适用。涉及界面时在 Android 设备或 MuMu 上复核受影响入口、返回路径、日夜切换和窄屏布局。新装与升级分别验证，不清除已有用户数据。
- Validation: 项目已有 `:app:testDebugUnitTest`、`:app:lintRelease` 和 `:app:assembleRelease`，命令见 `README.md:26`。按改动范围选用并记录实际结果。

## Unknowns

- Unknown：未确认 Figma 项目或节点映射。以用户提供的设计资料为准。
