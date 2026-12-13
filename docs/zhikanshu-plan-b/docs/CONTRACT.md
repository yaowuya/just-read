# 只看书 · 清爽蓝模块与 API 约定

适用开发包：1.4.0 · 2026-12-12（Asia/Shanghai）

本文描述当前网页原型的模块接口与行为约束。视觉规则见 VISUAL_UPDATE.md，功能与数据范围见 DESIGN.md，启动和构建方式见根目录 README。

## 1. 模块与加载顺序

| 文件 | 对外职责 |
|---|---|
| src/icons.js | 提供 `window.READING_ICONS`，保存功能 SVG 几何、名称和分类 |
| src/brand.js | 提供 `window.ZKS_BRAND`，包括名称与内嵌品牌 PNG |
| src/data.js | 提供 `window.FULL_DATA`，保存初始归档书目、正文与书源摘要 |
| src/app.js | 创建 `window.App`，提供状态、事件、路由、公共组件及主要页面 |
| src/sources.js | 书源管理、导入、批量操作和换源流程 |
| src/reader.js | 阅读、目录、笔记书签、位置恢复和排版流程 |

脚本按 **icons → brand → data → app → sources → reader → `App.start()`** 的顺序组合。CSS 顺序为 **base → sources → reader**；base.css 是独立主样式，不拼接旧版样式文件。Node 与 Python 构建采用相同顺序，将代码和品牌图像内嵌到 dist/index.html。

## 2. 数据与状态

`App.data` 指向初始 `FULL_DATA`。`App.state` 保存持久业务数据，`App.ui` 保存当前任务状态。

| App.state 字段 | 含义 |
|---|---|
| version | 本地数据结构版本，仍为 1，独立于开发包版本 |
| books / sources | 书籍和书源 |
| notes / bookmarks / drafts | 摘记数组、书签数组与草稿对象 |
| settings | 外观、字号、行距、字体、纸张、翻页方式、边距、段距与自动收起 |
| shelf | 阅读状态筛选、排序、网格／列表选择 |
| lastBookId / history / searchHistory | 上次阅读书籍、阅读历史与搜索历史 |
| cache / stats | 本地内容记录与统计；stats.seconds 为累计阅读秒数 |
| profile | 个人页信息，初始名称为“书友” |
| webdav | 配置信息，不表示已连接真实同步服务 |

默认排版为 22 px、1.95 行高、宋体、暖纸、左右翻页、26 px 页边距、22 px 段距，autoHide=true。App 外观默认 `settings.appearance='system'`，与独立保存的 `settings.readerTheme` 分开；外观选项仅在设置中提供。

持久化键为 **`zhikanshu-b-complete-v1`**。恢复备份或提交失败时，state 可能被替换，应动态读取它，不长期持有旧引用。ui 中的 route、activeBookId、navStack、sheet、选择集合、搜索状态及演示场景不直接作为业务数据持久化。

外观使用独立迁移标记 `zhikanshu-b-appearance-system-v1`，值为 `1`，不加入备份 schema。首次缺少标记时，将旧 light／dark 改为 system，保存成功才记完成；其他业务字段与阅读纸张不改。后续设置中的明确选择保留；用户显式恢复备份成功后也记完成，恢复的外观配置不会再次被迁移。旧数据无效或保存失败时不覆盖原数据、不记标。

书籍保留 id、title、author、sourceId、chapters、toc、tocCount、variants、position 等字段。正文每章含 title 与 paras；位置为 `{chapter, offset}`，offset 按 JavaScript 字符串索引，即 UTF-16 单元计算，不是页码。tocCount 是归档目录基准，不能用缓存章数替代。书源历史 status 与当前 liveStatus 分开表达；配置摘要是数据，不执行其中脚本。

## 3. 核心 API

### 页面与事件

- `A.views[route] = () => html`：注册页面渲染函数。
- `A.navigate(route,options={})`：关闭弹层、调用离开钩子、维护返回栈并渲染。选项包括 bookId、back、reset、pop、scrollTop；pop 与 scrollTop 用于恢复已有返回记录。
- `A.render()`：渲染当前页面、更新容器状态和主导航、应用外观，再调用 afterRender；不会自动关闭已有弹层。
- `A.updateAppearance()`：更新外观 CSS、设置按钮 aria／class 状态及工作台说明。系统主题事件只调用此接口，不调用 render 或 refreshSheet，不重建正文、弹层或输入。
- `A.onLeave[route]` / `A.afterRender[route]`：清理事件、取消任务或完成渲染后初始化。
- `A.actions['模块:动作'](element,event)`：由 data-action 点击分发，标识通过 data-id 等属性传入。
- `A.inputs[...]` / `A.changes[...]`：分别处理 data-input、data-change 对应的输入和变更事件。

主导航为 shelf、discover、profile。阅读、详情、书源、记录、设置和备份等任务页按实际入口返回，保留书籍身份及页面上下文；阅读页隐藏主导航。

### 持久化与反馈

