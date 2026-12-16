# 只看书 · 方案 B 清爽蓝开发源码包

**开发包版本：1.4.0 · 2026-12-12（Asia/Shanghai）**

本包对应“方案 B 清爽蓝”，包含可直接运行的 HTML/CSS/JavaScript 源码、设计说明、App Logo、54 个功能 SVG 图标、归档演示数据和构建工具。1.4.0 默认跟随系统外观，日夜选择集中在设置；刷新与同页阅读主工具统一颜色，品牌更新为「翻页如飞」。清爽蓝层次、三列小书封和原有阅读、书源管理流程保留，阅读暖纸仍为 **`#F6EED9`**。

这是网页交互原型的完整源码，可用于继续开发 Web，或作为 Flutter / Android / iOS 的设计与交互参考。包中没有 Flutter 工程、原生项目、APK 或生产书源服务。

## 1. 先打开看看

解压后直接打开 **dist/index.html**。所有页面样式、图标和演示内容都已内嵌，无需安装依赖或登录站点。

电脑显示设计导航和异常场景控制；手机宽度显示完整阅读界面。实际开发建议使用下面的本地服务，保持稳定的存储来源。

**App Logo 预览：**解压后打开 [assets/brand/preview.html](assets/brand/preview.html)。主图是 `assets/brand/app-icon-1024.png`；使用说明见 [assets/brand/README.md](assets/brand/README.md)。当前品牌为 1.4.0「翻页如飞」，128 px 版本通过 `src/brand.js` 供 App 页头、个人页及单文件原型使用。

外观从“我的 → 设置 → 外观”选择白天、夜晚或跟随系统；三个主页页头不再常驻日夜按钮。旧固定偏好仅迁移一次，后续明确选择继续保留；系统变色不重建正文或弹层，阅读纸张独立保存。

本轮视觉变化与保留约束见 [docs/VISUAL_UPDATE.md](docs/VISUAL_UPDATE.md)。直接在交互稿中查看当前界面；包中不再附带旧素雅版的页面截图。

## 2. 开始开发

需要 Node.js 18.18 或以上。这个项目没有 npm 依赖，**无需运行 npm install**。

在项目根目录打开终端：

```bash
npm run dev
```

然后打开终端显示的地址，默认是 **http://127.0.0.1:5173**。修改 src/ 或 template.html 后自动重新构建，刷新浏览器即可看到变化。按 Ctrl+C 停止服务。

Windows 也可以双击 **START.cmd** 启动服务，再打开窗口中显示的地址。若 PowerShell 拒绝执行 npm.ps1，可使用 `npm.cmd run dev`，不必修改系统执行策略。

端口被占用时：

```bash
npm run dev -- --port 5174
```

### 生成单文件 HTML

```bash
npm run build
```

产物是 dist/index.html。也可以双击 Windows 的 **BUILD.cmd**。

只安装了 Python 3 时可用 `python build.py`；Windows Python Launcher 可用 `py -3 build.py`。Python 和 Node 两种构建方式生成相同内容。

### 重新导出开发素材

```bash
npm run export:assets
```

它会从源码重新生成独立 SVG、图标索引与预览页、配色变量以及 demo-data.json。这些导出物用于开发参考；运行中的原型仍从 src/icons.js、src/data.js 和 CSS 读取内容。直接修改导出物不会自动修改原型。

此命令不会生成或覆盖 `assets/brand/` 中的品牌资源。App Logo 为 PNG 位图素材，不含 SVG 矢量 Logo；原有 54 个功能 SVG 图标保持独立。

## 3. 文件在哪里

