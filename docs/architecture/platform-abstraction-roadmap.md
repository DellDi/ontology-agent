# 路线 B：平台化抽象与通用本体底座演进方案

**状态：路线 B 为当前规划 · B1 模板 v2 已发布 test 并通过对账，Prompt 演练和模型门禁已通过（2026-11-29）**

> **定位**：面向产品、架构、后端、数据与前端评审者。明确项目从「EasyV 单领域硬编码闭环」演进为「可承接多领域、可产品化复制的通用本体智能体平台（对标 Palantir Foundry / AIP）」的 **B1–B4 四阶段抽象路径**，并同步给出对 [governed-text-to-sql.md](./governed-text-to-sql.md) 的明确评审裁决，消除范围摇摆。
> - 遵循架构基线：[Java Architecture Baseline](./java-architecture-baseline.md)（单 Maven artifact、`package-by-feature`、`domain <- application <- adapter`、ArchUnit 守护）、[Multi-domain Runtime Architecture](./multi-domain-runtime-architecture.md) 与 [Ontology Agent Runtime](./ontology-agent-runtime.md)。
> - 遵循工程约束：[AGENTS.md](../../AGENTS.md)（`fail loud`、契约先行、Java 独占 Flyway 迁移、不造空壳演示）。

---

## 1. 背景与战略抉择

当前 `ontology-agent` 已在 EasyV 领域打通「冻结数据快照 → 本体驱动 Cube 指标与对象下钻 → 多步 Agent 推理 → 提案预览 / 人工确认 / 真实源写回」的端到端技术闭环，但系统正卡在**垂直深水区**与**通用平台化**的岔路口：

- **现状瓶颈**：除通用执行内核外，EasyV 的本体对象模型、提示词、工具列表、业务分析套路（Skill）和块内写回动作全部硬编码在 Java 代码中。调整提示词或扩展工具通常需要修改 Java 并重新发布。涉及表结构的调整还要经 Flyway。
- **近期方案暴露的聚焦问题**：同期起草的 [governed-text-to-sql.md](./governed-text-to-sql.md) 试图通过「受治理自由 Text-to-SQL」解决长尾分析问题，但文中也如实指出“仓库里已核对的 DSL 表达不了的真题目前仅有 1 道”。在基础的 **Prompt / Tool / Skill / Action / 动态元数据底座** 尚未抽离之前，直接投入高复杂度的 AST 解析器与数据库 RLS 自由 SQL，会严重分散研发精力并放大安全与维护面。

**中期目标是让团队能安全地新增和复用已审核的分析能力。** 以 EasyV 的一条真实专题为首个交付，验证维护者能通过声明新的查询模板和 Skill 扩展业务场景，独立调整和回退 Prompt，业务用户能拿到同源图表、明细、下钻和可核查的证据。此后用另一个真实调用者检验动作与本体抽象。

