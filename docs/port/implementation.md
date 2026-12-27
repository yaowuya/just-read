# 只看书 · Android 移植与架构

功能参照本地 Flutter 版 Read Pilot，原生界面使用「方案 B 清爽蓝」1.4.0。新装进入空书架，升级保留已有书库。应用外观默认跟随 Android，也可固定为白天或夜晚。阅读页默认随应用进入夜间时使用夜读纸色，回到白天恢复手选纸色；关闭「自动切换夜间纸色」后始终使用手选纸色。外观变化不会改写已保存的纸色。原型用于对照设计，运行时使用原生 Compose、Android 文本布局和文件选择器。APK 不需要 Flutter 或网页运行时，也不携带设计包里的归档书目和书源规则。

## 谁负责什么

| 模块 | 职责与约束 |
| --- | --- |
| [JustReadRoot](../../app/src/main/java/app/justread/ui/JustReadRoot.kt) 与 [ui/screens](../../app/src/main/java/app/justread/ui/screens) | 读库、失败重试、主题、导航、页面输入及用户确认。主导航保留三个标签，任务页面按原路径返回。 |
| [LibraryViewModel](../../app/src/main/java/app/justread/ui/LibraryViewModel.kt) | 组织搜索、联机读取、导入预览、进度更新和明确的备份状态；恢复结果不再依赖全局忙碌标记。 |
| [LibraryRepository](../../app/src/main/java/app/justread/data/LibraryRepository.kt) 与 [LibraryStore](../../app/src/main/java/app/justread/data/LibraryStore.kt) | 仓库串行化写入，持久化成功后再发布 StateFlow。书架、设置、笔记和位置在小索引中，书源在两代独立文件中轮换，正文按章存放。读取旧版单文件后迁移；索引损坏不会被当成新用户覆盖。 |
| [reader](../../app/src/main/java/app/justread/reader) 与 [ui/reader](../../app/src/main/java/app/justread/ui/reader) | StaticLayout 同时负责测量和绘制。首行缩进通过独立边距传入，选区偏移直接对应正文。位置由章节、段落和 UTF-16 字符偏移确定，换字号或屏幕尺寸后重新计算页码。章节加载成功后才切换正文与位置。 |
| [EditionMatch](../../app/src/main/java/app/justread/data/EditionMatch.kt) 与 [LocalBackup](../../app/src/main/java/app/justread/data/LocalBackup.kt) | 优先匹配唯一的规范化章名；只有序号、重名或书目信息不一致时需确认。换归档保留原目录分母，旧笔记仍指向原文。旧版跨归档恢复按目录和原文字段的 SHA-256 核验，只在确实有两个本机版本时提供离线切换。完整的历史书目和正文只作为测试样本。 |
| [SourceQueries](../../app/src/main/java/app/justread/data/SourceQueries.kt)、[SearchAccumulator](../../app/src/main/java/app/justread/data/SearchAccumulator.kt) 与 [source](../../app/src/main/java/app/justread/source) | 网络请求、规则解析与搜索展示分开。搜索最多 24 个并发任务，按来源和书址增量去重，首批立即展示，密集结果最多每 150 ms 发布一次，结束时刷新尾批。定时校验按批次轮换，每批至多 16 个。手动校验按用户确认的选择范围执行。两种校验最多各用 4 个工作协程，同一时间只跑一个批次。 |
| [importing](../../app/src/main/java/app/justread/importing)、[BackupCodec](../../app/src/main/java/app/justread/data/BackupCodec.kt) 与 [ReadPilotBackup](../../app/src/main/java/app/justread/data/ReadPilotBackup.kt) | 限制文档和解压大小，拒绝 DRM。解密、格式检查和引用校验先于恢复确认。原生密码备份使用 PBKDF2-HMAC-SHA256（210,000 次）和 AES-256-GCM，每次生成随机盐和 IV。 |
| [rss](../../app/src/main/java/app/justread/rss) | RSS、Atom、JSON 定义预览与选择。类型 3 在手动获取时识别，不自动轮询；订阅翻页有同源、页数和条数限制。 |

## 关键取舍

- **读进度不应重写整包书源**。只改变位置或设置时复用当前书源文件。更新规则时写完新一代并同步磁盘，再原子替换索引。索引和正文不是一个跨文件数据库事务；测试覆盖新书源文件写入失败、损坏索引保护与旧文件迁移，不把它等同于所有断电场景。
- **移出书架不等于删除数据**。仅改变书架可见性。撤销针对本次操作的对象；保存笔记和清除对应草稿在同一份索引写入，其他草稿不受影响。
- **书源配置不是可信程序**。仅支持文字书源及受限的规则子集。请求限制来源、地址、大小、重定向和超时；HTTPS 使用系统信任链。脚本由 Rhino 解释执行，限制时间、源代码和输出，禁止 Java 对象桥及脚本直接联网。它没有独立进程或独立堆隔离，不能承诺所有 QuickJS 脚本都可运行。只导入可信来源的规则。
- **书源运行时的对齐范围**。规则字段支持沙箱内联 `{{...}}`、整段 `<js>` 和列表 `@js:`；请求模板支持 `<1,2,3>` 页选择和受限 `retry`，搜索只使用显式声明的重试。`@put/@get` 变量按书保存，只换一章时随章节保存，并在详情、目录、正文和换源目标之间复用。只换一章或切归档时，当前章的笔记和标注只有在新区段可唯一核对时才迁移，否则保留原记录；只换一章的结果中给出未迁移数量。整本换源按目录对应章节迁移笔记，阅读章内无法唯一定位的笔记按原段落序号回退，未匹配标注保留并计数。
- **换源的查找与写入分开**。[查找会话](../../app/src/main/java/app/justread/ui/SourceChangeSession.kt)可在关闭面板后继续，应用进程退出会终止未完成任务。单书全范围结果按书存在[本机缓存](../../app/src/main/java/app/justread/data/SourceCandidateCache.kt)，不限于查找时的章节；重新打开时排除当前、已停用或规则已改的来源。从缓存选中目标时只重取该源的目录；应用换源前仍复核正文、原版身份和阅读锚点。新目录确有可读后续时，清除旧目录的完读标记。
- **封面不阻塞入架**。网络书第一次放入书架时，只在后台请求已有的同源封面地址。下载失败或图片无效时显示排版书封；列表仅从磁盘读取缓存，不在滚动时发送网络请求。
- **订阅定义按原始契约保存**。RuleSub 的自动更新标记与 64 位更新时间是供互操作的元数据；导入配置不是同意自动请求。导入、编辑、移动和导出均保留这两个字段。
- **控制架构复杂度**。保留单应用模块和统一写入口，拆出可单测的存储、备份、检索和版本匹配逻辑，不为迁移另加数据库、服务端或登录依赖。仓库和 ViewModel 仍承接较多流程；是否继续拆分应以实际耦合、写入规模和设备数据为依据。

[开发与构建](../development.md) · [迁移对照](migration.md) · [验证范围和限制](verification-0.2.1.md)