- `A.commit(mutator,{message,undo}={})`：保存旧状态、执行修改并持久化；失败回退并返回 false，成功返回 true。不能在 false 后显示成功。
- `A.persist()`：直接保存状态，失败返回 false 并提示未保存；阅读位置等调用者需处理失败边界。
- `A.toast(message,{actionLabel,onAction,persistent=false}={})`：普通提示 **3600 ms**，带操作提示 **8000 ms**；持久提示由用户关闭。
- `A.download(filename,text,mime='application/json')`：创建文件下载并返回是否成功，仅在明确用户操作后调用。
- `A.date(timestamp)`：按 Asia/Shanghai 输出中文日期。

撤销仅恢复此次操作的目标，不回滚期间发生的其他编辑。异步回调检查当前页面、书籍、来源和任务身份；被取消或替代的任务不能重新打开旧弹层或覆盖新内容。

### 弹层与确认

- `A.sheet(id,title,renderFn,options={})`：一次显示一个弹层。renderFn 返回 HTML；options.onClose 处理关闭，options.className 指定主题类。
- `A.refreshSheet()`：重新生成当前弹层并保留内容滚动位置；需要保留的输入应写入草稿或状态。
- `A.closeSheet()`：执行关闭回调，恢复背景交互与合理焦点。
- `A.confirm({title,body,confirmLabel='确认',danger=false,onConfirm})`：通用确认；body 由调用者准备安全 HTML，确认后关闭弹层再执行回调。

弹层打开时背景不可交互。关闭、返回和 Esc 遵守同一草稿策略，不把关闭弹层等同丢弃未保存内容。

## 4. 公共 UI 与品牌

| API | 说明 |
|---|---|
| A.esc(value) | 转义书名、来源名、用户输入等外部文字 |
| A.icon(name,size=22) | 从 READING_ICONS 生成装饰 SVG；操作名称由按钮提供 |
| A.brand() | 从 ZKS_BRAND.icon 生成 28 px 翻页如飞标记与“只看书”文字 |
| A.cover(book,extra='') | 生成 CSS 排版书封 |
| A.book(id=activeBookId) / A.source(id) | 获取当前状态中的书籍或来源 |
| A.button(action,label,extra='') | 生成通用操作按钮 |
| A.row(icon,title,sub,action,extra='') | 生成列表操作入口 |
| A.empty(icon,title,text,actionsHtml='') | 生成空状态与下一步入口 |

当前品牌为 1.4.0「翻页如飞」PNG，用于页头、个人页和构建产物。assets/brand/ 保留原图及 11 种尺寸，运行时读取 src/brand.js 中的 128 px 内嵌图。export:assets 不覆盖品牌目录，修改导出图片不会自动更新内嵌图。

白天为白底 `#FFFFFF`、主文字 `#19243A`、次级文字 `#606E84`、操作色 `#1769DB`、选中底 `#EAF3FF`。夜晚使用 `#131B28` 页面、`#1C2738` 面板和 `#79B8FF` 操作色。暖纸阅读独立保持 `#F6EED9`；完整变量见 CSS 和 VISUAL_UPDATE.md。

阅读刷新、顶部返回与更多、底部主工具统一使用 `var(--read-text)`，悬停为中性色。书架、发现、我的页头和工作台不再提供直接日夜按钮，设置保留白天／夜晚／跟随系统选择。

公共类包括 .page、.page-header、.body-scroll、.primary、.secondary、.icon-button、.field、.row、.chip、.segment、.notice、.sticky-actions。公共主次按钮最小高 44 px；功能图标采用 24 单位视框与 1.7 px 描边。阅读、书源和笔记专有组件分别使用 reader-、sources-、notes- 前缀。

## 5. 模块连接

| 入口 | 行为 |
|---|---|
| book:read → A.read(bookId) → A.openReader(bookId) | 进入书籍并恢复阅读位置 |
| reader:source → A.openSourceSwitcher(bookId) | 打开换源；本地书籍提示无需换源 |
| A.readerRepaint({preservePosition:true}) | 换源或排版后重新布局并保留字符锚点 |
| sources:open / sources:import | 打开书源管理或导入 |
| sources:switch / sources:show | 打开候选源或来源详情 |
| reader:catalog / reader:notes / reader:type | 打开目录、笔记书签与排版 |
| reader:refresh / reader:tools | 刷新当前章节，或同时切换上下工具 |
| notes:open | 进入全部笔记与书签 |
| local:import / backup:open / settings:open | 本地文件、备份和设置入口 |

换源同步更新来源、正文、目录当前项、记录定位和刷新对象，不先删除原有缓存。刷新失败保留原文和位置。导入与恢复先校验、预览，再提交；非法文件或保存失败不能污染旧数据。

## 6. 原型边界

数据来自 2026-12-11 归档：7 本默认书籍、6 个默认来源、11 次历史查询、882 条配置摘要。现代作品仅有书目与部分目录；阅读正文使用公版归档和选段。搜索、来源状态、刷新不能当作实时服务，规则脚本不执行。

TXT、JSON 配置与本地备份形成实际本地操作路径；EPUB 解析、真实书源引擎及 WebDAV 同步尚未接入。异常场景由页面外的控制触发，不作为网络检测事实。功能验证和发布信息分别见设计说明与交付记录，不能由视觉更新自动推定。
