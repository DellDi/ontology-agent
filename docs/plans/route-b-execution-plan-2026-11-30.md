# 路线 B 当前阶段落地实施计划（B2 收口 → B3 动态本体与动态集成）

> 日期：2026-11-30 · 状态：**执行计划（当前排期主入口）**
> - 对应需求说明：[路线 B 近期落地需求重点与 B3 动态本体需求说明](../requirements/platform-focus-and-b3-dynamic-ontology-2026-11-30.md)
> - 架构总纲：[路线 B：平台化抽象与通用本体底座演进方案](../architecture/platform-abstraction-roadmap.md)
> - 既有阶段回执：[B1 验收回执](../acceptance/route-b1-governed-analysis-2026-11-29.md) · [B2 演练回执](../acceptance/route-b2-action-runtime-2026-11-30.md)

---

## 1. 总体排期路线图

```mermaid
flowchart LR
    S0["阶段 0\n主干同步 + B2 代码收口"] --> S1["阶段 1\nB2 easyv-dev 真源验收与合入"]
    S1 --> G1{"Gate 1\n是否做 B2.5 契约收敛?"}
    G1 -- 是（1-2天） --> S2["阶段 2（可选）\nB2.5 ActionRegistry + 统一协议"]
    G1 -- 否（直奔 B3） --> S30
    S2 --> S30["B3.0 技术探针\nCube 动态热加载 + 第二域定标"]
    S30 --> S31["B3.1 动态本体 IR 持久化\n与发布门禁校验"]
    S31 --> S32["B3.2 动态语义编译\n与 Cube 版本隔离热加载"]
    S32 --> S33["B3.3 通用 ABAC\n与管理台建模发布"]
    S33 --> S34["B3.4 EasyV 无损纳管\n与第二域端到端验收"]

    P1["并行线\n常驻采集恢复 · 本地 V35 快照同步 · D 业务验收"] -.独立推进.-> S1
```

---

## 2. 阶段 0：主干同步与 B2 代码收口（✅ 已完成并随本轮合入 `main`）

**目标**：消除分支长期滞后风险，修复 B2 代码评审发现的 P1/P2 缺陷并完成 `linux/amd64` 镜像全链路演练，使 B2 代码达到可上 `easyv-dev` 的生产级标准。