远期沿用同一套授权、版本、执行证据和工作台，接入新领域与新数据源。自由 Text-to-SQL 保留为未来工具路径，重开条件见 [专题方案取舍](#5-对-governed-text-to-sqlmd-的明确评审裁决)。

---

## 2. 现状盘点：保留扎实内核，抽离 4 块硬编码

无需推倒重来。仓库已具备高质量的 `Platform Runtime Kernel`，真正需要抽离的边界非常清晰：

| 平台层 | 已有扎实基础（直接复用） | 当前硬编码断层（路线 B 要动刀） |
|---|---|---|
| **执行与控制内核** | `AnalysisService`、durable `jobs`/lease/幂等、SSE 事件回流、`analysis_execution_snapshots`、预算控制（8 步 / 4 指标 / 180s）、审计日志 | 基本完整，保持稳定，不另起第二套 Agent Loop |
| **数据版本与血缘** | `DatasetVersionSet`（不可变清单 + `V30` 零拷贝复用 + `V31` 退役回收 + 触发器防篡改） | 数据采集与物化转换强绑 EasyV 单源 PG；大规模场景待向中台湖仓 Snapshot（L2）扩展 |
| **本体治理与语义** | `V1__init.sql` 已建 14 张 `platform.ontology_*` 治理审批表；`SemanticModel` + `CubeModelGenerator` 已验证强类型 IR | 现有治理表已用于本体目录等控制面。EasyV 的运行语义模型仍经 `SemanticModel.discover()` 加载 Java 声明，尚未消费可发布的动态语义定义 |
| **AI 资产（Prompt / Tool / Skill）** | 已有 `EasyVPlannerPromptBuilder`、`EasyVAgentTools` 与规划评测集 `EasyVPlanningEvalIT` | Prompt 写死在 Java 字符串；Tool 写死在 `EasyVAgentTools`；业务分析套路（Skill）无独立抽象，无法无发版迭代 |
| **动力学写回（Kinetic Action）** | `EasyVBlockActionService` + `EasyVBlockActionDatabaseAdapter` 已验证「实时前态校验 → 事务写回 → 缓存失效 → 读回验真」闭环 | 仅硬编码实现 EasyV 单块改造 1 个动作；`easyv-dev` 默认关闭；无通用 Action 注册、状态机抽象与多执行器插件 |
| **前端工作台呈现** | 已支持柱/线/饼/表、同源视图切换、对象句柄下钻、方案预览对比弹窗 | 大量渲染分支与操作流绑死在 EasyV 特定块结构，缺少完全由元数据驱动的类型化结果与通用 Action 确认表单 |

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

## 4. 分阶段演进计划（B1 → B4）

先完成 B1 的业务交付，再根据实际调用者推进 B2、B3 和 B4。每期复用 EasyV 现有链路作为回归基线。这里的路线 B 是平台演进方案，原 A/B/C/D 中的 D 继续承担大屏实际改造与复核的业务验收。

### 阶段 B1：AI 资产与工具层抽离（Prompt + Tool Registry + Skill）

B1 让 Prompt 内容可以独立发布与回退。首条专题使用随代码评审发布的查询模板和 Skill 声明，新增同类专题无需再写 Java 业务逻辑。模板和 Skill 是否需要独立发布，由实际使用频率和维护责任决定。

| 模块 | 核心设计与包落点 | 关键边界与防退化护栏 |
|---|---|---|
| **1. Prompt 资产管理** | `prompt` feature 通过 Flyway V36 建立模板、不可变版本和活动指针。首个资产是 EasyV 专题的工具选择指引，现有规划器把渲染后的指引纳入工具目录。后续按实际维护需要迁移其余 Prompt。 | 发布时校验占位变量与已发布本体版本。受管 Prompt 缺变量或版本不可用时返回明确错误；`agent_invocations` 记录精确的 `promptVersionId`。 |
| **2. 统一 Tool Registry** | `toolregistry` feature 承接语义查询、对象读取、区域评估和首条 `SQL_TEMPLATE`。运行目录与服务端共用 Git 工具声明，其中包含稳定 ID、版本、输入字段、输出描述、可用上下文和查询预算。本体治理的 `ontology_tool_capability_bindings` 继续描述本体版本内的计划步骤绑定。 | `SQL_TEMPLATE` 的数据来源声明为逻辑本体对象，由服务端统一展开并约束冻结版本、成员资格及 `scopeBindings`。统计模板使用专用最小权限 PG 只读角色。 |
| **3. 领域 Skill（SOP 套路包）** | 新增 `skill` 声明模型（`skillId / version / domainKey / promptTemplateId / allowedToolIds / outputPolicy`），将“指标巡检”“方案评估与改造”“专题差异核查”等套路配置化；首期在现有 `EasyVSemanticAgent` 装配并验证一条专题 Skill，等第二个调用方证明共同执行边界后再抽取通用 Agent。 | 不新增第二套 Agent Loop；沿用 8 次调用 / 4 次指标查询 / 180 秒预算，统计模板计入指标查询。将现有 80 题规划评测作为发布门槛。 |

**B1 退出门槛**

- 真实问题“选中的大屏实际用图与当前冻结场景推荐有哪些差异”走正常工作台入口。和同冻结集的独立答案核对状态、数量和区域 ID，图表与表格同源，点击结果可定位到授权区域。
- 基础机制落地后，首条专题由 `SQL_TEMPLATE` 与 Skill 声明接入。Java 执行层无需为该专题添加分支，全部读取对象均受场景范围、权限、成员资格和冻结版本约束。
- 在不重新发布应用服务的情况下对同一 Prompt 启用一个新版本、验证结果并恢复上一版本。新分析能观察生效版本，已提交的轮次及历史证据保留其原绑定。
- 现有 Java/Web 契约和回归通过。真实模型规划评测单独报告。本地用已同步快照验证，目标 test 按正式账号对账，分别记录环境和证据。

---

### 阶段 B2：通用 Kinetic Action 运行时（Action Runtime）

**目标**：把 EasyV 单点硬编码写回升级为平台级可复用的受控动作引擎，让“分析证据 → 人工确认写回源系统”成为任何新领域的标准能力。

| 模块 | 核心设计与包落点 | 关键边界与防退化护栏 |
|---|---|---|
| **1. 统一 Action 声明与状态机** | 新增 `action` feature（`action.api` / `action.internal`），将 [EasyVBlockActionService.java](../../backend-java/src/main/java/com/dip3/ontologyagent/easyv/internal/application/EasyVBlockActionService.java) 与 V32 动作表抽象为通用五段式状态机：`PROPOSED → PREPARED → APPLYING → VERIFIED / CONTEXT_PENDING / CONFLICT / FAILED / UNKNOWN`。 | 强制延续 Writeback-First 铁律：写回绝不信任冻结快照前态，必须在 `prepare` 与 `confirm` 实时回查源系统并校验权限与并发版本号。 |
| **2. 插件化执行器（ActionExecutor SPI）** | 定义 `ActionExecutor` 的 `prepare / apply / verify` 契约，按真实调用提供适配器：① `EasyVBlockDatabaseExecutor`（承接现有 `EasyVBlockActionDatabaseAdapter`，零功能回归）；② 当第二个真实动作采用 HTTP 时增加 `HttpWebhookActionExecutor`，接入前验证对方的幂等键、鉴权和状态查证能力。 | 写回凭据仅由部署环境引用（`connectionRef`），严禁明文入库或暴露给 LLM；模型永远只能产出 `PROPOSED` 提案，不可直接触发 `confirm`。 |
| **3. 通用前端确认表单契约** | 在 `contracts/backend` 扩展通用 `ActionProposalBlock`（携带前后 Diff 视图描述、影响范围、风险提示、确认接口契约），前端提供通用 Diff 预览与二次确认组件，替代 EasyV 专属硬编码弹窗。 | 重复提交幂等保护；前态变更直接拒绝并要求重新 `prepare`，严禁静默覆盖人工编辑。 |

**B2 退出门禁**：
- EasyV 原有块内写回全部 Testcontainers 用例与真实测试源写回用例迁移至通用 `ActionRuntime` 后 100% 通过；
- 选一个有业务负责人和实际调用链的第二个动作，通过同一状态机与确认契约接入。在隔离环境覆盖成功、冲突、重复确认、超时未知与回查，最终按目标环境记录实际效果。补偿能力由支持补偿的真实动作另行验证。

#### 2026-11-29 现有动作前置核验

用户已授权大屏测试范围。本轮选取 easyv-dev 上的「银行财务经营驾驶舱」。用正式只读连接核对实时源，区域「地市业绩排行」只有一个组件，冻结集记录的指标是「各地市存款余额排行」。工作台真实模型生成一条标题和用途提案，标题改为指标原名，保留指标、图形和排列。前后文案展示通过。执行 `8060cd1f-1620-3d0f-97a8-aadba0f354c8`，提案 `b88b4683-67d5-4a2a-9a11-d994d04d266a`。

实际准备接口返回 HTTP 422 `EASYV_ACTION_NOT_CONFIGURED`。easyv-dev 未配置独立源写回。PostgreSQL 正式采集账号 `ontology_agent_ingest` 的事务默认只读，没有更新原型或编辑快照的权限。EasyV test 源 Redis 可达，返回 `NOAUTH`。后续需提供独立写回 PostgreSQL 和同环境 Redis 的私有配置。平台未创建动作记录，源端标题与更新时间经只读复核无变化，临时验收账号已停用。相关 Java 写回回归 46 项通过。私有验收回执为 `/opt/ontology-agent-release-private/b2-action-preflight-20261129/b2-preflight.json`。

#### 2026-11-29 现有块内动作真实源复验

用户授权本次临时使用 EasyV test 数据库管理员角色 `easyv`。使用同一测试配置验证源 PostgreSQL 主库和 Redis 认证，在 easyv-dev 部署机启动只监听回环端口的临时 API，复用现有提案和应用所有者身份。实时准备生成动作 `9069ac80-0074-480b-a747-72f3a2733610`，源原型和编辑快照的摘要均保持。用户逐项确认后通过动作接口保存，平台状态为 `verified`。

源原型完整读回与预览一致。区域标题更新为「各地市存款余额排行」，与用途关联的四个文案字段都落在同一区域，指标、组件、图形、排列与其他区域保持。另以只读连接核对持久编辑快照，已填写区域、主题、分配主题和候选均使用新名称。Redis 认证及失效调用通过，执行前后目标缓存键均不存在。重复确认返回同一动作，源更新时间及两个内容摘要保持。临时 API 已撤下，验收账号已停用。私有回执为 `/opt/ontology-agent-release-private/b2-writeback-live-20261129/confirmation.json`。这次验证作为 B2 迁移现有动作的真实源基线。

#### B2 当前进展与第二个动作

本地复现同一提案的并发准备请求各自产生可确认的动作。落库时按已完成提案加行锁，事务内复查并复用可用动作。源端实时预览在事务外执行。冲突后允许重新准备，原动作保留供审计。本地 Java 套件通过 962 项，最终版本复跑持久化和写回相关 43 项并完成构建。

超时后的核查可重新领取同一动作。本地复现前一次确认迟到时能够抢先改写新一次确认的状态。结果落库现校验领取时刻，只接受当前领取的结果。过期结果返回 `BLOCK_ACTION_STATE_CONFLICT`，由当前确认继续保存核查结果。本地 Java 963 项全部通过，构建成功。

第二个动作优先验证普通大屏所有者修改应用名称。EasyV 编辑器 `PrototypeStep` 的名称编辑通过 `AiGenerateScreen.handleUpdateAppName` 调现有 `POST /ai-agent/tools/screen/pipeline/result`。源服务在缺少原型 JSON 时只更新应用行，后续结果详情读取 `ai_screen_app.app_name`。应用名称是目录与编辑器元数据，页面标题是原型字段。V8 明确排除冻结事实中的 `app_name`，因此动作预览应只为绑定的所有者读取实时名称，确认时复核对象归属和前态。现有保存接口没有预期前态参数。

按 EasyV 源表 DDL 和删除标识建立隔离 PostgreSQL 夹具。条件更新同时检查名称、更新时间、所有者、空间、团队和删除状态。验证成功保存与读回、拒绝过期前态和越权、重复请求零写入，以及写回角色只可更新名称和更新时间。下一步从授权应用详情接入名称预览与确认，验证完整动作路径和结果未知后的读回。真实 test 条目和源写入授权待定。

图表启停保留为配置管理候选。现有 `PUT /ai/block-admin/chart-types/{id}/status` 带场景 fallback 引用检查及源端审计，修改影响生成方案库。该接口只接受目标状态，同状态重复提交也会写入及产生审计。后续按配置维护方的真实使用流程与隔离范围评估接入。

#### 2026-11-29 共用运行时与应用改名接入

块内改造和应用改名通过同一个 `action.api.ActionRuntime` 准备和确认。V37 在原动作表补充动作类型与用户提交的提案键，保留块内改造的提案引用、历史、状态和旧 HTTP 契约。每项人工改名用一个请求 ID 持久化预览和结果，确认只使用准备生成的动作 ID。运行时接管确认领取、超时重领及成果落库，EasyV 适配器负责源端校验和读回。

分析应用详情仅向已绑定的所有者展示改名入口。准备读取实时源名称，确认锁定应用并校验前态，目标写入范围为 `ai_screen_app.app_name` 和 `update_time`。超时核查先读源，目标值已经生效时返回核对结果且零次追加更新。应用数据源复用已隔离的 EasyV 写回连接，应用名称保持在受限动作记录内。工作台使用共用的确认和核查控件，Java 和 Web 之间的契约记录于 OpenAPI。

本地隔离 PostgreSQL 与 Java HTTP 回归覆盖 V36 历史记录升级、重复初始化、绑定撤销、前态变化、准备请求重放，以及模拟源提交后丢失响应的查证。查证和其后的重复确认保持同一应用名称与更新时间。Java 966 项通过并打包，Web 369 项通过、5 项既有可选场景跳过，生产构建、TypeScript 和改动文件 lint 通过。

本地 Chromium 使用生产构建和隔离接口夹具，从分析结果打开授权应用详情。初版在返回待核查后刷新会丢失面板中的动作引用。修复后，重新打开改名面板会按会话、执行、应用及当前绑定读取最新持久记录，再用相同动作 ID 核查。浏览器复测覆盖预览零写入、刷新后核查零额外写入、窄屏重开后显示已核对，以及无资格时隐藏入口。Java 隔离源回归用实际 PostgreSQL 验证待核查记录可读、绑定撤销后拒绝读取、查询记录时源数据保持。

数据集换版补验使用三个版本。分析执行冻结在 A，改名预览使用当时已发布的 B，源提交后结果待核查时发布 C。初版按 C 打开返回空记录，确认旧动作返回 409。修复后，查询先按当前授权校验请求版本，再按会话、执行、应用和归属恢复同一动作。确认使用保存的执行范围和当前发布数据重新核验权限，源端仍以预览时捕获的名称和更新时间判断前态。隔离 PostgreSQL 复测保留同一动作 ID、名称和更新时间，直接使用过期 B 的对象请求仍返回 409。Chromium 新版本夹具验证刷新后用 C 发起恢复和核查。

#### 2026-11-29 B2 安装包发布与回退演练

使用隔离 PostgreSQL、Redis、Java 安装包和 Next.js 生产构建。B1 JAR 的 SHA-256 与公司 test 正在运行的 `/app/application.jar` 一致。用该包的迁移入口初始化 V36，启动 B1 并通过真实登录和冻结对象读取。平台夹具预置一条 V36 块内动作记录。随后用 `4de32ff` 的 B2 安装包迁移，首次仅执行 V37，重复执行为零条。历史动作的原有字段、结果和历史摘要一致。

以现网相同的写回关闭状态启动 B2，应用详情未返回改名资格。随后仅在隔离环境配置独立源连接，以真实账号、会话、发布事实和列级写回角色经过 Web BFF 验证改名。预览和越权确认保持源记录不变。主动锁住源应用行，确认遇到实际 PostgreSQL 锁超时并记录为待核查。解锁后，同一动作核查成功并写入一次，重复确认保持名称与更新时间。另行编辑源名称后，过期预览确认返回冲突，保留并发编辑的值和更新时间。

回退演练保持 V37 表结构，直接启动原 B1 应用包，真实登录和对象读取通过，旧动作记录及隔离源数据保持一致。此处验证的是应用包回切，未回退表结构。B2 JAR SHA-256 为 `6e422db93d6e300e5f1e6de90bcd34e84c3a8e7c6e9116746dbd51b134c02765`。本机报告与日志位于 `/tmp/ontology-b2-rollout-uenhxebw/`，临时进程、数据库与 Redis 容器已清理。

公司 test 验收需要明确选定一张可改名的应用、绑定的实际所有者以及可用的专用写回连接。该连接对 `app_name` 和 `update_time` 需要列级更新权限。只读核对时，公司登录页返回 HTTP 200，现网仍运行健康的 B1 镜像，源写回关闭。V37 发布与真实应用改名验收待进行。D 的多屏业务验收继续使用独立回执。

---

### 阶段 B3：元数据驱动本体引擎与可视化建模（对标 Palantir OMA）

**目标**：打通从 `Code-first`（Java 硬编码本体）向 `Metadata-driven`（动态元数据 + 无代码画布）的跃迁，具备快速复制第 2、第 3、第 N 个业务领域的能力。

| 模块 | 核心设计与包落点 | 关键边界与防退化护栏 |
|---|---|---|
| **1. 本体元数据持久化与热编译** | 复用 `SemanticModel` 的强类型 IR（`OntologyObjectType / Property / Link / Metric / ScopeBinding`），将定义来源从静态 `ServiceLoader` Java 类扩展为「数据库元数据驱动」，全面打通 `platform.ontology_versions` 的草稿 → 校验 → 审批 → 发布的完整生命周期。 | 保留 `Code-first` 同步导入/导出能力（支持 GitOps 审计与单元测试）；发布前强制运行完整性校验（无悬空 Link、无未绑定授权的受限对象、无非法编译依赖环，正常双向业务关系按关系契约验证）。 |
| **2. 动态语义层与策略热加载** | 升级 [CubeModelGenerator.java](../../backend-java/src/main/java/com/dip3/ontologyagent/semantic/api/CubeModelGenerator.java) 从“构建期生成提交入库”演进为“随 `ontology_version` 发布动态生成与热加载 Cube Schema + `semantic-access-policy`”，并按 `ontology_version_id` 做版本隔离。 | 漂移测试升级为发布前自动化门禁：确保元数据、Cube 访问策略、对象查询和 `SQL_TEMPLATE` 展开四处权限/版本谓词 100% 同源一致。 |
| **3. 通用 ABAC 策略与可视化建模画布** | 把 `SCOPE_USER = "userId"` 抽象为声明式行级/列级/参考数据权限规则；在 Web 管理台提供可视化本体建模画布（选择已注册数据表 → 定义 Object Type 与属性字典 → 拖拽连线定义 Link → 声明 Metric 与权限规则 → 一键预览测试并提交审批发布）。 | 先跑通“表单/JSON 元数据热发布 + 第二个真实领域零 Java 代码接入问数与下钻”，再叠加画布拖拽体验，拒绝只做不能运行的前端花架子。 |

**B3 退出门禁**：
- 无需修改 Java 业务代码和重新发版，在管理台新建并发布一个独立业务领域（至少 3 个对象、2 条关系、3 个指标与行级权限），通过审核后立即可在工作台完成问数、对象下钻与审计回放；
- EasyV 既有本体以同等元数据模型无损纳管，历史会话按旧 `ontology_version_id` 只读回放不受影响。

---

### 阶段 B4：多源/中台湖仓数据接入（L2）与通用前端装配（Workshop）

**目标**：解除 L1 单机 PG 拷贝存储上限，补齐商业大数据量与高频实时场景的最后一环，同时让前端结果呈现彻底脱离单业务硬编码。

| 模块 | 核心设计 | 关键边界 |
|---|---|---|
| **1. 数据底座 L2 演进** | 保留 `DatasetVersionSet` 逻辑契约，新增「外部湖仓表注册模式」：从第一个有真实容量需求的外部数据源开始。可按版本重读的引擎登记外部版本标识，并验证读取语义、保留时长和权限。无法按版本回读的数据源继续走现有物化，或先建立独立的可验证快照机制。 | 读取和追问继续复核当前权限。原快照可回读时允许按原版本核对，发现新版本时由用户发起刷新。写回另行读取实时前态。 |
| **2. 通用类型化结果与前端装配** | **吸收 `governed-text-to-sql.md` 批次 1 的类型化结果契约（`TypedResultBlock`）**：结果集携带列类型、单位、粒度、覆盖状态与可下钻对象键，前端按结果形状自动装配指标卡、折线/柱状/条形/表格同源切换、对象详情抽屉与 Action 按钮。 | 先交付高频图形、明细和对象卡片。复杂图形根据真实验收题扩展。 |

**B4 退出门槛**

- 首个外部来源在权限一致的情况下，能够按原版本重跑查询，与同版本独立参考结果对账。版本到期和数据源故障有可诊断状态。
- 两种真实结果形状共用图表与对象装配契约，图表、表格和下钻引用同一份查询证据。

---

## 5. 对 `governed-text-to-sql.md` 的明确评审裁决

为了彻底消除“又要做、又不做、职责不清”的文档歧义，按路线 B 对 [governed-text-to-sql.md](./governed-text-to-sql.md) 作出逐项裁决：

| 原方案模块 | 裁决结论 | 落地归属与原因 |
|---|---|---|
| **批次 0：真实问题取证与本地快照同步** | **✅ 保留（精简执行）** | 仅执行「同步含 V35 的本地快照」与「盘点现有拒答/澄清日志中的真实业务问题」两项低成本动作，用来指导 B1 首批 `SQL_TEMPLATE` 和 Skill 设计；**取消** SQL 解析器选型与 Cube SQL API 探针。 |
| **批次 1：预编参数化查询（Verified Queries）** | **✅ 吸收并入 B1** | 不在 EasyV 内单独建一套孤立查询目录，直接落地为 **B1 统一 Tool Registry 的 `SQL_TEMPLATE` 工具类型**，后续领域通过真实专题验证可复用性。 |
| **批次 1：类型化结果集与通用图表契约** | **✅ 吸收并入 B1 / B4** | B1 定义列类型、单位、粒度、覆盖和下钻所需的最小契约，复用条形图和表格在首题验证。B4 从第二个结果形状或领域中提取通用装配。 |
| **批次 2：受治理自由 Text-to-SQL（AST 校验 + PG RLS + 100 题盲测）** | **⏸️ 明确搁置（不立项）** | 当前仅核对出 1 道真题，投入产出比严重失衡且与 B1–B3 平台抽象争抢核心人力。**重开前置条件**：① B1/B2 平台底座上线；② 接入 ≥2 个真实业务领域；③ 真实线上日志中确认存在 ≥20 类 `DSL + SQL_TEMPLATE` 仍无法覆盖的高频长尾分析需求。满足条件后再比较实现与治理成本，并评审能否沿统一工具契约接入。 |
| **批次 3：专题沉淀与业务函数接改造复核** | **✅ 吸收并入 B1 / B2** | 专题沉淀归入 B1 Tool/Skill 发布流，动作衔接归入 B2 通用 `ActionRuntime`。 |

---

## 6. 架构红线与风险控制

1. **拒绝空壳通用化**：每个阶段（B1–B4）必须由 EasyV 真实链路或第二个真实接入方验证通过才算关闭，严禁做出“页面很炫、后台无真实执行闭环”的演示型配置台。
2. **严守模块化单体边界**：新增 `prompt`、`toolregistry`、`action` 均为 `backend-java` 内的逻辑 feature 包（仅暴露 `api`），不拆多 Maven module、不建微服务、不引入新的基础设施中间件。
3. **安全与契约零妥协**：无论 Prompt/Tool/Ontology 如何配置化与热加载，**权限注入、冻结版本绑定、写回实时前态校验、审计落库**永远由 Java 确定性内核强制执行，不允许任何配置绕过或降级。
4. **并行保障 EasyV 现网稳定**：路线 B 改造采取“新底座抽象 + EasyV 渐进迁入适配器”的绞杀者模式，不破坏现有 EasyV 已验收功能与历史会话只读快照兼容；EasyV 的公司环境上游连通与 D 阶段业务验收按原责任线独立推进，互不阻塞。

---

## 7. B1 执行顺序与持续推进

首期只交付一个用户可验收的专题。场景使用目的由用户确认，场景词表映射由业务审核，结果比较的是当前冻结规则。未映射、无规则覆盖与用图差异各有独立状态。图表目录里的分类不能代替屏幕的实际用途。首题的对象与状态定义见 [专题验收设计](./governed-text-to-sql.md#9-首个交付切片与推进顺序)。

| 顺序 | 交付 | 核对证据 |
|---|---|---|
| **B1.0 固定题目与参考答案** | 核对本地冻结集与 V35 产品，选定授权大屏、用途和场景映射。登记真实澄清或拒答，区分数据缺口、口径歧义、已有能力未命中和表达能力不足。 | 同一冻结集下经业务审核的状态、数量和区域 ID。没有可信数据时登记具体缺口，先做独立的契约与本地工程验证。 |
| **B1.1 接通专题查询** | 在现有 Agent 循环加入首条审核模板和 Skill。Git 作为模板和 Skill 定义来源。沿现有共用授权和版本绑定展开逻辑对象，执行只读查询并保存证据。 | 同范围 SQL 对账，非法参数、越权对象、过期版本、历史追问和预算回归。模板、参数和本体版本可从当次执行证据核对。 |
| **B1.2 接通 Prompt 独立发布** | 使用持久化版本和激活指针管理首个真实 Prompt。沿现有版本与审计体系在任务进入执行前固定具体 Prompt、Skill 和 Tool 版本，避免中途切换造成混用。 | 运行同一场景对照两个 Prompt 版本，校验必填变量和工具白名单，恢复上一激活版本，核对新旧执行各自的版本。 |
| **B1.3 业务与工程验收** | 接上类型化结果的条形图、表格与区域下钻，在试用前后核对首题与既有业务路径。 | 同一结果切换视图不重新取数，下钻 ID 与标准答案一致，权限和冻结证据贯通。发布回执区分本地快照、test、真实模型评测及失败情况。 |

持续推进使用现有业务问题清单、执行审计和验收回执。每次交付后由业务审核者确认题目与口径，领域开发者记录能力边界、使用版本和剩余缺口，环境验收者记录发布与回退证据。把问题归到已有指标、查询模板或领域函数、数据缺口、表达缺口，再决定下一批。具体负责人由团队指派，每项只保留一个可核查入口和一份结果回执。

**启动核对（2026-11-28）**。对当前仓库做了 Java 架构、Agent、语义策略生成、开放对象契约和范围校验的定向回归，共 68 项通过。Web 的 Cube 版本规则、图表与表格切换、统计下钻共 25 项通过。检查了本地归档的六份快照清单，均无 V35 图表配置事实表。首题参考答案和新 Prompt 的真实模型评测仍待实现阶段验证。工程工作可先从现有规划评测集、数据与证据契约入手，业务对账需要包含 V35 的正式冻结集和已确认的场景映射。

下一批由实际证据触发。**B2** 等第二个动作已有明确调用者和可验证的确认、写回与读回。**B3** 等第二个数据域、对象关系与权限样本明确，并完成 Cube 模型版本隔离技术验证。**B4** 的多源接入由实际数据量、时效要求和版本可回读性决定，前端扩展由真实结果形状决定。自由 SQL 的重开按第 5 节评估。D 的真实源业务验收仍记录在 [D 阶段计划](../acceptance/d-operations-plan.md)。

### B1 实施记录

首个 `SQL_TEMPLATE` 与专题 Skill 已接入现有 EasyV Agent。工具目录仅向配置了专用读取账号、持有所选原型且冻结集合含所需产品的执行公开。模型提供已注册的模板 ID。服务端复用对象查询的成员资格、授权和资产版本约束，绑定所选大屏并在 PostgreSQL 只读事务内执行。模板源码随 Git 审核发布。结果由同一组数据生成条形图和表格视图，统计项保存可重验的原区域绑定。 [专题声明](../../backend-java/src/main/java/com/dip3/ontologyagent/easyv/internal/domain/EasyVAnalysisTemplates.java) · [正式只读角色授权](../../scripts/sql/grant-easyv-template-reader.sql)

`SQL_TEMPLATE_READER_USERNAME` 和 `SQL_TEMPLATE_READER_PASSWORD` 为空时该工具不进入目录。具备 V35 数据的环境可由其平台库管理员创建专用登录角色，仅授予首题所需列，再由部署配置注入。实际业务对照前须确认场景映射。当前模板使用组件留存的已知同名场景，保留未映射、无推荐规则、图表停用与匹配不唯一等状态。规则比较不构成业务适配认证。

本地 Testcontainers 已验证有限列权限、冻结版本与用户范围、删除成员、重复推荐去重及注入样式参数。2026-11-29 B1 发布到 easyv-dev，V36 和专用只读角色验证通过。受限验收账号在正式 V35 冻结集选两张大屏，真实模型调用审核模板。独立参考与审计的 22 个分组、15 个区域、30 个组件逐项一致，图表和一次实际区域下钻通过。该场景样本采用组件留存场景。Prompt 在线切换与恢复同日在 test 通过。 [发布与对账回执](../easyv-dev-deployment.md#b1-大屏用图专题发布与对账2026-11-29)

首题取证核对了上游导出代码和 20261022 图表配置。原型组件的 `sceneType` 来自指标，`sceneTag` 来自图表映射，二者分别保留。2026-11-29 只读核对了本地最新冻结集（2026-10-27 08:47:59 +08:00）。其中 3,208 条组件的留存场景均为已有中文值。总览指标 1,933、趋势分析 532、对比排行 465、占比结构 212、分布关系 41、基础表格 18、过程管理 7。该集只有 9 类数据产品，缺少 V35 推荐规则。本机平台库仍是 V33，六份本地归档均无 V35 图表事实。

公司正式 V35 冻结集同日只读核对了 4,701 条组件，全部为已有中文场景。上游旧规划把 `geographic` 归为分布关系，原始字段定义指与地理位置关联，V35 配置了独立的地理分布推荐。经业务确认，模板 v2 用地理分布对照 `geographic`，其余三个值沿用源规划对应关系。映射已随模板 v2 发布到 easyv-dev。用户填写的大屏用途用于理解问题，按新用途评估实际适配性仍需要独立场景依据。 [映射与首题口径](./governed-text-to-sql.md#9-首个交付切片与推进顺序)

多屏专题从大屏目录的「选择大屏进行分析 → 只读分析」发起。选定最多三张大屏，填写用途并提问，服务端固定所选对象、冻结集和专题版本。专题复用已有规划、预算、审计和图表渲染。类型化的查询行保存在专题审计中，图表和表格复用同一结果；分组超过 50 行时明确要求缩小范围。普通追问延续上次选择并重新校验授权，数据集更新时提示重新打开对象。目录中的「检查与改进」继续执行批量检查所需的区域和指标完整性校验。

2026-11-29 在本地 Chromium 对编译后的工作台进行验证。选中两张样本大屏后分别提交检查与只读分析，BFF 收到了相同范围、冻结集和会话 Cookie，只有只读分析带用户指定的问题。只读会话直接呈现分析结果。将样本图表切换成表格后，第二行发出的下钻请求携带原执行、冻结集和绑定 ID，工作台可查看对应区域。浏览器使用契约样本服务。隔离 PostgreSQL 对账验证两张授权屏幕的区域 ID 和推荐计数，同时排除同批中的越权屏幕，并在结果超过上限时返回明确错误。同日完成上述公司 test 发布和正式 V35 两屏对账。

多屏入口一轮 Java 本地回归 950 项通过并打包成功。Web 368 项通过、5 项既有可选场景跳过，生产构建通过。

#### B1 工具注册与 Skill 声明

EasyV 工具声明同时驱动规划目录、允许的输入组合、预算计数与历史工具名校验。子调用审计保存工具版本。专题在提交时绑定工具、Skill、SQL 模板和 Prompt 的具体版本，绑定不一致时拒绝执行。实际数据权限由语义编译、对象读取和 SQL 模板执行路径复核。

专用读取连接池每个 Java 实例最多 4 条连接。Git 模板校验拒绝物理 schema 引用、SQL 注释及重新声明来源别名，仅用于已审核模板。模板 v2 支持冻结规则中的同名新场景，缺失或无效推荐层级不计入规则覆盖。升级模板、Skill 或 Tool 版本前，暂停新分析提交并先排空分析队列。已有快照仍按当次证据解释。

专题 Skill 声明适用的选中对象类型、工具和 Prompt、参与选屏过滤的逻辑来源，以及柱状图的分组字段、指标列和下钻目标。非参考数据来源须绑定所选范围。对应旧结果的工具名、图表字段与下钻 ID 沿用现有契约。 [Tool Registry](../../backend-java/src/main/java/com/dip3/ontologyagent/toolregistry/api/ToolRegistry.java) · [EasyV 工具声明](../../backend-java/src/main/java/com/dip3/ontologyagent/easyv/internal/domain/EasyVToolCatalog.java) · [首个专题 Skill](../../backend-java/src/main/java/com/dip3/ontologyagent/easyv/internal/domain/EasyVAnalysisTemplates.java)

2026-11-29 本地 Java 全量回归 952 项通过并打包成功，Web 368 项通过、5 项既有可选场景跳过。专题回归覆盖工具口径、图表标题、回答上下文和子调用审计。本地缺少 Provider 配置，正式模型评测改在 easyv-dev 部署机的隔离环境执行。

同日本地评审收口后的 Java 全量 960 项通过并打包成功，Web 368 项通过、5 项既有可选场景跳过。隔离 PostgreSQL 验证了连接池中的语句超时与后续查询恢复、高权限角色拒绝、非法模板定义拒绝、新增场景和空层级。定向回归补验历史任务的 Prompt 版本号解析，以及未发布本体返回 HTTP 422、已发布 Prompt 返回作者和时间。

同日使用 easyv-dev 的 `deepseek-flash` 配置，在独立 Testcontainers PostgreSQL 上运行真实模型门禁。既有题通过 77/80（96.25%，门槛 90%），55 道时间题的时间条件均正确（门槛 100%）。选屏冻结规则对照和仅按新用途判断两条专题规划用例均通过。三道未通过题 `t11`、`g05`、`u06` 都在「组合成功率」上额外加了 `actionType=appGeneration`，与题库口径不符。报告保存在部署机 `/opt/ontology-agent-release-private/b1-benchmark-20261129/eval/target/eval/`。旧场景映射确认后，PostgreSQL 模板、工具和能力共 38 项定向回归通过。

模板 v2 发布前 Java 全量 961 项通过。easyv-dev 切换 Java 后用同一正式冻结集复跑两张大屏，22 个分组、15 个区域、30 个组件与独立结果一致，下钻和越权拒绝均已实测，审计确认 SQL 模板 v2、Prompt V1。 [模板 v2 发布复验](../easyv-dev-deployment.md#sql-模板-v2-发布复验)

#### B1.2 Prompt 发布与回滚

首个资产 `easyv-chart-recommendation-planner` 只负责向模型说明何时调用专题工具。工具入参、授权、预算、统计口径和结果解释由 Java 执行层维护。评审收口后，仅从「只读分析」发起的合资格选屏分析及追问在提交时固定 Prompt、Skill 和 SQL 模板版本。常规单屏和批量检查独立运行。升级本体时，同步准备并发布匹配本体版本的专题 Prompt，再验证只读专题。Worker 领取后按编号读取该版本，准备工具时重新核对授权对象范围。相同幂等键复用原任务版本。主 Agent 入参审计和专题子调用输出都可以核对 `promptVersionId`。

平台管理员可通过经 Web BFF 转发的 API，在应用运行时发布及回退。首次部署仍需独立执行 V36 迁移。

| 操作 | 请求 | 用途 |
|---|---|---|
| 查看活动版本和历史 | `GET /api/admin/prompts/easyv-chart-recommendation-planner/versions` | 获取 `activeVersion`、内容和对应本体版本。 |
| 发布新版本 | `POST /api/admin/prompts/easyv-chart-recommendation-planner/versions` | 请求包含 `expectedActiveVersion`、已发布的 `ontologyVersionId` 和保留 `{{templateId}}` 的 `content`。 |
| 重新激活历史版本 | `POST /api/admin/prompts/easyv-chart-recommendation-planner/versions/{version}/activate` | 请求包含 `expectedActiveVersion`。将 `{version}` 设为希望恢复的历史版本。 |

两个写操作会校验客户端读取时的活动版本，发生冲突时重新读取。切换与 `prompt.version.activated` 审计同事务提交，发布失败不会留下半成品或切换活动版本。 [API 契约](../../contracts/backend/openapi.yaml) · [V36 迁移](../../backend-java/src/main/resources/db/migration/V36__version_analysis_prompts.sql)

本地 V36 Testcontainers 和 HTTP 测试通过，覆盖管理员发布 V2、回退 V1、变量校验、拒绝普通账号、审计失败事务回滚，以及同键重提保留任务绑定。单屏 Agent 工程测试验证了排队版本的指引进入模型请求，实际专题调用保存同一版本和结果证据。Java 本地回归 945 项通过并打包成功，Web 368 项通过、5 项既有可选场景跳过，生产构建通过。真实模型集成门禁在环境初始化时缺少 Provider 配置，未取得真实模型评测结果。

2026-11-29 已在 easyv-dev 经工作台 API 验证在线 v1 → v2 → v1。两个切换后提交的真实专题任务分别使用 v2 和 v1，既有执行绑定保持，活动版本恢复 v1。 [test 演练回执](../easyv-dev-deployment.md#b1-大屏用图专题发布与对账2026-11-29)

## 8. 后续评审与交接

- B1.0 先确认首批业务审核者、同冻结集参考答案和本地数据缺口。公司环境的快照导出及 test 发布沿用正式环境边界与入口。 [环境说明](../environments.md)
- B1 先采用数据库 Prompt 版本和 Git 模板/Skill 定义。Prompt 发布入口和具体表结构由实现验证，确保活动版本可审计、可回退，发布失败能定位。
- 选出第二个真实动作和第二个轻量领域后，分别评审 B2 和 B3 的公共契约。Cube 热加载验证覆盖并发查询、版本隔离和失败时继续使用已发布版本。
