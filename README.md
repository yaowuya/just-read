<p align="center"><img src="app/src/main/res/mipmap-xxxhdpi/ic_brand.png" width="88" height="88" alt="只看书图标"></p>

<h1 align="center">只看书</h1>

<p align="center"><strong>给自己的书，一个安静的书架。</strong></p>
<p align="center">一款个人兴趣制作的开源 Android 阅读器。打开自己的 TXT 或 EPUB，不用注册账号。</p>

<p align="center">
  <strong><a href="https://github.com/yaowuya/just-read/releases/download/v0.3.0/just-read-0.3.0.apk">下载 Android APK · v0.3.0</a></strong>
  · <a href="https://github.com/yaowuya/just-read/releases/tag/v0.3.0">发布说明</a>
  · <a href="docs/development.md">开发文档</a>
  · <a href="LICENSE">MIT 许可</a>
</p>

## 你可以用它做什么

- **本地阅读**：导入 TXT 和无 DRM 的 EPUB，确认预览后放入书架。离线也能读本地书和已缓存章节。
- **接着读**：书架可分组、置顶和筛选状态。阅读位置自动保存，下次打开从上次的位置继续。
- **按自己的习惯排版**：左右翻页或上下滚动，可调字号、字体、行距、页边距和纸色。应用可以跟随系统外观，阅读纸色独立设置。
- **留下阅读记录**：搜索章节、添加书签，或长按正文选字，复制、标注和写摘记。设备有可用的离线中文语音时，也可朗读本章。
- **管理自己的书源**：通过链接、文件或粘贴 JSON 导入文字书源；按来源或分组搜书，为网络书换源、缓存章节。第三方规则的兼容性因站点而异。
- **备份和订阅**：在本机导出或恢复本地书和阅读记录，备份可加密；订阅页支持 RSS、Atom 和 RuleSub 定义。

## 界面实拍

以下为 Android 模拟器中运行的原生应用。书架和正文使用导入的公版选段，安装包里没有这些演示书。

| 书架与续读 | 暖纸阅读 | 夜读与文字选区 |
| :---: | :---: | :---: |
| <img src="docs/screenshots/bookshelf.png" width="220" alt="书架、续读卡片和本地书籍"> | <img src="docs/screenshots/reading.png" width="220" alt="人间词话的暖纸正文页"> | <img src="docs/screenshots/night-reading.png" width="220" alt="夜读纸色与长按文字后的复制、标注、摘记操作"> |

| 发现与导入书源 | 目录与离线章节 | 阅读排版 |
| :---: | :---: | :---: |
| <img src="docs/screenshots/discover.png" width="220" alt="发现页的搜书和导入书源入口"> | <img src="docs/screenshots/contents.png" width="220" alt="唐诗三百首的目录、书签和缓存标记"> | <img src="docs/screenshots/typesetting.png" width="220" alt="阅读排版中的字体、字号、行距和页边距设置"> |

## 安装与上手

1. 在 **Android 8.0 或更新版本**上，从 [GitHub Releases](https://github.com/yaowuya/just-read/releases) 下载 `just-read-0.3.0.apk` 并打开。可以用发布页的 `SHA256SUMS.txt` 核对文件。
2. 首次打开是空书架。点「导入本地书」，选取 TXT 或 EPUB，查看预览，再点「放入书架」。没有本地文件时，也可在「发现 → 导入书源」添加**自己信任且有权使用**的书源。
3. 阅读时，滑动或轻点两侧翻页，点正文中间打开目录、笔记和排版。

> [!IMPORTANT]
> **用过 0.2.x 等内部试装包？** GitHub 公共版改用独立发布签名，不能直接覆盖旧试装包。卸载前请先导出本地备份，并按需另行导出书源和订阅定义。网络书、其缓存和阅读记录不在本地书备份中；请另外记录要保留的书目和进度。

<details>
<summary>导入限制、备份和旧版迁移</summary>

- TXT 单个不超过 2 MiB，EPUB 单个不超过 20 MiB，单批最多 5 个文件且合计不超过 32 MiB。EPUB 以文字阅读为主，不支持 DRM。
- 本地书备份入口是「我的 → 备份与同步」。恢复可读旧版原生备份及 Read Pilot v1 的普通或加密 JSON；加密文件先填密码再选文件。可选择是否一同恢复阅读设置。应用不会直接读取旧版应用的私有目录。
- 书源和订阅定义分别导出。书源导出不加密，可能含自定义请求头或鉴权参数，请妥善保管。WebDAV 目前只在本机保存地址，不会上传或同步文件。

</details>

## 开源许可与法律声明

**个人项目，按现状提供。** 本项目由个人出于兴趣开发和维护，不承诺持续更新、技术支持或服务可用性。项目原创代码依 [MIT 许可证](LICENSE) 开源；在保留版权和许可声明的前提下，可按许可证使用、修改和分发。在适用法律允许的范围内，软件不附带任何明示或默示担保，作者和版权持有人的责任依 MIT 原文确定。此处为说明，不替代许可证，也不排除依法不可排除的责任。

**阅读工具，不提供书库。** 发布的应用不内置书目、正文或书源，不运营内容站点，也不提供破解 DRM 的功能。电子书、封面、书源规则和第三方站点内容的权利归各自权利人；软件的开源许可不授予这些内容的使用权。请只访问、导入、缓存或分享你依法有权使用的内容，并遵守适用法律及相关站点条款。

**第三方内容和本机数据。** 书源由用户选择，搜索、正文获取等联网功能会向对应站点发出请求，并受其条款和数据处理规则约束。本地导入、书架与阅读记录在设备上处理。维护者不控制第三方站点，无法保证其内容、可用性或规则安全。请从可信渠道获取规则，并定期备份。

字体、依赖及其他素材见[第三方材料与许可](THIRD_PARTY_NOTICES.md)。如认为本项目发布的材料侵犯了你的权利，请通过 [GitHub Issues](https://github.com/yaowuya/just-read/issues/new) 说明作品、涉及位置和诉求，勿公开证件、密码或敏感材料。