| 文件／目录 | 用途 |
|---|---|
| dist/index.html | 已构建的完整交互稿，可直接打开，也可部署到静态服务器 |
| template.html | 桌面设计外框、手机容器、场景切换器 |
| src/app.js | 共享状态、路由、书架、搜索、发现、详情、我的、本地导入与备份 |
| src/reader.js / reader.css | 阅读分页、沉浸模式、目录、笔记书签、排版和阅读样式 |
| src/sources.js / sources.css | 书源导入、校验、去重、批量管理、换源与相关样式 |
| src/base.css | 清爽蓝配色、公共组件、书架、日夜模式与响应布局 |
| src/icons.js | 54 个线性 SVG 图标的运行时定义 |
| src/brand.js | 内嵌翻页如飞 PNG，提供运行时品牌图案 |
| src/data.js | 初始真实归档书目、公版正文、书源摘要和历史查询 |
| scripts/ | Node 构建、本地预览、素材导出工具 |
| assets/brand/ | 独立 App Logo 主图、通用尺寸 PNG、原始生成图、使用说明、清单与 preview.html 预览 |
| assets/icons/ | 54 个单独 SVG、名称索引与 preview.html 图标预览 |
| assets/design-tokens.json | 从 CSS 导出的颜色变量与默认阅读参数参考 |
| data/demo-data.json | 便于迁移与接口对接的 JSON 格式归档数据 |
| docs/DESIGN.md | 完整功能、交互规则、数据范围、历史验收与本轮实际观察 |
| docs/VISUAL_UPDATE.md | 清爽蓝配色、组件变化、品牌接入和继续保留的用户要求 |
| docs/DEVELOPMENT.md | 开发接手说明、修改入口与 Flutter 迁移建议 |
| docs/CONTRACT.md | 原型各模块共享的数据与方法约定 |
| docs/VALIDATION.md | 本次开发包构建、解压与一致性检查记录 |
| PROVENANCE.json / CHECKSUMS.sha256 | 对应站点版本信息及包内文件校验值 |

### App Logo 资源

`assets/brand/app-icon-1024.png` 是 1024 × 1024 主图；同目录另含 `app-icon-{512,256,192,180,128,96,72,64,48,32}.png` 通用尺寸，共 11 种尺寸。图案以不对称白色纸页向右上舒展，搭配冰蓝折面与完整的蓝至蓝紫微渐变背景。接入原生 App 时，可按项目的平台资源配置选用这些文件。

`assets/brand/originals/app-icon-original.png` 保留 1254 × 1254 不透明原始生成图，`brand-manifest.json` 记录资源清单，`PROMPTS.txt` 保留生成提示词。品牌与开发包同为 1.4.0，主图由内置 image_gen 生成，全部按 PNG 位图素材交付；旧 1.2.0「蓝色翻页」不再作为当前品牌。

## 4. 原型中已经能做的事

- 三列小书架、列表切换、筛选排序、批量整理与撤销。
- 沉浸阅读、目录和分页、当前章刷新、排版设置、阅读位置保留。
- 书源导入预览、重复处理、选择性导入、启停、分组和批量删除。
- 基于归档正文的换源、章节对比与位置匹配。
- 笔记和书签合并管理、编辑草稿、回到原文和导出。
- TXT 导入、浏览器本地保存、JSON 备份导出及恢复。

默认数据是 7 本书、6 个已归档来源、882 条书源配置摘要；初始笔记、书签和草稿为空。体验检查时创建的数据没有写进本包。

## 5. 正式 App 需要继续接入的部分

搜索、书源检测和刷新使用已归档内容，不能当作实时服务。书源配置摘要不含完整规则执行引擎。现代作品仅有真实书目和部分目录，正文演示使用公版内容。

EPUB 解析、真实 WebDAV 同步和跨设备数据同步尚未接入。右侧异常场景用于审阅设计，并不代表真实网络请求的结果。详细边界及建议接口见 docs/DEVELOPMENT.md。

界面状态保存在当前浏览器的 `zhikanshu-b-complete-v1` 中。使用不同端口或 file:// 打开会形成不同的存储来源。需保留体验数据时，在“我的 → 备份与同步”中导出 JSON。

## 6. 与线上版本的关系

本包使用本轮冻结的清爽蓝应用源码，`dist/index.html` 与对应的清爽蓝站点构建保持一致。开发包额外提供独立构建工具、素材导出和交接说明；对应提交、发布信息与 HTML 校验值见 `PROVENANCE.json`，开发包检查记录见 `docs/VALIDATION.md`。

静态站点可直接部署 dist/。本包未携带已有站点的部署身份、Git 历史、访问凭据或浏览器个人数据。

线上预览：https://zhikanshu-suya-b-1211.linjayce2099.chatgpt.site/

先修改 src/，再运行构建。不要只改 dist/index.html，否则下一次构建会覆盖手工修改。