| 工作项 | 具体做法与代码落点 | 状态与验收证据 |
|---|---|---|
| **0.1 分支合入与推送 `main`** | 将已通过验收的 B1、已通过隔离演练的 B2 与标准化文档规整统一合入 `main` 并推送远端。 | ✅ 随本轮合入 `main` 并推送 `origin/main`。 |
| **0.2 B2 P1-1：`confirm` 异常防悬空** | [ActionRuntimeService.java](../../backend-java/src/main/java/com/dip3/ontologyagent/action/internal/application/ActionRuntimeService.java) 捕获非预期运行时异常并落库 `unknown` 终态保留审计。 | ✅ 已于 `aae2e62` 完成，Java 967 项全量回归通过。 |
| **0.3 B2 P1-2：源表 `update_time` 判空** | [EasyVApplicationRenameDatabaseAdapter.java](../../backend-java/src/main/java/com/dip3/ontologyagent/easyv/internal/adapter/out/writeback/EasyVApplicationRenameDatabaseAdapter.java) 拒绝缺失或无效源更新时间。 | ✅ 已于 `aae2e62` 完成，Testcontainers 集成测试通过。 |
| **0.4 B2 P1-3：恢复操作文案透明化** | [application-rename-panel.tsx](<../../src/app/(workspace)/workspace/analysis/[sessionId]/_components/renderer/application-rename-panel.tsx>) 核查按钮明确提示可继续保存。 | ✅ 已于 `aae2e62` 完成，Chromium 生产构建验证通过。 |
| **0.5 B2 P2 加固与镜像演练** | V37 增补 `proposal_key` 局部唯一索引；`EasyVApplicationRenameController` 补日志；`JsonCodec` 复用受管 `ObjectMapper`；`compose.easyv-dev.yaml` 写回配置仅注入 backend；`Dockerfile.java.runtime` 刷新镜像摘要并完成 `linux/amd64` OCI 演练。 | ✅ 已于 `aae2e62` / `27a325a` / `5d0e76e` 完成（详见 [B2 演练回执](../acceptance/route-b2-action-runtime-2026-11-30.md#6-2026-11-30-跨版本确认评审收口与容器镜像演练)）。 |

---

## 3. 阶段 1：B2 `easyv-dev` 真实源验收与合入

**目标**：关闭 B2 退出门禁，完成目标环境的真实源双动作验证。

| 工作项 | 具体做法 | 验收标准与回执 |
|---|---|---|
| **1.1 准备最小权限写回配置** | 在公司测试源数据库创建/配置最小权限专用写回角色（仅授予 `ai_screen_app(app_name, update_time)` 及块内改造所需最小列更新权限），注入 `easyv-dev` 私有部署配置，不提交密钥入库。 | 核验该角色无删表、无无关表写入权限；`prepare` 列权限检查通过。 |
| **1.2 执行 V37 迁移与 B2 发布** | 备份平台库（校验 `pg_restore --list`），排空分析队列，独立执行 Flyway V37 迁移，更新 Java API/Worker 与 Web 镜像。 | 历史 V36 动作记录无损可读；匿名/普通账号边界回归通过；服务健康检查 UP。 |
| **1.3 双动作真实源验收** | 选定授权测试应用与已绑定所有者账号，经工作台 BFF 完成：① 应用改名（预览零写入 → 确认保存 → 实时读回 → 重复确认零追加写入 → 并发修改后冲突拒绝 → 改回原名复原）；② 块内改造回归验证。 | 留存发布与对账回执至 [easyv-dev-deployment.md](../easyv-dev-deployment.md)，停用临时验收账号；`gc/b2-action-runtime` 合入 `main`。 |

---

## 4. 阶段 2（Gate 1 决策项）：B2.5 动作契约收敛（可选，1–2 天）

> **决策时机**：阶段 1 完成后、启动 B3 前由团队拍板。若优先推进 B3，本阶段直接跳过，待 B3 落地且出现首个真实 HTTP 外部动作时并入 **B2-v2**。

若决定执行 B2.5，仅收敛确定性骨架，**不空造 Webhook 执行器**：
1. 在 `action.api` 新增 `ActionHandler` / `ActionRegistry` SPI，将 `EasyVBlockActionService` 与 `EasyVApplicationRenameService` 注册为同契约处理器（声明 `actionType`、目标 `objectKey`、权限校验、`prepare/confirm`）。
2. 收敛统一 REST 入口 `/api/analysis/sessions/{sessionId}/actions/{actionType}/...` 与统一前端 `ActionProposalBlock`（携带前后 Diff 描述、影响提示与确认契约），旧路由保留兼容转发。
3. 规划 `platform.easyv_block_actions` 向平台级 `platform.actions` 过渡（或视图兼容），消除表名中的单域痕迹。

---

## 5. 阶段 3：B3 动态本体管理与动态集成实施计划

**目标**：打通“数据库元数据定义 → 完整性校验与审批发布 → Cube 动态编译与版本隔离热加载 → 通用 ABAC → 零 Java 代码接入第二真实业务域”。严守单 Maven artifact 与 ArchUnit 模块边界。

### B3.0 技术探针与第二域定标（硬前置，不通过不开编码）
| 工作项 | 做法 | 退出门禁 |
|---|---|---|
| **3.0.1 Cube 动态热加载与版本隔离探针** | 在隔离 Docker 环境中验证 Cube 消费动态生成 Schema（按 `ontology_version_id` 命名空间/上下文隔离）与热重载机制；测试并发查询下切换版本及加载非法模型时的回退行为。 | 产出可复现探针脚本与结论文档：确认并发查询零中断、非法 Schema 不破坏已发布版本、延迟在可接受范围。 |
| **3.0.2 确定第二个真实轻量化业务域** | 从现有业务或公司中台数据表中选定第二个真实域（至少 3 个对象、2 条关系、3 个指标、含行级权限与至少 1 个受限角色对象），明确数据表来源、物化方式与业务核对人。 | 登记第二域对象/关系/指标/权限样例表，作为 B3 端到端验收标尺。 |

### B3.1 本体元数据持久化与发布门禁
- **代码落点**：`ontology` feature（复用 `platform.ontology_versions` 等 14 张治理表，按需新增 `V38+` 补全语义 IR 字段）+ `semantic.api`（扩展 `SemanticModel` 加载端口 `SemanticModelCatalog`）。
- **核心改动**：
  1. 定义可序列化的 `OntologySemanticDefinition`（对象、属性、关系、指标、ABAC 规则、数据产品绑定），与 `SemanticModel` IR 一一映射；
  2. 实现 `OntologyIntegrityValidator`：发布前校验无悬空 Link、受限对象必有权限绑定、无非法成员资格环、已激活 `Prompt` / `SqlTemplate` 兼容性；
  3. 保留 `ServiceLoader` Code-first 导入/导出工具，支持将 Java 声明导出为标准草稿 JSON 提交审批。
- **验证**：Testcontainers 覆盖草稿创建 → 校验拒绝（悬空 Link / 缺权限 / 环依赖）→ 审批发布 → 按 `ontology_version_id` 不可变读取。

### B3.2 动态语义编译与策略热加载
- **代码落点**：`semantic` feature（升级 [CubeModelGenerator.java](../../backend-java/src/main/java/com/dip3/ontologyagent/semantic/api/CubeModelGenerator.java) 与 Cube 适配器）+ `cube/conf/cube.js`。
- **核心改动**：
  1. 本体发布事务提交前，调用动态编译器生成该 `ontology_version_id` 对应的 Cube Schema 与 `semantic-access-policy`，执行**四方漂移门禁检查**（元数据 vs Cube 策略 vs `PostgresObjectQueryAdapter` vs `SqlTemplate` 展开）；
  2. 按 B3.0 探针确认的机制推送/热加载至 Cube，JWT 签发携带 `ontologyVersionId` + `productVersions` 实现版本隔离；
  3. 热加载失败时发布事务回滚或保持旧版本激活指针不变（fail loud，绝不产生半发布状态）。
- **验证**：并发压力测试下发布 vN+1，验证旧会话按 vN 查询与新会话按 vN+1 查询同时成功；注入损坏模型验证旧版本不受影响。

### B3.3 通用声明式 ABAC 与管理台建模发布流
- **代码落点**：`auth` / `capability` / `semantic`（声明式 Scope 解析器）+ Web 管理台 `src/app/(admin)/admin/ontology/`。
- **核心改动**：
  1. 实现通用 `DeclarativeScopeResolver`：按本体 `ScopeBinding` 声明解析行级过滤（`organizationId` / `projectIds` / `areaIds` / `subject_bindings`）、参考数据与角色白名单，替代域内手写权限硬编码；
  2. 升级管理台 `/admin/ontology`：第一批先交付**结构化表单/JSON 建模 + 完整性与权限预览 + 审批发布 + 版本切换/只读回放**；第二批在闭环跑通后再叠加可视化连线画布。
- **验证**：用第二域跑通「管理台录入 → 校验通过 → 审批发布 → 工作台选域问数 + 对象下钻 + 跨账号越权拒绝」，全程零 Java 业务代码改动与零应用重启。

### B3.4 EasyV 本体无损纳管与全量回归
- **核心改动**：
  1. 将现有 `EasyVOntologyModel` + `EasyVChartConfiguration` 导出并导入为正式元数据版本，验证 `SemanticModel` 运行态完全由元数据驱动；
  2. 顺手修复 B1 模型评测中 3 道错题（`t11`、`g05`、`u06` 在“组合成功率”误加 `actionType=appGeneration` 的口径歧义）。
- **验证**：历史会话按旧 `ontology_version_id` 只读回放全部通过；Java/Web 全量门禁 + 真实模型规划评测（目标 ≥95%，时间题 100%）通过。

---

## 6. 并行治理线（不阻塞但须跟踪）

| 并行事项 | 目标 | 关联文档 |
|---|---|---|
| **公司常驻采集恢复与本地快照同步** | 确认 `ontology_agent_ingest` 稳定运行后按需恢复定时采集，并用 `scripts/local-data export/import/verify` 同步一份含 V35/V36 的冻结集到本地，消除本地与 `easyv-dev` 的数据代差。 | [environments.md](../environments.md) · [easyv-dev-deployment.md](../easyv-dev-deployment.md) |
| **D 阶段多屏改造业务验收** | 独立推进一批大屏检查 → 逐项确认修改 → 真实源读回与人工耗时基线对比，不与路线 B 平台验收混同。 | [d-batch-screen-review-plan-2026-10-31.md](./d-batch-screen-review-plan-2026-10-31.md) |
| **B1/B2 运维体验微调** | 若后续 Prompt 变更频率上升，在 `/admin` 补轻量化 Prompt 版本查看/发布/回滚页（当前已具备完整后端与 BFF API）。 | [route-b1-governed-analysis-2026-11-29.md](../acceptance/route-b1-governed-analysis-2026-11-29.md) |

---

## 7. 统一质量门禁与风险控制

- **代码与架构门禁**：每个切片合入前必须通过 `mvn -f backend-java/pom.xml test`（含 ArchUnit 与 Testcontainers）、`pnpm test:web`、`pnpm lint`、`pnpm build`；涉及 LLM 规划/Prompt 变更须跑 `-Plive-integration` 真实模型评测。
- **环境红线**：严守 [AGENTS.md](../../AGENTS.md) 与 [environments.md](../environments.md)——不擅自连接或写入公司库、不回显 `.env*` 密钥、发布前必做可验证备份并记录环境与冻结集回执。
- **防空壳止损闸门**：若 B3.0 找不到真实第二业务域或 Cube 动态隔离探针不可行，必须立即停下重评方案（如调整语义引擎形态），严禁在没有真实编译执行闭环的情况下堆砌前端建模页面。
