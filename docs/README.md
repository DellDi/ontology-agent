# 文档总索引

> 按「系统基线（Living Specs）」「运行与环境」「需求说明（Requirements）」「实施计划（Plans）」「验收与实施回执（Acceptance）」「历史归档（Archive）」组织 `docs/` 下全部文档；任何实现细节与当前状态以对应源码及标注环境的最新验收回执为准，详见 [AGENTS.md](../AGENTS.md) 与 [README.md](../README.md)。

## 目录与命名规范

- **Living Specs（长期有效，原地更新，不带日期后缀）**：位于 `docs/` 根目录、`docs/architecture/`、`docs/data-contracts/`、`docs/runbooks/`，采用小写 kebab-case。
- **阶段性文档（需求、计划、验收、归档，统一精确到日）**：位于 `docs/requirements/`、`docs/plans/`、`docs/acceptance/`、`docs/archive/`，统一采用 **`<topic>-YYYY-MM-DD.md`** 命名格式（ISO 日期后缀精确到日，避免无连字符日期或日期插在文件名中间）。

---

## 系统基线（Living Specs）

### 架构总纲与运行时基线（`docs/architecture/`）

- [architecture/platform-abstraction-roadmap.md](./architecture/platform-abstraction-roadmap.md)：**路线 B 平台化抽象与通用本体底座演进总纲**（B1–B4 蓝图、架构红线与 Text-to-SQL 裁决）。
- [architecture/ontology-agent-runtime.md](./architecture/ontology-agent-runtime.md)：本体契约、时间语义、受治理工具边界、A/B/C/D 分阶段基线与 V33–V37 当前运行状态。
- [architecture/java-architecture-baseline.md](./architecture/java-architecture-baseline.md)：`backend-java` 模块化单体分层规范、类型边界、Spring AI 隔离规则与 ArchUnit 架构门禁。
- [architecture/multi-domain-runtime-architecture.md](./architecture/multi-domain-runtime-architecture.md)：多领域运行时内核（Capability、Job Pin、Scope、Evidence/Conclusion 契约）与新领域接入标准。

### 数据与语义契约（`docs/data-contracts/`）

- [data-contracts/easyv-ai-generation-ontology-v1.md](./data-contracts/easyv-ai-generation-ontology-v1.md)：EasyV AI 大屏生产领域首个本体 V1 设计与只读域能力边界基线。
- [data-contracts/cube-semantic-baseline.md](./data-contracts/cube-semantic-baseline.md)：Property 领域进入 Cube 语义层的项目口径与尾欠口径收费指标契约（随 Property 域封存待恢复）。
- [data-contracts/graph-sync-baseline.md](./data-contracts/graph-sync-baseline.md)：Property 领域 Neo4j 图谱层首批实体、关系边与受控同步来源基线。
- [data-contracts/graph-sync-operating-model.md](./data-contracts/graph-sync-operating-model.md)：Java Graph Sync 从冻结 PostgreSQL canonical facts 构建按版本隔离 Neo4j 投影的运行模型。

---

## 运行与环境

- [environments.md](./environments.md)：本地开发（3000）与公司验收 `easyv-dev`（3100）的环境隔离、数据快照来源、账号体系与防错护栏（**操作前必读**）。
- [local-infrastructure.md](./local-infrastructure.md)：本地 Docker Compose 基础设施拓扑（PostgreSQL 18、Redis 8、Cube、Neo4j 5）与宿主机联调约定。
- [easyv-dev-deployment.md](./easyv-dev-deployment.md)：`easyv-dev` 共享平台库内部演示部署、V11–V37 运维发布边界、备份清理及历史发布回执。
- [deployment.md](./deployment.md)：自托管生产容器拓扑（`compose.prod.yaml`）、preflight 检查、Flyway 独立迁移与健康诊断指南。
- [runbooks/graph-sync-operations.md](./runbooks/graph-sync-operations.md)：Java Graph Sync 管理/系统 API、故障排查顺序与按冻结集合重放恢复 Runbook。

---

## 需求说明（`docs/requirements/`）

- [requirements/platform-focus-and-b3-dynamic-ontology-2026-11-30.md](./requirements/platform-focus-and-b3-dynamic-ontology-2026-11-30.md)：**★ 当前主入口 — 近期落地需求重点、B2 收口/B2.5 边界、B3 动态本体管理与动态集成核心需求说明**。
- [requirements/governed-text-to-sql-2026-11-28.md](./requirements/governed-text-to-sql-2026-11-28.md)：受治理的 Text-to-SQL、参数化查询、类型化结果与本体闭环设计参考（自由 SQL 搁置，排期以路线 B 为准）。
- [requirements/workspace-ui-redesign-2026-10-29.md](./requirements/workspace-ui-redesign-2026-10-29.md)：工作台暖白与陶土橙视觉改版方向与信息层级基准（参考图：[workspace-warm-visual-reference.png](./requirements/assets/workspace-warm-visual-reference.png)）。
- [requirements/easyv-business-questions-2026-10-10.md](./requirements/easyv-business-questions-2026-10-10.md)：EasyV 自然业务问题清单、带业务语义的布局复用验收标准与多轮复验判定记录。
- [requirements/easyv-quality-evaluation-2026-10-10.md](./requirements/easyv-quality-evaluation-2026-10-10.md)：EasyV 生成质量闭环评估的价值定义、问题集、P0/P1 字段补采优先级与验收口径设计。

