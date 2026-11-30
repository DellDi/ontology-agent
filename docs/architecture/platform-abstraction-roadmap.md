# 路线 B：平台化抽象与通用本体底座演进方案

**状态：路线 B 为当前演进总纲 · B1 已闭环，B2 本地演练完成待 test 实测，B3 需求与实施计划已立项（2026-11-30）**

> **定位（Living Architecture Roadmap）**：明确项目从「EasyV 单领域硬编码闭环」演进为「可承接多领域、可产品化复制的通用本体智能体平台（对标 Palantir Foundry / AIP）」的 **B1–B4 四阶段抽象路径**，并保留对 [governed-text-to-sql-2026-11-28.md](../requirements/governed-text-to-sql-2026-11-28.md) 的明确评审裁决，消除范围摇摆。
> - **近期需求重点**：[路线 B 近期落地需求重点与 B3 动态本体/动态集成需求说明](../requirements/platform-focus-and-b3-dynamic-ontology-2026-11-30.md)
> - **当前实施计划**：[路线 B 当前阶段落地实施计划（B2 收口 → B3）](../plans/route-b-execution-plan-2026-11-30.md)
> - **已落地验收回执**：[B1 实施与验收回执](../acceptance/route-b1-governed-analysis-2026-11-29.md) · [B2 实施与演练回执](../acceptance/route-b2-action-runtime-2026-11-30.md)
> - **遵循基线**：[Java Architecture Baseline](./java-architecture-baseline.md) · [Multi-domain Runtime Architecture](./multi-domain-runtime-architecture.md) · [Ontology Agent Runtime](./ontology-agent-runtime.md) · [AGENTS.md](../../AGENTS.md)

---

## 1. 背景与战略抉择

当前 `ontology-agent` 已在 EasyV 领域打通「冻结数据快照 → 本体驱动 Cube 指标与对象下钻 → 多步 Agent 推理 → 提案预览 / 人工确认 / 真实源写回」的端到端技术闭环，系统正从**垂直深水区**向**通用平台化**跃迁：

- **现状瓶颈**：除通用执行内核外，EasyV 的本体对象模型、部分提示词与业务编排仍写在 Java 代码中。B1 已抽离 Prompt 热发布与受治理 `SQL_TEMPLATE` / `ToolRegistry`，B2-v1 已抽离共享 `ActionRuntime`，但**本体元数据热编译与动态语义层隔离**尚未打通，新增业务域仍需修改 Java 并重发服务。
- **聚焦原则**：同期起草的 [governed-text-to-sql-2026-11-28.md](../requirements/governed-text-to-sql-2026-11-28.md) 试图通过「受治理自由 Text-to-SQL」解决长尾分析问题，但已核对的 DSL 表达不了的真题仅有 1 道。在 **Prompt / Tool / Skill / Action / 动态元数据本体底座** 未站稳前，不投入高复杂度的 AST 解析与 PG RLS 自由 SQL。

