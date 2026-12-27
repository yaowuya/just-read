# Module Review Progress

此文件按时间追加，仅用于恢复过程；结论以各 Finding 文件为准。

## Event 2026-12-28T05:34+08:00

- State: `REVIEWING`
- HEAD: `2436b07e025aa9a62c34135468bd255aa8cbb51e`
- Worktree fingerprint: `38ac39e60035fa392f04652e58d8e9bebd1fc45b`，起始工作区干净。
- Scope/config fingerprints: `app/src/main 9d63ddc`、`app/src/test 8015ac9`，详见 `artifacts/qa-2436b07/logs/source.json`。
- Wave/finding: `W01`
- Command/result: `git diff cb24ca0...HEAD --shortstat` 96 文件；APK 与交付 SHA-256 一致。全量回归已启动。
- Changed/protected paths: 未改动产品与现有测试，验证环境使用 MuMu 8。
- Evidence freshness: fresh
- Next: 核对两种构建的测试报告和设备操作实际结果。

## Event 2026-12-28T06:42+08:00

- State: `TRIAGING`
- HEAD: `2436b07e025aa9a62c34135468bd255aa8cbb51e`
- Worktree fingerprint: `38ac39e60035fa392f04652e58d8e9bebd1fc45b`，新增本审查路径。
- Scope/config fingerprints: `app/src/main 9d63ddc`、`app/src/test 8015ac9`、`app/build.gradle.kts 31a0881`。
- Wave/finding: W01–W05，MR-F001 至 MR-F016。按候选去重，记录设备、组件和静态证明等级。
- Command/result: 两变体各 465 项；交付包 QA8 跨页书签、分卷、导入、重叠标注、实体键、媒体和自适应界面实测。十次进程冷启动中位 321 ms，点击翻页 320 帧。未注入实际设备存储失败。
- Changed/protected paths: 仅审查材料和本机验收证据，测试用冲突 B 已移除，再次导出可读。QA8 系统设置已恢复。
- Evidence freshness: fresh
- Next: 对照滑动及快速重开、校验报告、基线、台账及附件。

## Event 2026-12-28T06:44+08:00

- State: `VERIFYING`
- HEAD: `2436b07e025aa9a62c34135468bd255aa8cbb51e`
- Worktree fingerprint: `38ac39e60035fa392f04652e58d8e9bebd1fc45b`，产品基线不变。
- Scope/config fingerprints: 见 `baseline.md` 及 `logs/source.json`。
- Wave/finding: W01–W05，16 份独立记录，未进入 FIXING。
- Command/result: 24 次横滑、6 次快速退出重开均回到预期页，累计 1300 帧，目标包没有 am_crash 或 am_anr。11 次退出均为强停。
- Changed/protected paths: 仅审查目录、本地设备记录和临时构建输出。QA8 已回到书架，其他实例未操作。
- Evidence freshness: fresh
- Next: 校验模块报告、截图、测试归档与包内容，按实际结果记录结案状态。

## Event 2026-12-28T06:47+08:00

- State: `COMPLETE_WITH_AWAITING`
- HEAD: `2436b07e025aa9a62c34135468bd255aa8cbb51e`
- Worktree fingerprint: `38ac39e60035fa392f04652e58d8e9bebd1fc45b`，已跟踪文件及暂存区无变更。只有评审路径下的 22 个文件未跟踪。
- Scope/config fingerprints: `logs/source.json` 的 6 个 Git 对象均已核对，交付 APK SHA-256 `1ffbf90cb1f3f4dec6d156bf3e4c254a83ce9121bf54a4df44b097562f1bd1ba`。
- Wave/finding: W01–W05 结束，MR-F001 到 MR-F016 均待确认。没有产品修复授权。
- Command/result: `ledger module-review-check` 首次提示尚缺 summary.md，补齐后 VERIFYING 检查 16 项、0 错误，可带待确认项结束。`python -I -X utf8 artifacts/qa-2436b07/work/check.py` 将过长的中文断言行拆开后通过。校验各 465 个用例、两套 Lint、193 张 PNG、191 份 XML、问题归属及链接，源码和交付 APK 未改。
- Changed/protected paths: 仅本评审目录、忽略的证据与构建输出。设备保留测试材料，系统配置还原，应用停在书架。
- Evidence freshness: fresh at 2436b07
- Next: 如需进入修复，先明确授权 MR-F003、MR-F004 的行为与数据保留方案，不自动提交或发布。