---

## 实施计划（`docs/plans/`）

- [plans/route-b-execution-plan-2026-11-30.md](./plans/route-b-execution-plan-2026-11-30.md)：**★ 当前排期主入口 — 路线 B 落地实施计划（阶段 0 主干同步与 B2 收口 → 阶段 1 真源验收 → Gate 1 B2.5 决策 → 阶段 3 B3 动态本体与 Cube 热编译）**。
- [plans/d-batch-screen-review-plan-2026-10-31.md](./plans/d-batch-screen-review-plan-2026-10-31.md)：D 阶段「一批大屏的检查与改进」闭环实施计划、能力边界与待验收项。
- [plans/workspace-ui-improvement-plan-2026-10-29.md](./plans/workspace-ui-improvement-plan-2026-10-29.md)：依据 2026-10-29 UI 审查结论执行的四批次文案收敛与交互改进实施计划。
- [plans/c-block-improvement-plan-2026-10-19.md](./plans/c-block-improvement-plan-2026-10-19.md)：C 阶段 EasyV 普通原型块主题/指标/图形诊断与块内改造实施边界及计划。

---

## 验收与实施回执（`docs/acceptance/`）

- [acceptance/route-b2-action-runtime-2026-11-30.md](./acceptance/route-b2-action-runtime-2026-11-30.md)：路线 B2 共享 Action 运行时（V37）、块内动作真源复验、应用改名、跨版本确认、评审收口与 `linux/amd64` 镜像演练回执。
- [acceptance/route-b1-governed-analysis-2026-11-29.md](./acceptance/route-b1-governed-analysis-2026-11-29.md)：路线 B1 受治理查询模板 v2、Tool/Skill、Prompt 在线切换回滚与真实模型 77/80 门禁验收回执。
- [acceptance/easyv-chart-configuration-2026-11-05.md](./acceptance/easyv-chart-configuration-2026-11-05.md)：V35 EasyV 图表配置规则与后台配置审计接入实现、权限边界及公司 test 发布验收回执。
- [acceptance/easyv-dynamic-panels-2026-10-31.md](./acceptance/easyv-dynamic-panels-2026-10-31.md)：V34 原型动态面板（`tabV2` / `panelSwitch`）标准源契约与本地契约验证回执（待新源快照页面验收）。
- [acceptance/workspace-ui-audit-2026-10-29.md](./acceptance/workspace-ui-audit-2026-10-29.md)：工作台 UI 与文案逐页审查发现及四轮减法改进建议。
- [acceptance/easyv-core-metrics-refresh-2026-10-27.md](./acceptance/easyv-core-metrics-refresh-2026-10-27.md)：V33 核心指标区域适配与 `saas-test` 全量数据刷新实施与本地快照验证回执。
- [acceptance/workspace-process-presentation-2026-10-22.md](./acceptance/workspace-process-presentation-2026-10-22.md)：工作台回答正文去框与单层分析过程呈现改动的本地验证回执。
- [acceptance/c-writeback-adapter-2026-10-19.md](./acceptance/c-writeback-adapter-2026-10-19.md)：C 阶段数据库写回适配器（`EasyVBlockActionDatabaseAdapter`）实现与真实测试源验证回执。
- [acceptance/b-closeout-2026-10-13.md](./acceptance/b-closeout-2026-10-13.md)：B 阶段（对象与智能体）工程收尾范围、本地/公司验证结果与遗留业务评审依赖。
- [acceptance/easyv-quality-p0-2026-10-10.md](./acceptance/easyv-quality-p0-2026-10-10.md)：V27 生成质量 P0 字段采集、公司源只读覆盖核实与 B 阶段质量回看发布验证回执。

---

## 历史归档（`docs/archive/`）

- [archive/ontology-agent-runtime-log-2026-10-19.md](./archive/ontology-agent-runtime-log-2026-10-19.md)：自原 `ontology-agent-runtime.md` 无损迁出的 2026-09-24 至 2026-10-19 历史实施与验收流水账（原 §9–§14.34）。
- [archive/ontology-data-platform-plan-2026-10-09.md](./archive/ontology-data-platform-plan-2026-10-09.md)：早期统一 Ontology 数据底座（P0–P6）架构设计与历史实施基线。
