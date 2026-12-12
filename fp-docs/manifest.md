# FeaturePilot Manifest

Schema: fp-manifest/v2
Generated: 2026-12-12T14:30:26+08:00
Project root: `.`
FP docs root: `fp-docs/`
Git SHA: 1f2a30b4227489148f24fa7864e065d808d2876b
Working tree: dirty

## Precedence

判断当前行为时，以当前源码和实际命令输出为准。确定目标行为时，以用户指令和已批准的当前变更文档为准。

## Settings Files

| File | Role | Authoritative For | When To Read | Status |
| --- | --- | --- | --- | --- |
| `settings/agent.md` | 工作流策略 | 通用约束和外部文档指针 | 涉及项目工作流时 | missing |
| `settings/frontend.md` | 客户端设置 | 界面实现和视觉验收 | 修改界面、页面或核对客户端规范时 | present |
| `settings/backend.md` | 数据和服务设置 | 服务、数据和安全边界 | 涉及数据、网络或权限时 | missing |
| `settings/code-standards.md` | 项目代码规范 | 按应用根目录限定的工程规则 | 仅在对应应用的 `Project rule sources` 已登记时 | present |
| `settings/prototype-style.md` | 原型样式参考 | 原型视觉和交互约束 | 生成原型时 | missing |

## Code Map

| Provider | Status | Version | Index Path | Last Checked | Use As |
| --- | --- | --- | --- | --- | --- |
| CodeGraph | ready | 1.6.4 | `.codegraph/` | 2026-12-12T14:30:26+08:00 | navigation-hint-only |

## Intel Artifacts

| File | Purpose | When To Read | Freshness | Sources |
| --- | --- | --- | --- | --- |
| `intel/project-facts.md` | 可选事实缓存 | 查询验证方法或不明显的工程边界时 | missing | 经批准的轻量调查 |
| `intel/.freshness.json` | 事实缓存的元数据 | 计算实时新鲜度时 | missing | 仅与事实缓存同时生成 |
| `intel/unknowns.md` | 项目级待确认事项 | 已登记相关内容时 | missing | 人工维护，单独批准 |
| `intel/decisions.md` | 项目级决定 | 已登记相关内容时 | missing | 人工维护，单独批准 |

## External Project Docs

| File | Priority | Notes |
| --- | --- | --- |

## Critical Unknowns

- 暂无已登记事项。

## Consumption Rules

- 先读本清单，再按 `When To Read` 选择当前阶段必要的最小范围。禁止批量读取设置和事实缓存。
- UI 修改按需读取 `settings/frontend.md`，数据和服务修改按需读取 `settings/backend.md`。生成原型时才读取 `settings/prototype-style.md`。
- 代码地图和事实缓存仅用于定位。实时索引状态优先于清单记录。编辑前复核相关源码，声明验证结果前重新运行对应检查。
- 引用路径缺失时，依赖该路径的内容视为过期。根据 `.freshness.json`、当前源文件和生成内容实时判断过期或编辑冲突，不依赖历史结论。
