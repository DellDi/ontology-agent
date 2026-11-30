# 路线 B1：AI 资产与受治理专题查询实施与验收回执

> 日期：2026-11-29 · 状态：**已完成并达到退出门槛**（B1 模板 v2 已发布 `easyv-dev` 对账通过，Prompt 在线发布与回退实测通过，真实模型评测门禁通过，旧场景映射经业务确认）。
> - 归属架构总纲：[路线 B：平台化抽象与通用本体底座演进方案](../architecture/platform-abstraction-roadmap.md)
> - 对应专题设计参考：[受治理的 Text-to-SQL 与自定义分析能力架构评审稿](../requirements/governed-text-to-sql-2026-11-28.md)
> - 目标环境发布回执：[easyv-dev B1 大屏用图专题发布与对账](../easyv-dev-deployment.md#b1-大屏用图专题发布与对账2026-11-29)
> - 注：本文档自原 [platform-abstraction-roadmap.md](../architecture/platform-abstraction-roadmap.md) §7 无损迁出，完整保留 2026-11-28 至 2026-11-29 期间的实施、对账与验证证据。

---

## 1. B1 执行顺序与验收核对表

首期只交付一个用户可验收的专题：**「选中的大屏实际用图与当前冻结场景推荐有哪些差异」**。场景使用目的由用户确认，场景词表映射由业务审核，结果比较的是当前冻结规则。未映射、无规则覆盖与用图差异各有独立状态。图表目录里的分类不能代替屏幕的实际用途。首题的对象与状态定义见 [专题验收设计](../requirements/governed-text-to-sql-2026-11-28.md#9-首个交付切片与推进顺序)。

| 顺序 | 交付 | 核对证据 | 状态 |
|---|---|---|---|
| **B1.0 固定题目与参考答案** | 核对本地冻结集与 V35 产品，选定授权大屏、用途和场景映射。登记真实澄清或拒答，区分数据缺口、口径歧义、已有能力未命中和表达能力不足。 | 同一冻结集下经业务审核的状态、数量和区域 ID。没有可信数据时登记具体缺口，先做独立的契约与本地工程验证。 | ✅ 已完成（业务已确认 4 个旧场景值映射） |
| **B1.1 接通专题查询** | 在现有 Agent 循环加入首条审核模板和 Skill。Git 作为模板和 Skill 定义来源。沿现有共用授权和版本绑定展开逻辑对象，执行只读查询并保存证据。 | 同范围 SQL 对账，非法参数、越权对象、过期版本、历史追问和预算回归。模板、参数和本体版本可从当次执行证据核对。 | ✅ 已完成（模板 v2 在 `easyv-dev` 对账一致） |
| **B1.2 接通 Prompt 独立发布** | 使用持久化版本和激活指针管理首个真实 Prompt。沿现有版本与审计体系在任务进入执行前固定具体 Prompt、Skill 和 Tool 版本，避免中途切换造成混用。 | 运行同一场景对照两个 Prompt 版本，校验必填变量和工具白名单，恢复上一激活版本，核对新旧执行各自的版本。 | ✅ 已完成（`easyv-dev` 在线 `v1 → v2 → v1` 通过） |
| **B1.3 业务与工程验收** | 接上类型化结果的条形图、表格与区域下钻，在试用前后核对首题与既有业务路径。 | 同一结果切换视图不重新取数，下钻 ID 与标准答案一致，权限和冻结证据贯通。发布回执区分本地快照、test、真实模型评测及失败情况。 | ✅ 已完成（含 `deepseek-flash` 77/80 模型门禁） |

**启动核对（2026-11-28）**：对当时仓库做了 Java 架构、Agent、语义策略生成、开放对象契约和范围校验的定向回归，共 68 项通过；Web 的 Cube 版本规则、图表与表格切换、统计下钻共 25 项通过。检查了本地归档的六份快照清单，均无 V35 图表配置事实表。

---

## 2. 专题查询、取证与多屏入口实施记录

首个 `SQL_TEMPLATE` 与专题 Skill 已接入现有 EasyV Agent。工具目录仅向配置了专用读取账号、持有所选原型且冻结集合含所需产品的执行公开。模型提供已注册的模板 ID。服务端复用对象查询的成员资格、授权和资产版本约束，绑定所选大屏并在 PostgreSQL 只读事务内执行。模板源码随 Git 审核发布。结果由同一组数据生成条形图和表格视图，统计项保存可重验的原区域绑定。[专题声明](../../backend-java/src/main/java/com/dip3/ontologyagent/easyv/internal/domain/EasyVAnalysisTemplates.java) · [正式只读角色授权](../../scripts/sql/grant-easyv-template-reader.sql)

`SQL_TEMPLATE_READER_USERNAME` 和 `SQL_TEMPLATE_READER_PASSWORD` 为空时该工具不进入目录。具备 V35 数据的环境可由其平台库管理员创建专用登录角色，仅授予首题所需列，再由部署配置注入。规则比较不构成业务适配认证。

- **隔离数据库与 test 首次发布对账（2026-11-29）**：本地 Testcontainers 已验证有限列权限、冻结版本与用户范围、删除成员、重复推荐去重及注入样式参数。同日 B1 发布到 `easyv-dev`，V36 和专用只读角色验证通过。受限验收账号在正式 V35 冻结集选两张大屏，真实模型调用审核模板。独立参考与审计的 **22 个分组、15 个区域、30 个组件** 逐项一致，图表和一次实际区域下钻通过。Prompt 在线切换与恢复同日在 test 通过。[发布与对账回执](../easyv-dev-deployment.md#b1-大屏用图专题发布与对账2026-11-29)
- **首题数据取证与场景映射确认（2026-11-29）**：
  - 核对上游导出代码和 20261022 图表配置：原型组件的 `sceneType` 来自指标，`sceneTag` 来自图表映射，二者分别保留。
  - 只读核对本地最新冻结集（2026-10-27 08:47:59 +08:00）：3,208 条组件的留存场景均为已有中文值（总览指标 1,933、趋势分析 532、对比排行 465、占比结构 212、分布关系 41、基础表格 18、过程管理 7）；该集只有 9 类数据产品，缺少 V35 推荐规则。本机平台库仍是 V33，六份本地归档均无 V35 图表事实。
  - 公司正式 V35 冻结集同日只读核对 4,701 条组件，全部为已有中文场景。上游旧规划把 `geographic` 归为分布关系，原始字段定义指与地理位置关联，V35 配置了独立的地理分布推荐。**经业务确认，模板 v2 用地理分布对照 `geographic`，其余三个值（`realtime` → 总览指标、`trend` → 趋势分析、`comparison` → 对比排行）沿用源规划对应关系。** 映射已随模板 v2 发布到 `easyv-dev`。用户填写的大屏用途用于理解问题，按新用途评估实际适配性仍需要独立场景依据。
- **多屏只读入口与浏览器验证（2026-11-29）**：
  - 多屏专题从大屏目录的「选择大屏进行分析 → 只读分析」发起。选定最多三张大屏，填写用途并提问，服务端固定所选对象、冻结集和专题版本。专题复用已有规划、预算、审计和图表渲染。类型化的查询行保存在专题审计中，图表和表格复用同一结果；分组超过 50 行时明确要求缩小范围。普通追问延续上次选择并重新校验授权，数据集更新时提示重新打开对象。目录中的「检查与改进」继续执行批量检查所需的区域和指标完整性校验。
  - 本地 Chromium 对编译后的工作台验证：选中两张样本大屏分别提交检查与只读分析，BFF 收到相同范围、冻结集和会话 Cookie，只有只读分析带用户指定问题；切换成表格后第二行下钻携带原执行、冻结集和绑定 ID，可查看对应区域（浏览器使用契约样本服务）。
  - 多屏入口一轮 Java 本地回归 950 项通过并打包成功；Web 368 项通过、5 项既有可选场景跳过，生产构建通过。

---

## 3. 工具注册、Skill 声明与模板 v2 收口记录

EasyV 工具声明同时驱动规划目录、允许的输入组合、预算计数与历史工具名校验。子调用审计保存工具版本。专题在提交时绑定工具、Skill、SQL 模板和 Prompt 的具体版本，绑定不一致时拒绝执行。实际数据权限由语义编译、对象读取和 SQL 模板执行路径复核。[Tool Registry](../../backend-java/src/main/java/com/dip3/ontologyagent/toolregistry/api/ToolRegistry.java) · [EasyV 工具声明](../../backend-java/src/main/java/com/dip3/ontologyagent/easyv/internal/domain/EasyVToolCatalog.java) · [首个专题 Skill](../../backend-java/src/main/java/com/dip3/ontologyagent/easyv/internal/domain/EasyVAnalysisTemplates.java)

- **评审收口与安全加固**：专用读取连接池（`HikariDataSource`）每个 Java 实例最多 4 条连接。Git 模板校验拒绝物理 schema 引用、SQL 注释及重新声明来源别名，仅用于已审核模板。模板 v2 支持冻结规则中的同名新场景，缺失或无效推荐层级不计入规则覆盖。**升级模板、Skill 或 Tool 版本前，暂停新分析提交并先排空分析队列**；已有快照仍按当次证据解释。
- **专题 Skill 边界**：声明适用的选中对象类型、工具和 Prompt、参与选屏过滤的逻辑来源，以及柱状图的分组字段、指标列和下钻目标。非参考数据来源须绑定所选范围。对应旧结果的工具名、图表字段与下钻 ID 沿用现有契约。
- **回归与真实模型评测门禁（2026-11-29）**：
  - 评审收口后本地 Java 全量 960 项通过并打包成功，Web 368 项通过、5 项既有可选场景跳过。隔离 PostgreSQL 验证连接池语句超时（`57014`）与后续查询恢复、高权限角色拒绝、非法模板定义拒绝、新增场景和空层级；定向回归补验历史任务 Prompt 版本号解析、未发布本体返回 HTTP 422、已发布 Prompt 返回作者和时间。
  - 使用 `easyv-dev` 的 `deepseek-flash` 配置在独立 Testcontainers PostgreSQL 上运行真实模型门禁：既有题通过 **77/80（96.25%，门槛 90%）**，**55 道时间题 100% 正确**，新增「选屏冻结规则对照」和「仅按新用途判断」两条专题规划用例均通过。三道未通过题 `t11`、`g05`、`u06` 均在「组合成功率」上额外加了 `actionType=appGeneration`，与题库口径不符（留待后续顺手收敛）。报告保存于部署机 `/opt/ontology-agent-release-private/b1-benchmark-20261129/eval/target/eval/`。
  - 旧场景映射确认后，模板 v2 发布前 Java 全量 **961 项通过**。`easyv-dev` 切换 Java 后用同一正式冻结集复跑两张大屏，22 个分组、15 个区域、30 个组件与独立结果一致，下钻和越权拒绝均已实测，审计确认 SQL 模板 v2、Prompt V1。[模板 v2 发布复验](../easyv-dev-deployment.md#sql-模板-v2-发布复验)

---

## 4. Prompt 独立发布与回滚记录（B1.2）

首个受管资产 `easyv-chart-recommendation-planner` 只负责向模型说明何时调用专题工具；工具入参、授权、预算、统计口径和结果解释均由 Java 执行层维护。仅从「只读分析」发起的合资格选屏分析及追问在提交时固定 Prompt、Skill 和 SQL 模板版本，常规单屏和批量检查独立运行。升级本体时，同步准备并发布匹配本体版本的专题 Prompt，再验证只读专题。

| 操作 | 请求 | 用途 |
|---|---|---|
| 查看活动版本和历史 | `GET /api/admin/prompts/easyv-chart-recommendation-planner/versions` | 获取 `activeVersion`、内容、作者、时间与对应本体版本 |
| 发布新版本 | `POST /api/admin/prompts/easyv-chart-recommendation-planner/versions` | 校验 `expectedActiveVersion`、已发布 `ontologyVersionId` 与保留 `{{templateId}}` 的 `content` |
| 重新激活历史版本 | `POST /api/admin/prompts/easyv-chart-recommendation-planner/versions/{version}/activate` | 校验 `expectedActiveVersion`，恢复指定历史版本 |

两个写操作均校验客户端读取时的活动版本（并发冲突返回 409），切换与 `prompt.version.activated` 审计同事务提交。[API 契约](../../contracts/backend/openapi.yaml) · [V36 迁移](../../backend-java/src/main/resources/db/migration/V36__version_analysis_prompts.sql)

- **本地验证**：V36 Testcontainers 与 HTTP 测试通过，覆盖管理员发布 V2、回退 V1、变量校验、拒绝普通账号、未发布本体返回 422、审计失败事务回滚与同键重提保留任务绑定。
- **公司 test 演练（2026-11-29）**：在 `easyv-dev` 经工作台管理员 API 实测在线 `v1 → v2 → v1`（无 Java 重部署）。切换后新执行 `4bdbb54e-0b3e-3f82-8836-c931d81824ff` 固定并使用 v2，回退后新执行 `3b6f4d3b-74c4-3499-9205-7b2ac006b24b` 固定并使用 v1，既有执行绑定保持，活动版本恢复 v1。[test 演练回执](../easyv-dev-deployment.md#首次发布与-prompt-演练)
