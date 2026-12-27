# 第三方材料与许可

只看书的原创代码采用 [MIT 许可证](LICENSE)。以下材料保留各自的权利与许可，不因随本项目分发而改用 MIT 许可。

- **字体**：随包提供的 Noto Serif SC 遵循 [SIL Open Font License 1.1](app/src/main/assets/fonts/OFL-NotoSerifSC.txt)。黑体使用 Android 系统字体，不随包分发。
- **界面与文字**：图标和封面排版依据「只看书 · 方案 B」素材制作。首页展示的古典作品为演示时自行导入的公版选段。设计稿、旧版兼容测试书目和正文均不随 APK 分发。
- **程序库**：AndroidX、Kotlin、kotlinx.coroutines 和 kotlinx.serialization 采用 [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0)。[jsoup](https://jsoup.org/license) 采用 MIT 许可。[Rhino 1.7.15 的对应源码](https://github.com/mozilla/rhino/tree/Rhino1_7_15_Release)主要采用 Mozilla Public License 2.0；完整[许可证与声明](app/src/main/assets/licenses/rhino)随 APK 提供。其他版本见[应用依赖](app/build.gradle.kts)。
- **功能参考**：[Legado with MD3](https://github.com/HapeLee/legado-with-MD3)（GPLv3）的阅读记录、书籍备注、目录管理、阅读操作与本地媒体等交互为本次更新提供参考。相关功能在只看书现有架构上独立实现，未引入该项目的代码、资源或规则包。
- **兼容性**：书源引擎参照 Read Pilot 的实现和公开配置格式移植。支持某种配置格式不代表与相关项目、网站或内容提供方存在合作关系。
