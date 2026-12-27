# Module Review: reader-040

## Current Status

- State: `COMPLETE_WITH_AWAITING`
- Mode: `review-only`
- Current wave: `N/A`
- Snapshot: `2436b07e025aa9a62c34135468bd255aa8cbb51e` · tree `38ac39e60035fa392f04652e58d8e9bebd1fc45b`，工作区新增本评审目录和 Git 忽略的本机证据。

## Quick Summary

- Targets: 原生 `:app` 书架、阅读、文件、媒体及直接数据和书源集成。
- Scope: `cb24ca0...2436b07`，涵盖迁移前已存在、当前仍影响使用的路径。见[完整报告](summary.md)和[问题复核记录](waves.md)。
- Evidence: 这是对 `2436b07` 的审查快照。文中 `artifacts/` 下的证据仅在验收机上可用，未随 Git 提交。MuMu 验收入口为 `artifacts/qa-2436b07/README.md`。
- Findings: 16 项待确认，High 2、Medium 12、Low 2。没有修复或变更产品。
- Next: 先确认 MR-F003 的旧坐标识别和 MR-F004 的冲突处理策略。两项未解决前建议仅试用。

## Canonical Artifact Manifest

| Order | File | Owner |
| ---: | --- | --- |
| 1 | `scope.md` | 目标、集成范围、排除项、授权 |
| 2 | `baseline.md` | 基线、命令、测试与可观察契约 |
| 3 | `waves.md` | 波次、证据、反证和去重 |
| 4 | `findings/MR-F001.md` | 完读足迹 |
| 5 | `findings/MR-F002.md` | 同批导入冲突 |
| 6 | `findings/MR-F003.md` | 旧坐标兼容 |
| 7 | `findings/MR-F004.md` | 标注恢复后无法导出 |
| 8 | `findings/MR-F005.md` | 长替换跨页书签 |
| 9 | `findings/MR-F006.md` | 卷页自动翻页 |
| 10 | `findings/MR-F007.md` | 漫画转屏 |
| 11 | `findings/MR-F008.md` | 媒体进度异步回执 |
| 12 | `findings/MR-F009.md` | 音频定位异常 |
| 13 | `findings/MR-F010.md` | 朗读目录与连读 |
| 14 | `findings/MR-F011.md` | 正文和索引跨文件一致性 |
| 15 | `findings/MR-F012.md` | 净化映射内存 |
| 16 | `findings/MR-F013.md` | 索引写放大 |
| 17 | `findings/MR-F014.md` | 书源筛选 |
| 18 | `findings/MR-F015.md` | 大字号和横屏触控遮挡 |
| 19 | `findings/MR-F016.md` | MuMu 播放时间偏差 |
| 20 | `summary.md` | 汇总结论、待决策和验证状态 |
| 21 | `.fp-module-review/progress.md` | 只追加的过程记录，不拥有问题状态 |

## Finding Counts

| State | Critical | High | Medium | Low | Total |
| --- | ---: | ---: | ---: | ---: | ---: |
| candidate | 0 | 0 | 0 | 0 | 0 |
| confirmed | 0 | 0 | 0 | 0 | 0 |
| awaiting-user-confirmation | 0 | 2 | 12 | 2 | 16 |
| approved | 0 | 0 | 0 | 0 | 0 |
| fixed | 0 | 0 | 0 | 0 | 0 |
| rejected | 0 | 0 | 0 | 0 | 0 |
| blocked | 0 | 0 | 0 | 0 | 0 |

## Resume Entry

先核对本清单的每一份文件及唯一性，再读 `.fp-module-review/progress.md` 的末条记录和基线指纹。发生版本、证据、环境或授权变化时按相关波次重新验证。仅在收到明确的编号和行为授权后进入修复。
