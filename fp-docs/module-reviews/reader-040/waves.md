# Review Waves

| Wave | Owned targets/integrations | Dimensions | Depends on | Status | Evidence |
| --- | --- | --- | --- | --- | --- |
| `W01` | `:app` 原生入口、Shell、书架、设置 | 基线、生命周期、控件反馈、日夜、横屏、大字、宽屏 | none | complete | 两变体构建与 Lint；设备 A01–09、E01–05；MR-F015 |
| `W02` | 系统文件选择器、导入、备份、仓库及索引 | 预览、兼容、合并、回执、故障保留 | W01 | complete | C01–11、组件探针、调用链；MR-F002、MR-F004、MR-F011 |
| `W03` | ReaderContent、ChapterText、目录、笔记、计时 | 锚点、重排、完读记录、自动与实体键翻页 | W01,W02 | complete | A03、B01–14、实际页码和截图；MR-F001、MR-F003、MR-F005、MR-F006 |
| `W04` | 本地漫画、MediaPlayer、中文朗读与进度队列 | 坏文件、生命周期、暂停、定位、连读、旋转 | W02,W03 | complete | D03–14、MediaProbe；MR-F007、MR-F008、MR-F009、MR-F010、MR-F016。平台语音及真实听感另列未验证 |
| `W05` | 写入、规则映射、查找与书源管理、发现订阅 | 成本、范围边界、空态、网络限制及界面性能 | W01,W02,W03 | complete | D01–02、host01、SourceRuleTest、SearchAccumulatorTest、设备帧和内存；MR-F012、MR-F013、MR-F014。外站未运行 |

## Candidate Reconciliation

| Candidate | Source agent/wave | Current-source verification | Supplementary proof | Disposition | Stable Finding ID |
| --- | --- | --- | --- | --- | --- |
| 完结记录缺失 | Standards、导航 / W03 | 写入 finished 与读完事件分离 | 38–41b | confirmed | MR-F001 |
| 同名文件无预警 | 导航 / W02 | 预览只看旧书架，提交逐本更新 | B 先于 A，44–47 | confirmed | MR-F002 |
| 步骤完成后完全没有提示 | 导航 / W02 | 实际回执有新增数量 | 45 明确为 1 | rejected | N/A |
| 旧位置错页 | Spec / W03 | 新旧坐标语义不同，缺少迁移 | 显示 1000 → 原文 2000，69–73 | confirmed | MR-F003 |
| 正文与导航审查的旧锚点问题 | 正文、导航 / W03 | 同一个加载与定位链 | 同一最小案例 | duplicate | MR-F003 |
| 重叠标注恢复后无法再导出 | 持久化 / W02 | 按 ID 合并破坏范围约束 | 94–102，移除测试冲突后再导出 | confirmed | MR-F004 |
| 同源显示位置跨页 | Standards / W03 | 判页只看原文偏移 | 75–80、host01 | confirmed | MR-F005 |
| 卷页误显排版中、自动停止 | Spec / W03 | 定时只覆盖普通正文 | 81–85 | confirmed | MR-F006 |
| 漫画转屏状态丢失 | 媒体 / W04 | 视口作为重建键 | 116–118，页码保留 | confirmed | MR-F007 |
| 保存失败后同位置不补交 | 媒体 / W04 | 回调仅入队，saved 已更新 | MediaProbe 两种对象 | confirmed | MR-F008 |
| 进度失败重试的并发复核 | 持久化 / W04 | 同一入队和去重根因 | 同一回调契约 | duplicate | MR-F008 |
| 失败定位也会保存目标 | 媒体 / W04 | 普通失败无 reject，随后 checkpoint | MediaProbe 两分支，排除已明确不可定位 | confirmed | MR-F009 |
| 目录打断连读 | 媒体 / W04 | 完成扣额后提前返回 | SpeechQueue 对照索引 0 和 1 | confirmed | MR-F010 |
| 刷新时跨文件提交 | 持久化 / W02 | 缓存文件先完成替换，原索引继续引用该路径 | 已有缓存直读分支，静态条件性证据 | confirmed | MR-F011 |
| 规则中间映射膨胀 | 正文 / W05 | 每次变化保留三元组 | 有限样本实测 1585152 字节 | confirmed | MR-F012 |
| 完整索引写放大 | Standards、Spec、持久化 / W05 | IO 串行写入，分槽书源未变 | host01 四档按书数实测 | confirmed | MR-F013 |
| 书源重复扫描 | 导航 / W05 | 查询中未复用状态索引 | host01 有无历史对照 | confirmed | MR-F014 |
| 底栏遮挡首行菜单与横屏续读 | 设备 / W01 | 导航绘制在网格之上，仅末尾留白 | 145–151，实际触点切页两次 | confirmed | MR-F015 |
| 本实例播放进度快于时钟 | 设备 / W04 | 直接显示平台采样值 | 两种采样率，三档控制 | confirmed | MR-F016 |
| 可据此确定所有设备倍速错误 | 设备 / W04 | 未见应用重复乘倍速 | 缺实体对照，不能外推 | rejected | N/A |
| 替换后选区暂停定位必为缺陷 | 正文 / W03 | `ReaderMark.offset` 明确对不匹配的显示文本停用，已有测试约束 | `ReaderMarkParityTest`，宜补原因说明 | rejected | N/A |
| 位置队列自身乱序 | 持久化 / W02 | 单消费者按发送顺序处理 | 六次快速退出重开均正确。慢盘下新会话读取尚未提交的旧快照另列待测 | rejected | N/A |

候选结论仅针对表述和限定条件。具体调用点、风险、处置和回退见各问题文件。本机 `artifacts/qa-2436b07/` 下的设备操作清单（`acceptance.md`） 和 主机探针输出（`perf/host01.txt`） 是本机证据。无受控修复波次。