**中期目标是打通“本体管理 + 动态集成”标准平台闭环**：维护者可独立发布与回退 AI 资产与受控查询能力，并通过元数据审批发布新业务领域、热编译语义层与挂接真实受控动作；远期沿用同一授权、版本、证据与工作台，承接多领域与外部湖仓数据源。自由 Text-to-SQL 重开条件见 [第 5 节](#5-对-governed-text-to-sql-的明确评审裁决)。

---

## 2. 现状盘点：保留扎实内核，抽离 4 块硬编码

无需推倒重来。仓库已具备高质量的 `Platform Runtime Kernel`，路线 B 按阶段抽离 4 块硬编码边界：

| 平台层 | 已有扎实基础（直接复用） | 路线 B 抽离状态 |
|---|---|---|
| **执行与控制内核** | `AnalysisService`、durable `jobs`/lease/幂等、SSE 事件回流、`analysis_execution_snapshots`、预算控制（8 步 / 4 指标 / 180s）、审计日志 | 保持稳定，不另起第二套 Agent Loop |
| **数据版本与血缘** | `DatasetVersionSet`（不可变清单 + `V30` 零拷贝复用 + `V31` 退役回收 + 触发器防篡改） | L1 稳固；大规模外部数据源按需在 **B4** 演进至 L2 湖仓 Snapshot |
| **AI 资产（Prompt / Tool / Skill）** | `prompt` feature（V36）、`toolregistry`、`SqlTemplate` 专用只读池与静态护栏、首个专题 Skill | **B1 已闭环**（见 [B1 回执](../acceptance/route-b1-governed-analysis-2026-11-29.md)） |
| **动力学写回（Kinetic Action）** | `action.api.ActionRuntime`（V37）、并发准备锁、超时重领防覆盖、「块内改造 + 应用改名」双动作 | **B2-v1 本地与演练完成，待 `easyv-dev` 实测**；B2.5/B2-v2 见 [需求说明](../requirements/platform-focus-and-b3-dynamic-ontology-2026-11-30.md) |
| **本体治理与语义** | `V1__init.sql` 已建 14 张 `platform.ontology_*` 治理审批表；`SemanticModel` + `CubeModelGenerator` 已验证强类型 IR | **下一阶段重点（B3）**：运行语义仍由 `SemanticModel.discover()` 加载 Java 声明，尚未消费可热发布的动态元数据与 Cube 版本隔离 |
| **前端工作台呈现** | 柱/线/饼/表同源切换、对象句柄下钻、方案预览弹窗、共用 `ActionConfirmation` | **B4 远期演进**：逐步收敛为元数据驱动的类型化结果与通用 Action 表单 |

---

## 3. 目标平台架构总览

保持**单 Maven artifact、package-by-feature 模块化单体**形态，沿 `domain <- application <- adapter` 演进，新增逻辑 feature 包通过 `api` 契约协作，受 ArchUnit 守护：

```mermaid
flowchart TB
    subgraph STUDIO["控制面 / 资产与建模层（对标 Palantir OMA & AIP Studio）"]
        OM["元数据本体建模<br/>Object / Link / Metric / ABAC Scope<br/>(ontology_versions 审批热发布)"]
        AI_ASSET["AI 资产中心<br/>Prompt 版本模板 · Skill 套路包 · 评测回归"]
        REG["统一注册中心<br/>Tool Registry（SQL模板/函数/Webhook）<br/>Action Registry（审批/校验/写回契约）"]
    end

    subgraph KERNEL["平台运行时内核（复用并扩展现有 Platform Kernel）"]
        COMPILER["动态语义编译器<br/>Ontology IR → Cube 模型 / 访问策略 / 查询展开"]
        AGENT["通用多步 Agent 运行时<br/>加载 Skill + Prompt + Tool 白名单 + 硬预算"]
        ACT_RT["通用 Kinetic Action 运行时<br/>Proposal → Prepare(Diff) → Confirm → Execute → Verify"]
        EXEC["既有控制链：Session · Job/Lease · SSE · Snapshot · Audit"]
    end

    subgraph DATA["数据与外部系统适配层"]
        SNAP["DatasetVersionSet（L1 PG 快照 / L2 湖仓原生 Snapshot 零拷贝登记）"]
        EXEC_ADAPT["插件化执行器：Cube · 只读模板 SQL · Java Function · HTTP/DB Writeback"]
    end

    subgraph UI["通用工作台前端（对标 Palantir Workshop）"]
        TYPED_UI["类型化结果渲染（图/表同源切换 + 对象下钻）+ 元数据驱动 Action 确认表单"]
    end

    OM --> COMPILER
    AI_ASSET --> AGENT
    REG --> AGENT
    REG --> ACT_RT
    COMPILER --> AGENT
    COMPILER --> SNAP
    AGENT --> EXEC_ADAPT
    ACT_RT --> EXEC_ADAPT
    AGENT --> EXEC
    ACT_RT --> EXEC
    EXEC --> TYPED_UI
```

---

## 4. 分阶段演进蓝图（B1 → B4）

每期复用 EasyV 现有链路作为回归基线；原 A/B/C/D 中的 D 继续承担大屏实际改造与复核的独立业务验收（见 [D 阶段计划](../plans/d-batch-screen-review-plan-2026-10-31.md)）。

### 阶段 B1：AI 资产与工具层抽离（Prompt + Tool Registry + Skill）— ✅ 已闭环

| 模块 | 核心设计与包落点 | 关键边界与防退化护栏 |
|---|---|---|
| **1. Prompt 资产管理** | `prompt` feature 通过 Flyway V36 建立模板、不可变版本和活动指针；首个资产 `easyv-chart-recommendation-planner` 通过管理员 API 在线发布与回退。 | 发布时校验占位变量与已发布本体版本；`agent_invocations` 记录精确 `promptVersionId`；同事务审计。 |
| **2. 统一 Tool Registry** | `toolregistry` feature 承接语义查询、对象读取、区域评估与首条 `SQL_TEMPLATE`；运行目录与服务端共用 Git 工具声明。 | `SQL_TEMPLATE` 只引用逻辑本体对象，由服务端统一展开冻结版本、成员资格及 `scopeBindings`；独立 `HikariDataSource` 最小权限只读连接池 + 物理 schema/CTE 遮蔽静态拦截。 |
| **3. 领域 Skill（SOP 套路包）** | 在现有 `EasyVSemanticAgent` 装配首条专题 Skill，等第二个调用方证明共同执行边界后再抽取通用 Agent。 | 沿用 8 次调用 / 4 次指标查询 / 180 秒硬预算；80 题规划评测作为发布门槛。 |

- **当前状态**：✅ 已通过全部退出门槛（模板 v2 `easyv-dev` 22 分组 / 15 区域 / 30 组件对账一致、Prompt `v1 → v2 → v1` 实测、真实模型评测 77/80 且 55/55 时间题全过、业务确认旧场景映射）。完整证据见 [B1 实施与验收回执](../acceptance/route-b1-governed-analysis-2026-11-29.md)。

---

### 阶段 B2：通用 Kinetic Action 运行时（Action Runtime）— 🟡 B2-v1 本地演练完成，待 test 实测

| 模块 | 核心设计与包落点 | 关键边界与防退化护栏 |
|---|---|---|
| **1. 统一 Action 状态机** | `action` feature（`action.api` / `action.internal`）与 V37 动作表统一五段状态机：`prepared → applying → verified / context_pending / conflict / failed / unknown`，接管并发防重、领取、超时重领与成果落库。 | Writeback-First 铁律：写回绝不信任冻结快照前态，必须在 `prepare` 与 `confirm` 实时回查源系统并校验权限与并发版本号。 |
| **2. 插件化执行器（演进）** | B2-v1 已接入「块内改造」与「应用改名」双数据库写回动作；等出现首个真实外部 HTTP 写回目标时再在 B2-v2 实现 `HttpWebhookActionExecutor`（`connectionRef` 注入凭据）。 | 写回凭据仅由部署环境引用，严禁入库或暴露给 LLM；模型永远只能产出提案，不可直接触发 `confirm`。 |
| **3. 通用前端确认契约** | B2-v1 已抽出共享 `ActionConfirmation` 确认/核查控件；B2.5/B2-v2 按需收敛通用 `ActionProposalBlock`（前后 Diff 描述、影响范围与统一确认入口）。 | 重复提交幂等保护；前态变更直接拒绝并要求重新 `prepare`，严禁静默覆盖人工编辑。 |

- **当前状态**：B2-v1 已完成本地 966 项 Java / 369 项 Web 回归与 V36 → V37 → B1 回切安装包演练，完整记录见 [B2 实施与演练回执](../acceptance/route-b2-action-runtime-2026-11-30.md)。待修补 P1 评审项并在 `easyv-dev` 完成真实源验收，详见 [路线 B 实施计划](../plans/route-b-execution-plan-2026-11-30.md)。

---

### 阶段 B3：元数据驱动本体引擎与可视化建模（对标 Palantir OMA）— 🔵 下一阶段主航道

**目标**：打通从 `Code-first`（Java 硬编码本体）向 `Metadata-driven`（动态元数据 + 热编译 + 建模管理台）的跃迁，具备零 Java 发版接入第 2、第 3、第 N 个业务领域的能力。

| 模块 | 核心设计与包落点 | 关键边界与防退化护栏 |
|---|---|---|
| **1. 本体元数据持久化与热编译** | 复用 `SemanticModel` 强类型 IR，将定义来源扩展为数据库元数据驱动，打通 `platform.ontology_versions` 草稿 → 校验 → 审批 → 发布生命周期。 | 保留 `Code-first` 导入/导出能力；发布前强制运行完整性校验（无悬空 Link、无未绑定授权的受限对象、无非法依赖环、兼容已激活 Prompt/模板）。 |
| **2. 动态语义层与策略热加载** | 升级 [CubeModelGenerator.java](../../backend-java/src/main/java/com/dip3/ontologyagent/semantic/api/CubeModelGenerator.java) 为随 `ontology_version` 动态编译与隔离热加载 Cube Schema + `semantic-access-policy`。 | 漂移测试升级为发布前自动门禁：确保元数据、Cube、对象查询和 `SQL_TEMPLATE` 展开四处谓词 100% 同源一致；热加载失败绝不影响已发布版本。 |
| **3. 通用 ABAC 与建模管理台** | 将 `SCOPE_USER` 等硬编码权限抽象为声明式行级/列级/参考数据权限规则；管理台先交付表单/JSON 热发布闭环，再叠加可视化画布。 | 先用第二个真实业务领域跑通零 Java 问数与下钻，再叠加画布体验，拒绝空壳演示。 |

- **详细需求与分步排期**：见 [需求说明 §4](../requirements/platform-focus-and-b3-dynamic-ontology-2026-11-30.md#4-b3-核心需求元数据驱动本体管理与动态集成) 与 [实施计划 §5](../plans/route-b-execution-plan-2026-11-30.md#5-阶段-3b3-动态本体管理与动态集成实施计划)。

---

### 阶段 B4：多源/中台湖仓数据接入（L2）与通用前端装配（Workshop）— ⚪ 远期（按真实需求触发）

| 模块 | 核心设计 | 关键边界 |
|---|---|---|
| **1. 数据底座 L2 演进** | 保留 `DatasetVersionSet` 逻辑契约，从首个有真实容量需求的外部数据源开始，支持可按版本重读的外部湖仓引擎登记外部版本标识。 | 读与追问复核当前权限；版本到期与外部故障有可诊断状态；写回另行读实时前态。 |
| **2. 通用类型化结果与前端装配** | 吸收 [governed-text-to-sql-2026-11-28.md](../requirements/governed-text-to-sql-2026-11-28.md) 类型化结果契约，按结果形状自动装配指标卡、图/表同源切换、对象详情抽屉与 Action 按钮。 | 两种真实结果形状共用契约，图表、表格和下钻引用同一份查询证据。 |

---

## 5. 对 `governed-text-to-sql` 的明确评审裁决

按路线 B 对 [governed-text-to-sql-2026-11-28.md](../requirements/governed-text-to-sql-2026-11-28.md) 作出逐项裁决：

| 原方案模块 | 裁决结论 | 落地归属与原因 |
|---|---|---|
| **批次 0：真实问题取证与本地快照同步** | **✅ 保留（精简执行）** | 仅保留真实问题盘点与含 V35 本地快照同步；**取消** SQL 解析器选型与 Cube SQL API 探针。 |
| **批次 1：预编参数化查询（Verified Queries）** | **✅ 已并入 B1 落地** | 落地为 B1 统一 Tool Registry 的 `SQL_TEMPLATE` 工具类型。 |
| **批次 1：类型化结果集与通用图表契约** | **✅ 吸收并入 B1 / B4** | B1 落地最小契约与条形图/表格/下钻；B4 按第二种结果形状提取通用装配。 |
| **批次 2：受治理自由 Text-to-SQL（AST + PG RLS + 100 题盲测）** | **⏸️ 明确搁置（不立项）** | **重开前置条件**：① B1/B2 平台底座上线；② 接入 ≥2 个真实业务领域；③ 真实线上日志确认存在 ≥20 类 `DSL + SQL_TEMPLATE` 仍无法覆盖的高频长尾分析需求。 |
| **批次 3：专题沉淀与业务函数接改造复核** | **✅ 吸收并入 B1 / B2** | 专题沉淀归入 B1 Tool/Skill 发布流，动作衔接归入 B2 通用 `ActionRuntime`。 |

---

## 6. 架构红线与风险控制

1. **拒绝空壳通用化**：每个阶段（B1–B4）必须由 EasyV 真实链路或第二个真实接入方验证通过才算关闭，严禁做出“页面很炫、后台无真实执行闭环”的演示型配置台。
2. **严守模块化单体边界**：新增 `prompt`、`toolregistry`、`action` 均为 `backend-java` 内的逻辑 feature 包（仅暴露 `api`），不拆多 Maven module、不建微服务、不引入新的基础设施中间件。
3. **安全与契约零妥协**：无论 Prompt/Tool/Ontology 如何配置化与热加载，**权限注入、冻结版本绑定、写回实时前态校验、审计落库**永远由 Java 确定性内核强制执行，不允许任何配置绕过或降级。
4. **并行保障 EasyV 现网稳定**：采用“新底座抽象 + EasyV 渐进迁入适配器”的绞杀者模式，不破坏现有 EasyV 已验收功能与历史会话只读快照兼容；EasyV 的公司环境上游连通与 D 阶段业务验收按原责任线独立推进，互不阻塞。
