# easyv-dev 内部演示部署

这套部署复用共享 Ontology PostgreSQL，不启动新的平台数据库，也不让 API/Worker
直连 EasyV 源库。平台事实、审计、版本和 lineage 写入共享库；EasyV 源账号只注入
一次性 `ingest` 或独立 `release-worker` 容器。Property 从平台库中的受控 `erp_staging` 物化 canonical facts，
Cube 与 Neo4j 作为 Property 投影运行。

## B2 共用动作运行时发布（2026-11-30）

公司 `easyv-dev` 的 Web 和 Java 更新为经隔离演练的 `linux/amd64` 镜像 `b2-verify-27a325a`。部署配置来自 `5d0e76e`。发布排空分析任务后停止 Web 和 Java，备份平台库并核对 `pg_restore --list`，再独立执行 Flyway 的 V37。历史动作摘要与活动 Prompt V1 均保持。Java EasyV 健康检查 UP，登录页 HTTP 200，匿名会话接口返回 401。Cube、CubeStore 和暂停的采集发布 Worker 保持原容器。

常驻 Java 保持源写回关闭。经用户授权，真实源验收通过只监听回环的临时 Web 和 Java 验证，临时使用 EasyV test 数据库管理员账号及同环境 Redis。备份、迁移日志和验收回执位于 `/opt/ontology-agent-release-private/b2-action-runtime-20261130-5d0e76e/`。业务动作核对及长期启用边界见 [B2 验收回执](./acceptance/route-b2-action-runtime-2026-11-30.md)。

## B1 大屏用图专题发布与对账（2026-11-29）

### SQL 模板 v2 发布复验

Java API 与分析 Worker 已更新至 `b1-template-v2-20261129-8d68b4798dfd`。本地 Java 全量 961 项通过后构建，服务器核对源码包和 JAR 摘要并排空分析队列后切换。Web 沿用原容器与镜像，Cube、CubeStore 和暂停的采集发布 Worker 保持原实例。当前平台库仍为 V36（checksum `847915686`），活动 Prompt 为 V1，内网登录页 HTTP 200，Java 和 Cube 健康。

同冻结集重新发起两张大屏分析，模板 v2 与独立参考逐项对账一致，共 22 个分组、15 个区域、30 个组件，首选 21、次选 7、未列入当前推荐 2。区域下钻命中对应对象，混入越权大屏请求被拒绝，临时验收账号已停用。正式冻结集没有四个旧值，旧 `geographic` 命中 V35 地理分布规则由隔离 PostgreSQL 用例验证。执行 ID `e8428299-d1a4-3b33-af92-a04077ef0652`，子调用审计确认模板版本 2 和 Prompt V1。私有回执位于服务器 `/opt/ontology-agent-release-private/b1-template-v2-20261129-8d68b4798dfd/`。

恢复 Web 时，Compose 依赖处理意外启动了已停用的旧迁移容器。日志确认它连接旧测试平台库，Flyway 执行 0 项迁移，并重跑了原有 `ontology_facts_reader` 只读授权。该容器已退出，部署及回退脚本已改为直接启动原 Web 容器。

### 首次发布与 Prompt 演练

easyv-dev 的 Web、Java API 和分析 Worker 更新到 `b1-easyv-20261129-b88687c36e8a`。发布使用已验证工作树，源码归档和 JAR 的 SHA-256 在服务器核对通过。平台库备份 76 MB，备份目录可由 `pg_restore --list` 读取。独立执行 V36 迁移后，工作台登录页返回 HTTP 200，Java、Web、Cube 健康。Cube 与 CubeStore 保持原容器，采集发布 Worker 继续暂停。

专题在平台库 `ontology_agent_test` 使用专用账号 `ontology_agent_test_template_reader`。已验证该账号可读专题所需列、默认事务只读，且无后台审计读取、图表表写入和 `platform` schema 使用权限。配置和回执位于服务器 `/opt/ontology-agent-release-private/b1-easyv-20261129-b88687c36e8a/`。发布通过同一共享基础设施 Compose 文件叠加该版本的 `compose.override.yaml`。应用回退版本见私有回执 `services-before.txt`，V36 迁移只新增表和初始 Prompt。

冻结集 `ingest-9cd75f5f-34b5-4072-b9fd-361819ee44bf`（13 类产品）上，用仅有来源主体 `8` 权限的临时验收账号，经工作台 BFF 发起两张大屏的只读分析，真实模型选中审核模板并完成。按同冻结集读取事实、独立分类计数，和模板审计逐项核对 **22 个分组、15 个区域、30 个组件**。首选 21、次选 7、未列入当前推荐 2。图表数据和下钻区域绑定逐条一致，另实读一条下钻验证对应区域。混入其他主体大屏时返回 `OBJECT_NOT_FOUND`。验收账号已退出并停用。对账使用现有冻结集，采集和源写回均保持关闭。

执行 ID `f10ccb61-4ddb-3258-b3ee-4862e3cbcd8d`，子调用 `5a16c589-f377-47fa-9f2a-67110fa57534`，Prompt `easyv-chart-recommendation-planner:1`。正式回执为 `reconciliation.json`。本次验收覆盖两张屏的留存场景与当前冻结推荐对照。 [B1 验收回执](./acceptance/route-b1-governed-analysis-2026-11-29.md)

同日通过工作台的管理员 API 实测 Prompt 从 v1 在线切换到 v2，再回退到 v1。切换期间没有重新部署 Java。上线后新执行 `4bdbb54e-0b3e-3f82-8836-c931d81824ff` 固定并使用 v2，回退后新执行 `3b6f4d3b-74c4-3499-9205-7b2ac006b24b` 固定并使用 v1。两次使用同一 V35 冻结集及专用只读专题。既有 v1 证据与新 v2 证据均保留原绑定，两次切换均有审计。临时管理员、分析员已退出和停用。当前活动版本为 v1，演练的 v2 留在不可变历史中。私有回执为 `/opt/ontology-agent-release-private/b1-benchmark-20261129/prompt-drill.json`。

## 当前运行：复用宿主机 PostgreSQL 和 Redis（2026-11-23）

`172.16.125.3` 上的 `easyv-dev` 常驻 Web、Java、Cube、单节点 CubeStore 四个容器。Java 和 Cube 连接宿主机 `dtstack-postgres` 中的独立 `ontology_agent_test` 库，分别使用应用账号和 facts 只读账号。Java 通过项目专用 ACL 账号连接宿主机 Redis，仅使用自己的分析任务唤醒频道。工作台入口仍是 [http://172.16.125.3:3100](http://172.16.125.3:3100)。

切换前暂停工作台写入并备份平台库。恢复到共享 PostgreSQL 后，71 项表内容与序列指纹一致，Flyway 验证通过，Cube 与 SQL 对账均为 230 个未删除的去重应用。部署目录为 `/opt/ontology-agent-releases/shared-infra-20261123`，切换备份位于 `/opt/ontology-agent-release-private/shared-infra-20261123/platform-before-cutover.dump`。旧 PostgreSQL、Valkey 和 CubeStore Worker 停止并保留；切换后若需回退数据库，先保全共享库中的新增写入。

当天 11:16:49（北京时间），正式账号 `ontology_agent_ingest` 的 11 张源表 `SELECT` 全部复验通过，完成一次 test 源 `RECONCILE`，发布 13 类数据产品。新冻结集为 `ingest-9cd75f5f-34b5-4072-b9fd-361819ee44bf`，Cube 和 PostgreSQL 均查到 291 个未删除的去重应用。采集日志和平台备份位于 `/opt/ontology-agent-release-private/test-reconcile-20261123111556/`。常驻发布 Worker 仍暂停。

当天 14:06 单独发布 Web 镜像 `analysis-drilldown-http-20261123-b4df8a5dd6`，修复内网 HTTP 追问提交、统计对象下钻和侧栏宽度。用浏览器测试数据验证追问请求、对象详情、桌面拖拽和窄屏覆盖布局。验收环境登录页返回 200，未登录会话接口返回 401，四个常驻容器健康。发布回执位于 `/opt/ontology-agent-releases/analysis-drilldown-http-20261123-b4df8a5dd6/deploy-verification.txt`。

当天 14:28 单独发布 Web 镜像 `analysis-scroll-layout-20261123-f1f2739fa1`。对话轮次锚点紧贴左侧栏右缘，消息滚动容器占满对话区，右栏展开和调宽时滚动条跟随边界。浏览器测试覆盖锚点定位、左右栏开合、右栏拖拽和 390px 窄屏。验收环境登录页返回 200，四个常驻容器健康。发布回执位于 `/opt/ontology-agent-releases/analysis-scroll-layout-20261123-f1f2739fa1/deploy-verification.txt`。

## 应用发布：批次复核与测试平台恢复（2026-11-22）

公司验收工作台直接入口为 [http://172.16.125.3:3100](http://172.16.125.3:3100)，原回环绑定仍可使用。Java 与 Web 运行 `batch-review-20261122-42d2895-3df6824230`，Java、Web 与 Cube 均通过健康检查。该版本包含批次复核清单、改造建议定位和保存回执。

原共享 PostgreSQL NodePort 不可达。在该服务器独立的 PostgreSQL 容器中恢复 11 月 5 日 16:27 的迁移前备份，应用 V34、V35 并核对 Flyway。当前最新冻结数据为 **10 月 27 日 08:47:59** 捕获的 `ingest-4733cf60-513a-4415-aab1-da61b0c34128`，含 9 类产品。Cube 查询与 SQL 对账均为 230 个未删除、去重应用。原共享库未覆盖。EasyV dev、test 配置中的上游 NodePort 仍不可达，发布 Worker 暂停，新的 RECONCILE 未执行。发布回执位于 `/opt/ontology-agent-releases/batch-review-20261122-42d2895-3df6824230/deployment-report.json`。

## 上批发布：图表配置与后台审计接入（2026-11-05）

公司 test 已完成平台 V33→V35、正式 RECONCILE 与 Web/API/Cube/发布 Worker 更新，版本 `chart-config-20261105-e2e15d1c92`，来自已测工作树，未伪称新 Git 提交。十三类产品冻结为 `ingest-650b7225-0f93-4404-bbd6-3edf665dfc84`：新增图表配置 15 条、分类 5 个（13 条关系）、场景 9 个（24 条推荐）、后台审计 0 条（源表为空）。源观察时刻 16:29:17，集合冻结于 16:38:47（Asia/Shanghai）。

Java/Web/Cube 健康、发布 Worker 无重启，部署 JAR 与已测包摘要一致；实际统计、受限账号配置读取、审计拒绝和业务范围隔离通过。维护前完整备份可读，24 张保护表与 134 个旧产品版本指纹保持，CubeStore/Valkey 未重建。源写回与周期采集仍关闭。本地快照未同步。

本次用户明确授权以 EasyV `application-test.yml` 的业务连接一次性只读采集，凭据未持久化到常驻服务；原只读账号仍缺新增四表 SELECT，后续工作台刷新须补权限。回执 `/opt/ontology-agent-releases/chart-config-20261105-e2e15d1c92/deployment-report.json`，完整备份、采集量、权限与临时连接边界见 [接入验收记录](./acceptance/easyv-chart-configuration-2026-11-05.md)。

## 上批发布：saas-test 全量刷新与核心指标适配（2026-10-27）

已按用户确认对全部已接入 saas-test 数据重新执行正式 RECONCILE：七类源、九个产品，集合 `ingest-4733cf60-513a-4415-aab1-da61b0c34128` 于 08:47:59（Asia/Shanghai）冻结。双方平台已备份并迁移至 V33，源库只读、源写回关闭，旧版本与账号／会话／动作内容保护校验通过。

API 与发布 Worker 镜像／目录为 `full-refresh-20261027-d1527bb0a2`，Cube 配套模型来自该目录；Web 最终版本见 [详细回执](./acceptance/easyv-core-metrics-refresh-2026-10-27.md)。本批来自已验证工作树而非新 Git 提交；源归档摘要、镜像 revision 与部署 JAR SHA-256 均在私有 `deployment-report.json` 中可核对。CubeStore、Valkey 保留现有容器与版本，没有顺带升级无关依赖。

完整采集结果、唯一源空核心块、公司及本地备份、快照范围核验和实际页面证据见 [全量刷新回执](./acceptance/easyv-core-metrics-refresh-2026-10-27.md)。公司只做部署健康与认证检查，真实业务页面在同步后的本地快照验证。

## 上批发布：D2 按需生成失败巡检（2026-10-23）

Web、API/分析 Worker 与发布 Worker 已更新为 `d-inspection-d5f6ff9`，代码提交 `d5f6ff9abca9caedabcbf3963a4e3995008c8712`。工作台首页增加生成失败巡检入口，沿用正式对象查询的成员资格和账号范围，区分转为失败、首次可见、前后均失败；完整统计后分页展示，并支持把任务/应用问题预填到后续分析。具体口径、权限、完整查询边界和未闭环项见 [D 推进记录](./plans/d-batch-screen-review-plan-2026-10-31.md)。

源归档、已测 JAR SHA-256 与 Java/Web OCI revision 一致，更新前无活动分析或发布任务。Web/backend/Cube healthy、EasyV health UP、登录页 200；Java 与 BFF 巡检接口匿名请求均为 401。发布 Worker RestartCount=0、每日清理保持；四个基础设施容器 ID 不变。沿用 V32，无迁移、采集、源写回或手动清理，源周期采集仍关闭。

回执 `/opt/ontology-agent-releases/d-inspection-d5f6ff9/deployment-report.json`。业务和页面验证在本地同步快照完成，公司只核对部署健康、版本与认证边界。应用回退使用 `d-health-ddaff72` 的 Web、Java 与发布 Worker 镜像及目录，数据库与 Cube 配置不变；公司 C 写回仍未启用。完整 D、源端孤立任务原因、D3 和通知不因本次巡检上线而宣布完成。

## 上批发布：D1 数据健康（2026-10-22）

Web、API/分析 Worker 与发布 Worker 已更新为 `d-health-ddaff72`，代码提交 `ddaff72926d0250c5129b0132551ef0c3359a14e`。新增只读健康视图，独立展示每类产品的最近成功检查、发布与原输入采集时间，最新任务失败时仍保留上一发布依据。代码、契约、验证及下一场景见 [D 推进记录](./plans/d-batch-screen-review-plan-2026-10-31.md)。

源归档、已测 JAR SHA-256 与 Java/Web OCI revision 一致，服务更新前无活动分析/发布任务。Web/backend/Cube healthy、EasyV health UP、登录页 200；Java 与 BFF 的健康元数据入口匿名请求均为 401。发布 Worker RestartCount=0，清理仍启用；四个基础设施容器 ID 保持，Cube 挂载不变。沿用 V32，没有再次迁移、采集、源写回或清理。

回执 `/opt/ontology-agent-releases/d-health-ddaff72/deployment-report.json`。本批仅在本地同步快照完成业务页面与行为验证，公司只检查部署健康和认证边界；没有重复公司业务问题。应用回退使用上一批 `c-workspace-de976ea` 的 Web、Java 与发布 Worker 镜像，平台库不变。公司 C 源写回仍未启用；采集手动、清理 03:00 Asia/Shanghai。

## 上批发布：C 与工作台去框（2026-10-22）

Web、API/分析 Worker 与发布 Worker 已发布 `c-workspace-de976ea`，提交 `de976ea12f078f63dc3afd54352c4bdeda1cb174`。先构建并核对源归档、已测 JAR SHA-256 与 OCI revision，再确认无活动分析/发布任务，暂停消费者备份并完成 V31→V32，最后替换三个应用服务。Web/backend/Cube healthy、EasyV health UP、登录页 200；四个基础设施容器 ID 保持。

备份 `/opt/ontology-agent-backups/c-workspace-de976ea/ontology-agent-ontology_agent_test-20261022222556.dump`（0600、目录 0700），`pg_restore -l` 可读；本批没有执行恢复演练。回执 `/opt/ontology-agent-releases/c-workspace-de976ea/deployment-report.json`。依赖下载在默认 Docker bridge 停滞后，构建改用宿主机网络，锁文件与官方依赖不变。

公司 C 写回适配器代码已发布，但 `EASYV_ACTION_ENABLED` 未启用，不能把本地授权测试源写回证据当作公司已开通。采集保持手动，发布 Worker 的清理配置实测为 30 天、最近 5 个版本，03:00 Asia/Shanghai。未重新采集、修改源数据或执行清理。应用回退沿上一版目录和镜像；V32 是新增动作表，不自动 restore。

同日按用户要求将公司全部 13 个 frozen 集合及依赖导入本地，逐表校验通过，账号与分析历史保持；同步与 D 的首批目标见 [D 推进记录](./plans/d-batch-screen-review-plan-2026-10-31.md)。

## 上批发布：D 血缘采集与发布时点（2026-10-13）

Web/API/分析 Worker 更新到 `d-lineage-times-37c3821`，提交 `37c38213542470d3b42f7160144208a73e1094dc`。数据接入页的冻结版本可查看真实发布完成时间，以及每份输入所对应的原采集任务起止时间；不把无变化复用的旧版本时间视为最近一次检查。沿用平台 V31，不新增迁移，也没有采集、清理或重复公司业务题。

Web/backend/Cube healthy、EasyV health UP、登录页 200，源归档/已测 JAR SHA-256 与 Java/Web OCI revision 一致；其余五容器 ID/启动时间保持。Cube 配置挂载仍为 b-object-complete-0865f53，发布 Worker 仍为 current-data-retention-524f4c3；采集手动、每日 03:00 清理保持。回执 `/opt/ontology-agent-releases/d-lineage-times-37c3821/deployment-report.json`，私有配置不变。应用回退使用 b-object-complete-0865f53 的 Web/backend 镜像与发布目录，数据库及 Cube 不变。本地验证和完整 D 边界见运行记录 §14.27。

## 上批发布：B 工程收尾（2026-10-13）

Web/API/分析 Worker 已发布 `b-object-complete-0865f53`，提交 `0865f53721ea1bfb633203a87fe3006d41c42a61`；关联统计、指标计算依据和一跳关联下钻已上线。Cube 仅同步本体描述，挂载 `/opt/ontology-agent-releases/b-object-complete-0865f53/cube/conf`。Web/backend/Cube healthy、EasyV health UP、登录页 200；源归档/已测 JAR SHA-256 与 OCI revision 一致，其余四容器（release-worker、两个 Cube Store、Valkey）ID/启动时间保持。V31 未迁移，未采集、清理或重复公司业务问题，手动采集和 03:00 Asia/Shanghai 每日清理保持。

回执 `/opt/ontology-agent-releases/b-object-complete-0865f53/deployment-report.json`，私有配置沿用原位置。回退 Web/backend 使用上一版 `b-period-timeline-3ffa9af` 镜像及其发布目录；Cube 配置回退到 `quality-b-semantics-d699c66` 目录。数据库不变。B 工程关闭范围、业务评分依赖及本地生产构建浏览器实测/开发模式限制见 [收尾验收](./acceptance/b-closeout-2026-10-13.md)。

## 上批发布：时间段下钻与操作记录时间线（2026-10-12）

Web 与 Java API/分析 Worker 已发布 `b-period-timeline-3ffa9af`，提交 `3ffa9af6f326091729af5b353f15576cd3d5aebd`。公司只核对健康和部署边界：Web/backend/Cube healthy、EasyV health UP、登录页 HTTP 200；源归档/已测 JAR SHA-256 和 OCI revision 一致，其余五个服务（含发布 Worker）ID/镜像/启动时间保持。V31 沿用，没有迁移、采集、清理或重复公司业务问题。发布 Worker 仍为 `current-data-retention-524f4c3`；手动采集与 03:00 Asia/Shanghai 每日清理设置保持。

发布目录 `/opt/ontology-agent-releases/b-period-timeline-3ffa9af`，回执 `deployment-report.json`；私有配置仍为 `/opt/ontology-agent-release-private/chart-preview-57d159e.env`。只回退应用时，从上批目录同时恢复 Web/backend 的 `current-data-retention-524f4c3` 镜像即可，数据库不变。业务和评审边界见 [B 收尾验收](./acceptance/b-closeout-2026-10-13.md)。

## 上批发布：最新对象与版本清理（2026-10-12）

公司已发布 `current-data-retention-524f4c3`，Java API/Worker、Web 均为提交 `524f4c349026571b72e69c67c351fd449fad4321`。源归档与已测 JAR SHA-256 在服务器一致，Java/Web 镜像 OCI revision 核对通过；公司 V28→V31 迁移执行三项，当前对象读取与无变化复用同步上线。Web/backend/Cube healthy、EasyV health UP，发布 Worker 启动完成、运行且 RestartCount=0；Cube、两个 Cube Store 和 Valkey 四服务 ID/镜像/启动时间保持。回执 `/opt/ontology-agent-releases/current-data-retention-524f4c3/deployment-report.json`。

先构建镜像，再确认没有活动分析/发布任务，暂停旧 Web/API/发布消费者，在维护窗口完成全量备份：`/opt/ontology-agent-backups/current-data-retention-524f4c3/ontology-agent-ontology_agent_test-20261012121455.dump`（约 43MB、0600，目录 0700，pg_restore 目录检查通过）。随后执行 V29/V30/V31、清理预览，再执行清理。首次退休 3 个未被执行引用的旧集合、15 个产品与 11 个源版本；实际删除 40350 行 facts、10 个原始批次，原始 payload 合计 1575633 字节（约 1.50 MiB）。版本与血缘元数据未删除。原 139 执行快照、90 会话、145 jobs、59 追问，以及全部保留 facts 的行数和内容指纹前后相同，未修改账号或 EasyV 源库。公司没有重复业务问题或重新采集。

按用户选择**继续手动采集**。清理独立启用：发布 Worker 每日 **03:00（Asia/Shanghai）**执行，默认保留最近 30 天、同来源覆盖相同产品范围的最近 5 个版本以及所有仍被引用的数据。私有配置已记录 INGEST_RETENTION_ENABLED=true/days=30/releases=5；启动日志 `ingestion_retention_registered` 与实际容器配置一致，源只读角色要求仍为 true。已验证首批手动 apply 与调度器注册，尚未观察到跨日定时运行；源周期入队仍关闭，不宣称无人值守采集/告警已完成。

发布镜像与清理策略配置以后重建服务时沿用本节版本，原有 Cube 挂载目录保持不变。自动清理的规则、预览、失败与空间回收语义见下方“数据版本保留与清理（V31）”；不用旧镜像回退来恢复已清理 payload，恢复需单独评估平台全备与维护窗口，不自动 restore。

## 前批发布：原型业务语义（2026-10-11，历史记录）

2026-10-12 的“当前对象读最新数据、增量无变化复用”与周期入队、版本清理见下方版本保留说明。发布需先备份并迁移 V29/V30/V31，再同步升级 Java API/Worker 与 Web；按用户选择继续手动采集，单独启用每日清理。当前本地对象验收见 [运行记录 §14.22](./archive/ontology-agent-runtime-log-2026-10-19.md#1422-当前对象与增量无变化复用2026-10-12本地实现)。下面公司版本与回执保留原日期，本批发布回执另行追加。

当前 backend 已追加发布为 `quality-b-explain-ab58198`（提交 `ab58198f3c6a8f6bd3992ca6028220486f02cf1b`），修正候选不足凑数、未读内容作为建议依据、系列/槽位及共同单位比较的解释边界。源归档与已测 JAR 哈希核对、OCI revision、公司 backend/Web/Cube health 均通过；回执 `/opt/ontology-agent-releases/quality-b-explain-ab58198/deployment-report.json` 确认只更换 backend，其他六服务 ID/镜像/启动时间保持。Web 与 release-worker 仍为下述 `quality-b-semantics-d699c66`，Cube 配置也保持下述目录，未重复迁移或采集。业务解释在本地三场景完成复验，101 对象行、326 业务字段与同冻结 SQL 一致；详情默认显示业务名与说明，保留可展开的内部记录信息。该核对不代表完整 B 或实际编辑效果已通过。

用户明确批准后，基于提交 `d699c66224d3f6178d4e50853922946592c002fa` 发布 `quality-b-semantics-d699c66`。Java/Web 同提交源归档构建，已测 JAR 与归档 SHA-256 在服务器一致；两镜像 OCI revision 均为该完整提交。Web 服务器生产构建通过。发布目录 `/opt/ontology-agent-releases/quality-b-semantics-d699c66`，回执 `deployment-report.json`。

- 维护前无 queued/processing 分析或发布任务。先完成镜像构建和平台全量备份，再停止 Web/backend/release-worker；以同版 migrate 校验 28 项并执行 V28，随后正式 `RECONCILE` 发布，再更新 Cube/backend/Web 和 release-worker。Web/backend/Cube healthy，EasyV health UP；发布 Worker running（无 health probe）。Valkey、Cube Store router/worker 三个容器 ID 与启动时间保持。
- 平台备份 `/opt/ontology-agent-backups/quality-b-semantics-d699c66/ontology-agent-ontology_agent_test-20261011231703.dump`（34MB、0600；父目录 0700）。未恢复数据库、未重置账号。V28 checksum `-1303083422` 与本地一致。
- 2026-10-11 23:18:51（北京时间）正式冻结 `ingest-aff69356-fd8e-4798-a863-5c8f7b00da70`，采集运行 `412bdb33-6a43-34d1-b196-9e493dd573d1` completed/reconcile。9 产品全部 published；layout schema3/v3、block schema4/v4、component schema3/v3 血缘引用同一原型源版本。应用 132、原型 124、区域 801、组件 1670、方案 70、节点 4862、生成任务 165、反馈 1148。
- 124 原型全部解析成功、无绑定歧义失败；124 页有标题，85 条主视觉内容；801 区域有页面/区域标题、模块名与说明，605 有交互说明；1670 组件有指标名与含义，1633 有看点、1576 有单位、1600 有聚合口径。空值如实保留，覆盖率不代表业务正确率；行业分类未从标题推断。
- 全部旧冻结版本的九类 facts 行数与内容指纹前后一致（新增列排除后对账），未回填旧语义。API/Web 无源凭据，release-worker 沿用 `ontology_agent_ingest` 且 requireReadonlyRole=true；未写 EasyV 源库，保留既有删除生命周期。Cube 配置挂载已更新到本次发布目录。
- 公司仅验证健康与本次变化的来源/权限/版本链路。正式平台只读快照 `20261011T152000Z-b-semantics` 更新到本地，五集合逐表核对通过，三场景业务解释继续在本地验证；完整 B 门禁仍见运行架构记录 §14。

私有部署环境仍为 `/opt/ontology-agent-release-private/chart-preview-57d159e.env`，源配置仅由采集进程加载 `/opt/ontology-agent-release-private/source-reader.env`。复用正式脚本：

```bash
cd /opt/ontology-agent-releases/quality-b-semantics-d699c66
export EASYV_DEV_ENV_FILE=/opt/ontology-agent-release-private/chart-preview-57d159e.env
export ONTOLOGY_JAVA_IMAGE=ontology-agent-java:quality-b-semantics-d699c66
export ONTOLOGY_WEB_IMAGE=ontology-agent-web:quality-b-semantics-d699c66
# 本次已完成：migrate → ingest RECONCILE → deploy cube backend web → release-worker。
# ingest/release-worker 需在进程内加载既有私有只读源配置；再次采集会新增冻结版本。
scripts/easyv-dev health
```

本次 schema 与采集版本已改变，下面旧批次的镜像回退命令只是历史记录，不能当作本次完整回退方案。部署辅助脚本在服务更新后生成回执时遇服务器 Python 3.6 不支持 `text=True`；改用既有 `universal_newlines=True`，只补生成回执，没有重复迁移、采集或更新服务。

## 前批发布：对象详情（2026-10-11，历史记录）

- Web 与 Java API/分析 Worker 已更新为 `quality-b-detail-e99b432`，Web/backend/Cube healthy；独立 release-worker 保持 `quality-b-review-2ee0d0183a`（running，无 health probe）。本批修正支撑对象详情及关联预览仍直接显示理解 JSON/组件引用的问题，业务内容复用后端呈现，原始字段与冻结引用保留。146 项相关 Java 测试及 package、Web 174 项通过/5 项可选容器跳过、TypeScript 与生产构建通过；6 条本地真实详情经同冻结 SQL 核对，浏览器展开源文一致。只进行公司健康检查，不重复同题。平台库沿用 V27，未迁移或补采；真实约束样例、分类校准、实际屏幕效果与真人评审仍待闭环，见 [质量实施记录](./acceptance/easyv-quality-p0-2026-10-10.md)。
- 本次发布目录 `/opt/ontology-agent-releases/quality-b-detail-e99b432`；源归档与已测 JAR 哈希经服务器核对，Java/Web 镜像 revision 为 `e99b4325a67b70ac0dfaabf379efa142d8f07a12`，Web 在服务器以同一归档构建。`.env.easyv-dev` 仍使用私有 `/opt/ontology-agent-release-private/chart-preview-57d159e.env`；发布显式指定实际 Web/Java 镜像。七服务回执确认只有 Web/backend 更换，其余五个服务容器与启动时间保持，Cube 挂载沿用原发布。旧 `/opt/ontology-agent` 是历史 checkout，不作为当前发布目录。
- Web 远端绑定 `127.0.0.1:3100`，Java 8080；保持 loopback。个人验证从本机 SSH 隧道访问 [工作台](http://127.0.0.1:3100/workspace)：

```bash
ssh -N -o ExitOnForwardFailure=yes -o ServerAliveInterval=30 \
  -L 127.0.0.1:3100:127.0.0.1:3100 easyv-dev
```

本机 3100 隧道已启动；3000 为独立本地开发环境，两者数据库不同，见 [环境说明](./environments.md)。沿用前批业务备份 `/opt/ontology-agent-backups/ontology-agent-ontology_agent_test-20261009173609.dump`（24MB），本批未改变 schema 或业务 facts。最新发布回执 `/opt/ontology-agent-releases/quality-b-detail-e99b432/deployment-report.json`：除 Web/backend 外其他 5 个服务容器 ID 和启动时间不变。公司使用 `dip3_session`，本地使用 `dip3_session_local`，可同时登录。

用户明确授权后，于 2026-10-10 单独重置现有 5 个公司工作台账号口令，全部正常登录通过，角色/主体绑定不变。旧哈希私有备份 `/opt/ontology-agent-release-private/dev-account-password-backup-20261010.json`（0600）；5 条审计的关联 ID `a8e7cf6a-af11-495e-a5df-2eb4cb4890f2`。前批业务备份早于本次重置，不能用于判断当前口令。没有改产品密码规则、种子、源库或连接凭据；口令不入仓库。

本批对象读取响应增加业务呈现附件，公开回答契约与 Cube schema 保持。先发布 Web，再更新 backend：

```bash
cd /opt/ontology-agent-releases/quality-b-detail-e99b432
EASYV_DEV_ENV_FILE=/opt/ontology-agent-release-private/chart-preview-57d159e.env ONTOLOGY_JAVA_IMAGE=ontology-agent-java:quality-b-understanding-2de1c60 ONTOLOGY_WEB_IMAGE=ontology-agent-web:quality-b-detail-e99b432 scripts/easyv-dev deploy web
EASYV_DEV_ENV_FILE=/opt/ontology-agent-release-private/chart-preview-57d159e.env ONTOLOGY_JAVA_IMAGE=ontology-agent-java:quality-b-detail-e99b432 ONTOLOGY_WEB_IMAGE=ontology-agent-web:quality-b-detail-e99b432 scripts/easyv-dev deploy backend
```

回退先还原 backend，再还原 Web，无需恢复数据库：

```bash
EASYV_DEV_ENV_FILE=/opt/ontology-agent-release-private/chart-preview-57d159e.env ONTOLOGY_JAVA_IMAGE=ontology-agent-java:quality-b-understanding-2de1c60 ONTOLOGY_WEB_IMAGE=ontology-agent-web:quality-b-detail-e99b432 scripts/easyv-dev deploy backend
EASYV_DEV_ENV_FILE=/opt/ontology-agent-release-private/chart-preview-57d159e.env ONTOLOGY_JAVA_IMAGE=ontology-agent-java:quality-b-understanding-2de1c60 ONTOLOGY_WEB_IMAGE=ontology-agent-web:quality-b-review-8b0725d724 scripts/easyv-dev deploy web
```

独立采集容器本批未更新；若单独重建，必须沿用私有源配置与其实际 `quality-b-review-2ee0d0183a` 镜像，不由本次 backend 发布顺带变更采集进程。API/Web 不携带源账号。以下保留此前 B7 批次验收记录：

公司 `acceptance-scoped` 已完成 **453 个组件、23 页**浏览器遍历；正常 API 全量 ID/顺序与同冻结集快照 SQL 一致，line 筛选/网格行降序 **94 条**对账、末页排序回第一页、选中对象追问和 390px 无横向溢出通过。验收会话 [31a995bd…](http://127.0.0.1:3100/workspace/analysis/31a995bd-3624-4a41-8c7e-41a5684246a2)。普通业务账号的历史 4 个同范围入口去重为 1 个，另一轮筛选入口保留，保存结论不变。全部图形覆盖、跨领域复用、适配规则业务校准和历史原始生成输入认证仍未关闭；新发现的结论字段误标及小屏退出入口留下一批修正。

## 运行边界

| 进程 | 长期运行 | 可访问 EasyV 源库 | 职责 |
|---|---:|---:|---|
| `web` | 是 | 否 | 页面和 Java BFF 透明代理 |
| `backend` | 是 | 否 | EasyV/Property 问数、LLM、API、Worker、Graph Sync；只读 canonical facts |
| 共享 Redis | 宿主机提供 | 否 | Java 分析 Worker 的发布订阅唤醒；任务记录仍在 PostgreSQL |
| `cube` / `cubestore-router` | 是 | 否 | Cube 提供语义指标查询，只读 `facts.*`；CubeStore 以单节点处理缓存与查询 |
| `neo4j` | `property` profile | 否 | Property 关系投影，可从冻结 Dataset Version Set 重建 |
| `migrate` | 否 | 否 | Flyway 独立迁移共享平台库，成功后退出 |
| `ingest` | 否 | 是，只读 | EasyV 全量/增量抽取、物化、冻结 Dataset Version Set，成功后退出 |
| `property-ingest` | 否 | 否 | 从平台 `erp_staging` 物化 Property canonical products，成功后退出 |

EasyV 源凭据不得进入 `.env.easyv-dev` 或长期运行的 backend。Property ingestion 使用平台
DataSource，不引入外部 ERP 账号；外部 ERP 到 `erp_staging` 的 source contract 仍未纳入
本部署。`easyv` health group 为 `readinessState,db,redis,llmProvider,cube`，依赖失败时
诚实报告，不配置假成功。Cube 是 EasyV 问数的运行时依赖：backend `depends_on` 等待
`cube` healthy，`backend` 缺失 `CUBE_API_URL` 或 Cube 未就绪时 health 直接 DOWN。

## Cube 与 facts 只读账号

EasyV 问数经 Java 语义层编译为 Cube 查询，Cube 以平台库中独立的只读角色直连 `facts`
schema。应用账号（`JAVA_DATABASE_USERNAME`）没有 CREATEROLE/超级用户权限，角色须由
发布流程以 DBA 权限创建，不需要产品用户维护数据库账号：

```bash
# 发布进程从私有凭据注入 FACTS_READER_DBA_USERNAME / FACTS_READER_DBA_PASSWORD。
# 发布主机需有 psql 15+；Cube 账号和口令读取已有 .env.easyv-dev。
scripts/easyv-dev facts-reader-seed
# 也可在注入上述 DBA 变量后执行 migrate，自动先跑账号种子再迁移。
scripts/easyv-dev migrate
```

种子仅在角色缺失时创建，重复执行不修改既有口令，不将 DBA 凭据写入应用配置或镜像。
初始登录管理员继续使用 `admin-seed`，已有账号升级时不重置密码。`acceptance-*` 是验收账号，
不属于安装种子，也不要求产品用户日常维护。

之后每次 `scripts/easyv-dev migrate`（compose `migrate` 服务）在 Flyway 成功后自动
对 `FACTS_READER_ROLE`（即 `CUBE_DATABASE_USERNAME`）幂等执行 facts 授权；角色缺失、
名字非法或带有 SUPERUSER/CREATEDB/CREATEROLE 时 migrate 直接失败。Cube 的库地址由
脚本从 `JAVA_DATABASE_URL` 派生注入（`CUBE_DB_HOST/PORT/NAME`），无需另行配置。

`CUBEJS_DEFAULT_TIMEZONE` 固定 `Asia/Shanghai`，与 EasyV 语义层业务时区一致。
Cube queryRewrite 拒绝会以 Cube HTTP 500 返回；Java 适配器将 `SEMANTIC_*` 错误码
fail loud 映射（保持现状，不做 Cube UserError 包装），健康与日志均可定位。

## 一次构建

`easyv-dev` 无需访问 Docker Hub 的 Maven/Temurin 镜像。先在宿主机用 Java 21 构建 JAR，
再用可访问的 CentOS Stream 9 运行时镜像安装 OpenJDK 21：

```bash
mvn -f backend-java/pom.xml -DskipTests package
docker build -f Dockerfile.java.runtime \
  -t ontology-agent-java:easyv-dev backend-java/target

docker build -f Dockerfile.web.runtime \
  -t ontology-agent-web:easyv-dev .
```

也可以统一使用 `scripts/easyv-dev build`；`release` 会依次构建、部署并等待健康检查。

`Dockerfile.java.runtime` 只接收已构建 JAR，不承担 Maven 构建；这样代码构建失败与运行时
镜像构建失败可以分别诊断。两个基础镜像均固定 digest，升级时显式评审并更新。统一脚本还会
用 Git revision（工作树有改动时带 `-dirty`）给镜像增加 tag 和 OCI label，避免把未提交构建误认成
某个干净 commit；正式发布可显式设置 `RELEASE_REVISION`。

## 启动和健康检查

```bash
cp .env.easyv-dev.example .env.easyv-dev
# 填写共享平台库、项目专用 Redis ACL 账号、LLM 和 Session 配置。

docker compose -f compose.easyv-dev.yaml --env-file .env.easyv-dev config --quiet
docker compose -f compose.easyv-dev.yaml --env-file .env.easyv-dev up -d
docker compose -f compose.easyv-dev.yaml --env-file .env.easyv-dev ps

curl --fail --silent http://127.0.0.1:8080/actuator/health/easyv
curl --fail --silent http://127.0.0.1:3000/
```

服务器若只安装了独立 `docker-compose` 二进制，使用 `scripts/easyv-dev deploy` 即可；脚本会自动
选择 `docker compose` 或 `docker-compose`，避免操作人员记两套命令。

`backend` 等待 `migrate` 成功和 Cube 健康，通过 `REDIS_URL` 连接共享 Redis。Redis ACL 的频道权限
应匹配 `${REDIS_KEY_PREFIX}:job:wakeup`。`web` 等待 `backend` 健康。Flyway
应用成功后仍保留 `flyway_schema_history` 版本、checksum 和执行时间；新增字段或表继续新增
`V<n>__description.sql`，禁止修改已成功的历史脚本。

UI 默认只绑定 `127.0.0.1`。需要供内网演示时，把 `EASYV_DEMO_BIND_ADDRESS` 设置为经过
防火墙确认的服务器内网地址；不要为了演示直接绑定公网接口。

## 初次全量与后续增量

源凭据只注入采集进程，不进入 `.env.easyv-dev` 或 backend：

```bash
export EASYV_POSTGRES_JDBC_URL='jdbc:postgresql://source-host:5432/easyv'
export EASYV_POSTGRES_USERNAME='dedicated_read_only_role'
export EASYV_POSTGRES_PASSWORD='replace-at-runtime'
export EASYV_POSTGRES_SCHEMA='easyv_saas'
export EASYV_POSTGRES_REQUIRE_READ_ONLY_ROLE='true'

INGEST_MODE=FULL docker compose -f compose.easyv-dev.yaml \
  --env-file .env.easyv-dev --profile ops run --rm ingest

INGEST_MODE=INCREMENTAL docker compose -f compose.easyv-dev.yaml \
  --env-file .env.easyv-dev --profile ops run --rm ingest

unset EASYV_POSTGRES_JDBC_URL EASYV_POSTGRES_USERNAME EASYV_POSTGRES_PASSWORD \
  EASYV_POSTGRES_SCHEMA EASYV_POSTGRES_REQUIRE_READ_ONLY_ROLE
```

等价的统一入口是 `scripts/easyv-dev ingest FULL` 和
`scripts/easyv-dev ingest INCREMENTAL`；缺少源 JDBC、用户名或密码时脚本会直接失败。

首次发布使用 `FULL`。V21 升级的首次接入也必须使用 `FULL`（顺序见下节）。日常运行使用 `INCREMENTAL`：有 cursor 的数据集抽取变更，没有新增行时
仍会基于已发布 head 物化完整 canonical 版本；当前无增量 cursor 的输入沿用已发布版本，不会
把事实表清空。每次成功发布都会产生新的 frozen Dataset Version Set，分析任务绑定该 set，
不会在执行中查询“最新版本”。

`ai_screen_app.is_delete='1'` 会作为 Application tombstone 写入
`facts.easyv_ai_application.is_deleted=true` 并随 product version 保留；EasyV 问数只统计
`not is_deleted` 的 active Application cohort。不得为了演示清空 tombstone。

## V21 原型结构扩展的部署顺序

`scripts/easyv-dev ingest FULL|INCREMENTAL|RECONCILE` 的显式参数优先于部署环境文件中的 `INGEST_MODE` 默认值。2026-09-30 修复了加载 `.env` 后覆盖 FULL 的问题，并以实际执行脚本的测试覆盖三种模式；升级时核对日志/源任务中的真实 mode，不能只依据输入命令。

2026-09-30 已部署到 easyv-dev，平台库已升至 V21。新的 ingest 命令发布 8 个产品：原 5 产品加 `easyv-prototype-layout`、`easyv-prototype-block`、`easyv-prototype-component`。三者共用 `easyv-prototype-task`，源列契约由 v1 升为 v2，首次升级不能直接做 INCREMENTAL。旧冻结集中的 facts 保留；含 v1 源版本的链不能按当前 v2 契约重新物化，须重新 FULL。

确认发布后按以下顺序执行，使用本次代码构建的 Java 镜像与配套生成的 Cube 配置：

1. `scripts/easyv-dev backup`，记录备份、当前镜像和冻结集；停止 `release-worker`，避免旧 Worker 在 schema 升级后接到新任务。
2. 准备新镜像与配置，执行 `scripts/easyv-dev migrate` 到 V21。migrate 完成后既有 facts-reader 种子流程为 Cube 账号授予新 facts 表 SELECT 权限。
3. 执行 `scripts/easyv-dev ingest FULL`，确认 8 个产品出现在同一 frozen Dataset Version Set。三个新增产品共用同一个 v2 原型源版本；不能只看任务 completed，应核对布局解析状态、区域/组件计数、产品血缘及源统计。
4. 更新 Cube、backend/web 至本次镜像和配置，再启动新版 `release-worker`。确认 health 后用真实账号查询版式/区域/图表族分布与 L1–L4 签名；确认父应用授权与 `is_deleted` 范围，并核对本次 frozen set。
5. 执行 `scripts/easyv-dev ingest INCREMENTAL` 并对账；源更新不能污染旧版本，删除通过 RECONCILE 清除当前集合，历史冻结结果仍可回看。最后执行浏览器与原 A 能力评测门禁。

本地真实源门禁使用部署机当前只读源配置：120 个原型全部解析成功，777 个区域、1617 个图表组件，与独立源 JSON 展开 SQL 对账一致。FULL、INCREMENTAL、RECONCILE 的 8 产品行数与内容哈希一致；源记录计数及既有状态分布在验证前后不变。该验证不写部署平台库，也不代表部署后的 Cube/浏览器验收通过。

结构事实发布证据：备份 `/opt/ontology-agent-backups/ontology-agent-ontology_agent_test-20260930142026.dump`；发布目录 `/opt/ontology-agent-releases/f8f555a`，backend/release-worker 镜像 `ontology-agent-java:f8f555a`。当时前端源码无改动，新 Web 镜像依赖拉取超时，保留过已验证的 `ontology-agent-web:account-passwords-20260929`；未绕过依赖供应链校验。后续工作台渲染修复已更新 Web，见下方记录。迁移、部署和接入日志位于 `/opt/ontology-agent-release-private/`，不将配置凭据提交仓库。

部署平台库 FULL 集合为 `ingest-947f5eb3-8ece-404e-8144-ba912d9ce1f5`，INCREMENTAL 集合为 `ingest-c1678964-0ed2-475b-b1d1-6ef377b3d021`；8 产品全部 published，行数/内容哈希逐项一致。原型源 FULL v2 为 `b85290a5-121b-38fe-b89e-61b5ff6f3ff8`，零变更增量 v2 正确引用该父版本。布局 120/区域 777/组件 1617，与源独立查询一致。L1–L4 签名组数为 39/118/118/120。

真实提问“统计所有可访问原型的布局类型分布，并给出原型数、区域总数和图表组件总数。”已完成模型、Cube、答案和图表落库。管理员示例会话为 `d56abd13-bd66-4c7b-a018-14d4eee68892`，执行为 `193e6d98-e846-3adb-bf0e-9ce96460d8d3`。父应用 active 范围返回 119 原型、770 区域、1601 组件，5 类布局逐行与独立 SQL 一致；1 个已删除父应用对应的原型被排除。Web 本机端口为 3100，当前维护机 SSH 转发为 `http://127.0.0.1:33100`，该链接只在维护机可用，不是对外公网入口。浏览器登录页已检查；完整登录后交互、非管理员真实账号负向权限与原 A 模型评测仍待验收。

2026-09-30 工作台渲染修复：Web 已更新为 `ontology-agent-web:8ff43fd`（Linux amd64），配套发布目录 `/opt/ontology-agent-releases/8ff43fd`，仅重建 Web 容器，backend/release-worker 仍为 `f8f555a`。维护机转发已补为 `http://127.0.0.1:3100`。首页输入框移除 `px-0` 与无边框覆盖，复用 Field 控件样式；首页 loading 与当前输入/历史布局对齐并使用静态骨架，分析详情增加独立加载边界，发送与待执行占位共用消息组件。

验证：Web 88 通过、5 个可选容器测试跳过，tsc、相关文件 ESLint、宿主与 Linux 镜像生产构建通过。使用当前 EasyV 用户 3 的真实浏览器会话检查：输入框内边距为 `10px 14px`、边框 1px；首页加载占位的 computed animation-name 全为 none；详情导航显示“正在加载分析记录”后恢复实际多轮结果，浏览器无 error 日志。未改数据契约和模型执行逻辑；本次没有完成原 A 全量模型评测。

2026-09-30 首个执行进度前的空白气泡修复：Web 已更新为 `ontology-agent-web:ec5a84f`，发布目录 `/opt/ontology-agent-releases/ec5a84f`，Web/backend health 均为 healthy。根因是 queued/running 尚无回答或步骤时，消息外框仍渲染，而内部组件全部返回空；现改为不带回答外框的 Spinner 与等待说明，真实步骤/回答到达后使用原内容区。仅有 supporting blocks 时也不再输出空的主结果容器。未调整执行契约或增加虚假进度。

验证：实际 React 组件渲染测试先复现空框，再覆盖 queued、running、流式回答、步骤、工具、完成、失败和断连；Web 门禁 89 通过、5 个可选容器测试跳过，tsc、相关 ESLint、宿主与 Linux amd64 镜像构建通过。真实账号独立会话 `c8434193-d8f1-425b-ac59-004f8c5cdcc4` 首轮返回授权范围的 5 个原型、30 个区域、63 个组件，以及表格、图表与真实步骤；后续均值问题因目录缺少均值指标明确失败，错误保持可见，不将它计为分析成功。首个事件前状态太短，未捕获实时截图，使用生产组件与生产 CSS 的独立预览检查等待状态。浏览器无 error，存在 Recharts 初始容器尺寸 warning，已记录，未在本次扩大修复范围。

UI 审查范围限于分析对话状态和基础控件：项目已通过 `components.json` 接入 shadcn/ui，但 `src/components/ui` 与 `src/app/_components/workbench` 存在并行 Button/Field 实现。后续优先收敛基础控件与间距，再统一提交、等待、执行、完成、失败和断连的反馈，最后逐页替换；本次未实施整个前端重构。发送后底部输入框附近的可见空间和图表初始化尺寸需在后续对话布局审查中验证。

2026-10-03 状态核对：本地已有 `85b12ce`（shadcn/ui + AI Elements 基座）和 `e9c770c`（三栏工作台与分析会话迁移）。本次 Web 门禁 101 通过、5 个可选容器测试跳过，tsc/生产构建通过，lint 0 错误、9 条 warning。首次拉取遇到 GitHub DNS 故障，后续 `git pull --ff-only` 成功，当前 `main` 为 `e9c770c`。easyv-dev SSH 和内网数据库仍不可达，未核实或发布新版 UI；用户要求先使用本地库，已通过正式迁移初始化独立 `ontology_agent_local` 至 V21，Web 使用本地端口 3000。此库不含内网历史会话和 EasyV 业务 facts；上面的部署镜像与浏览器证据均保留其历史日期。当前验收及下一业务目标见 [Ontology Agent Runtime §12](./archive/ontology-agent-runtime-log-2026-10-19.md#12-进度核对与交付记录起始于-2026-10-03)。

2026-10-04 本地未就绪状态复验：初次执行缺少已发布本体或数据集时，Java 表单入口以 303 返回分析对话，Web 显示“分析暂未就绪”、保留原问题、停止自动提交；管理员可进入模型管理或数据接入，其他用户收到联系管理员的说明。错误码和 traceId 默认收起，点击“重新检查”仍使用正式执行入口。真实本地会话 `323fdbc5-081b-4ffc-a01d-4b8c959c43f6` 已验证自动提交、重新检查和展开诊断，均留在工作台；复验 traceId 为 `a466f19e-7b60-4070-bd7c-331dd9e69981`。相关 Java 控制器测试 10 通过、Web 对话测试 7 通过。本地仍没有已发布本体与 EasyV 业务 facts，未宣称分析成功或远端发布。

## B1 结构树升级（V22，本地已验证，远端未发布）

2026-10-03 增加 V22：版式 facts 新增 `layout_structure` JSONB，保存白名单几何属性与有序 XML 容器树；版式产品转换定义升为 `easyv-prototype-layout-v2`、schema 2。区域/组件产品、源数据集 v2 和八产品清单不变，Cube 聚合模型无需为此新增统计成员。

发布前按本体运行时文档 §12.3 完成当前 B1 交付门禁。升级时先备份并停止旧 release-worker，再以新代码执行独立 migrate，使用保留的源 v2 数据物化新的版式产品并发布完整冻结集（或按原发布脚本执行 FULL），最后启用新 Worker 并验证本轮对象读取。原 V21 已发布 facts 不回填、不更新；缺树的旧冻结集在后续对象呈现中须明确标注结构覆盖尚未接入。发布仍需真实账号范围、统计回归与源结构对账；本地空库迁移与 Testcontainers 通过不等于真实数据或远端发布完成。

## Property 物化与图投影

Property 不读取外部 ERP。确认平台库已有受控 `erp_staging` 后：

```bash
scripts/easyv-dev property-ingest FULL
scripts/easyv-dev graph-bootstrap
scripts/easyv-dev smoke
```

`property-ingest` 发布六个 Property canonical products 并冻结 Dataset Version Set。
`graph-bootstrap` 从最新冻结集合重建 Neo4j；传入 `datasetVersionSetId` 时只重建该集合。
`smoke` / `cross-domain-smoke` 检查 EasyV health、Cube `readyz`、Neo4j health 和 Graph
bootstrap 状态，不触发新的 ingestion 或 bootstrap。没有完成 `graph-bootstrap` 时 smoke 失败。

失败时先看一次性容器日志，再按同一 `correlation_id` 查询：

- `ingestion.source_ingestion_runs`
- `ingestion.source_dataset_versions` / `source_dataset_batches`
- `ingestion.product_materialization_runs`
- `ingestion.data_product_versions` / `data_product_version_lineage`
- `ingestion.dataset_version_sets` / `dataset_version_set_items`

## 领域切换语义

领域选择有两层：

- 同一 backend 中已经启用的 Capability，由每个会话的问题在运行时路由，属于热选择；
- Domain Pack 的 Bean、数据映射和外部依赖在进程启动时装配。启用/停用 EasyV 使用
  `EASYV_DOMAIN_ENABLED` 后重启 backend，属于冷激活。

当前并不是从目录动态加载任意 Java 插件。新增行业仍需实现并发布一个 Domain Pack，但不应
修改通用 ingestion 编排；领域只注册 source/dataset/product 定义、canonical transform、Ontology
语义和 Capability。源数据更新通过独立 ingestion release 热发布，已运行的分析继续使用自己绑定的
Dataset Version Set，新分析才选择新发布版本。


## B1.4 指标槽位绑定（V23，本地已验证，评估功能待完成）

V23 为区域 facts 增加指标槽位绑定及可用状态；区域产品升级为 `easyv-prototype-block-v2` / schema 2，源数据集继续使用 V21 引入的 v2，其他产品和八产品清单不变。旧冻结区域的绑定保持 null，新转换仅从明确对齐的 components / boundMetricIds 保存 ID 和类型，错误绑定不会补造指标或隐藏原结构。当前 UI、Agent 评估函数与评分/方案库接入仍按运行时文档 B1.4 推进，这次升级不代表候选比较已可用。

部署时先备份平台库并停止旧 Worker，执行独立 migrate，再启用带区域 v2 转换器的新 API/Worker；如需在新分析中使用指标绑定，按正式发布链路将保留的原型源 v2 重新物化到新区域版本，并发布完整冻结集。旧冻结集不回填；缺失或不完整绑定应明确显示不可核验。2026-10-04 仅本地 `ontology_agent_local` 已完成备份、V22 → V23 和 Java 重启，区域 facts 为 0；Java 全量 572 通过，Web 116 通过、5 可选容器测试跳过，远端未发布。

## B1.4 评分观测（V24，本地已验证，生成时输入未核验）

V24 在既有流水线 facts 增加评分投影、状态与错误码，流水线源与产品都升至 schema 2，转换器为 `easyv-pipeline-node-v2`。完整 output 仅保留在受治理 staging，facts 投影受审查的 ID、类型、数值和槽位；八产品清单与 Cube 模型不变。源端编辑会覆盖 regenContextSnapshot，因此可解析快照也必须标为 `available_unverified`，不能描述为已认证的生成时评分或百分比；本次尚无 UI/Agent 评分消费。

部署顺序：备份平台库并停止旧 Worker → 独立 migrate → 启动带流水线 v2 转换器的新 API/Worker → 以 FULL 或 RECONCILE 接入流水线 source v2 → 物化新流水线产品并发布完整八产品冻结集。旧 source v1 没有保留 output，不能直接用新转换器重跑；现有 schema 校验会拒绝。旧冻结 facts 不回填，旧版本 schema 不改写；缺失或坏快照保留原因，不能补造评分或原始输入。真实源发布需要私有采集环境恢复，不用本地 fixture 代替。

2026-10-04 本地 `ontology_agent_local` 已备份、完成 V23 → V24 并重启 Java，health=UP，Web 3000 保持运行；流水线 facts 为 0。Java 全量 581 通过、package 通过，Web 116 通过、5 个可选容器测试跳过。easyv-dev 未发布；完整 B1.4 的原始输入核验、方案库、领域评估与候选比较继续按运行时文档推进。

## B1.4 方案库（V25，新增一个评估输入产品）

V25 接入 `ai_block_data` 与 `ai_block_internal_data`，共用既有 EasyV 只读连接；源契约按实际 DDL 使用 int4 / varchar JSON 文本。两个源均无更新时间，采用 RECONCILE，不通过 ID 增量漏掉配置修改。单个 `easyv-scheme-library` 产品同时绑定两个源版本，保存审核后的有序槽位及约束；装配使用 `easyv-scheme-library-v1`。旧八个产品与 Cube 统计模型不变，生产 ingest 清单增为九产品。

升级顺序：备份并停止旧 Worker → 独立 migrate → 更新 API/Worker/采集镜像 → 确认私有采集账号可读 `easyv_saas.ai_block_data` / `easyv_saas.ai_block_internal_data` → FULL 或 RECONCILE 发布九产品完整冻结集。管理员发布任务的产品目录由平台注册驱动。旧冻结集不补入最新方案，方案库版本表示接入时配置，不能冒充历史生成时配置；缺失或坏约束保留错误，不补默认位置或无限制类目。当前尚未接入领域评估、候选比较 UI 和 Agent 工具，不能把此迁移描述为整个 B1.4 上线。

2026-10-04 本地 `ontology_agent_local` 已备份并升至 V25，Java 重启后 health=UP，Web 3000 保持运行；方案 facts 为 0。Java 全量 590 通过、package 通过，Web 116 通过、5 个可选容器测试跳过。新增的实际 JDBC 类型/正式发布链路验证只在 Testcontainers 运行；远端源读取、私有账号权限和 easyv-dev 发布尚未验证。

## Web 发布任务与管理员初始化（V11–V14）

Web/API 只写入发布任务队列，不执行源库读取。独立 `release-worker` 使用 `ingest-queue`
profile 轮询队列，持有 EasyV 只读源凭据，同时可以执行平台 staging 的 Property 发布。
它不启动 HTTP、分析 Worker 或图同步。必须使用直连 PostgreSQL 或 session pooling，
不能经过 transaction pooling，因为队列互斥使用会话级 advisory lock。

迁移后，通过进程环境注入 `ADMIN_SEED_USERNAME` 与至少 16 位随机 `ADMIN_SEED_PASSWORD`，
执行 `scripts/easyv-dev admin-seed`。种子只在账号不存在时插入 PBKDF2-SHA256 哈希；重复执行不重置密码。
完成后移除该进程环境变量，凭据交由部署方管理。登录页“平台管理员登录”会建立正式签名会话，
连续五次密码错误锁定五分钟。该身份不包含 Property 项目范围或 EasyV 用户身份。
默认禁用手填权限的开发登录；不得为验收开启任意身份登录。

通过原有只读源环境变量执行 `scripts/easyv-dev release-worker` 启动队列执行器。
源凭据留在这个独立采集容器的运行环境，只有宿主机运维人员可读取；backend 与 web 均不持有它们。
升级时也必须用同一份私有采集配置重新创建 release-worker，不能只更新 API。

全量、增量与全量对账均为显式发布操作。RECONCILE 忽略历史游标并建立新版本根，
删除的数据不再出现在新版本；旧冻结版本保持原样。

### 定时发布（V29，本地验证，公司未启用）

`release-worker` 进程可按配置把增量/对账发布以 `system` 身份入队，仍由同一队列串行执行；不新增执行通道，不读取源库。**默认关闭**：只有同时设置 `dip3.ingestion.release-worker.enabled=true`（`ingest-queue` profile 已设置）与 `dip3.ingestion.release-worker.schedule.enabled=true` 才会注册；API/Web 进程不得开启。启用前必须先在公司执行 V29（`release_tasks` 新增 `trigger_type`，`session_id` 允许为空），再更新 backend 与 release-worker；未迁移直接启用会在入队时失败。V29 迁移幂等，回退镜像不需要恢复数据库（旧代码忽略新列，但旧 Worker 会把定时任务按手动触发记录）。

示例（仅供启用时参考，**当前未写入 compose，也没有在公司启用**；命令行参数形式，每行是 `compose.easyv-dev.yaml` 中 `release-worker.command` 的一个独立元素，含空格的 cron 不要拆开）：

```text
--dip3.ingestion.release-worker.schedule.enabled=true
--dip3.ingestion.release-worker.schedule.items[0].name=easyv-daily-reconcile
--dip3.ingestion.release-worker.schedule.items[0].source-key=easyv
--dip3.ingestion.release-worker.schedule.items[0].product-keys=easyv-ai-application,easyv-prototype-task,easyv-prototype-layout,easyv-prototype-block,easyv-prototype-component,easyv-scheme-library,easyv-pipeline-node,easyv-forge-task,easyv-generation-feedback
--dip3.ingestion.release-worker.schedule.items[0].mode=reconcile
--dip3.ingestion.release-worker.schedule.items[0].cron=0 0 2 * * *
--dip3.ingestion.release-worker.schedule.items[0].zone=Asia/Shanghai
```

行为边界：

- 仅允许 `incremental` / `reconcile`；`cron`、`zone` 必须显式给出，配置非法（cron、时区、模式、键格式、重名、启用但无条目）使进程启动失败，不会静默不运行。cron 以接下来两次触发的间隔校验，不得小于 1 分钟。
- 每个触发时刻对应固定任务 id（计划名 + 触发时刻），多副本与重启不会重复入队。进程重启或短暂停机后，只补入 `catch-up`（默认 6 小时）窗口内**最近一次**触发；超出窗口的触发不会补跑，也没有"漏跑告警"，需要靠管理页任务列表发现。
- 同一数据源、产品集合与模式已有 pending/running 任务时，本次触发跳过，不堆积；跳过写 WARN 日志 `ingestion_release_schedule_skipped` 和审计事件 `ingestion.release.scheduled_skipped`（`system`/`platform`，载荷含 `blockedBy`）。
- 目录漂移等确定性错误（`BackendException`）每个触发时刻只记录一次 ERROR（`ingestion_release_schedule_rejected`）；数据库等瞬时错误在窗口内于下个 tick（30 秒）重试。不自动重试失败的发布；失败任务沿用管理页"已修复，重新执行"（产生带 `retryOf` 的手动任务）。
- 管理页任务行标注"定时"，提交人显示为"触发：系统定时"。API 契约新增 `triggerType`（`manual` | `scheduled`）。

**容量与持续运行仍是启用前提。** V30 已在本地实现产品内容 hash、行数、schema 和转换规则一致时复用原产品；INCREMENTAL 的最新完整清单也一致时不新建冻结集合。仍执行源采集、重建与转换校验，记录本次检查及复用结果；变化产品仍整份写入，FULL/RECONCILE 仍完整发布，原始采集批次和旧版本没有清理机制。此前约 6MB/整份版本及每小时约 50GB/年的估算不能作为改动后实际增长率，需按真实变化率、源批次与索引测量。本地没有源原始批次，尚未在真实源/运行中周期 Worker 验证；公司已迁移至 V31 并启用清理，采集仍手动。每日对账与每小时增量都保持关闭，先完成运行验证、容量核对及告警，不因去重测试通过就宣布无人值守可用。

平台管理员在“数据接入 → 组织授权”维护共享源查看授权。组织只能读取被授权源的目录、
任务与完整冻结版本；混合包含未授权源的版本整体不可见。记录窗口是平台最近 50 条任务、
20 个版本中的可见记录。授权不改变业务分析范围，也不代表源数据按组织物理隔离。
发布、重跑及授权变更始终要求 PLATFORM_ADMIN，授权修改记入平台审计。

## 备份与恢复

### 数据版本保留与清理（V31）

正式入口是 Java 的 `ingestion-retention`，只连接平台库，不连接 EasyV 源库。预览默认不写入：

```bash
scripts/easyv-dev retention preview
scripts/easyv-dev backup /opt/ontology-agent-backups/<本批目录>
scripts/easyv-dev retention apply
```

默认保留最近 30 天，以及同来源、覆盖相同产品范围的最近 5 个完整发布；新产品加入后的完整集合可覆盖旧的产品子集，不让停止使用的旧组合无限保留。来源不同的混合集合不代替原来源集合。最新单个产品也保留。分析快照、任务、追问、图同步引用的集合不清理；当前采集游标、未完成产品运行的源输入、保留事实的实际源引用以及增量祖先链都保留。

其余已发布旧集合与产品/源版本设为 revoked，并删除对应 facts 和原始 row-pack 批次；版本 ID、hash、行数、运行记录与血缘保持不变。已撤销的版本不能再用于新执行或完整重算，实际保留/清理清单写入 `ingestion.retention.completed` 审计。历史执行和追问仍被引用，所以其数据继续保留；这项策略不构成全库容量的硬上限。失败批次及薄元数据不在本批清理范围内。

预览包含待撤销集合/产品/源版本、各事实表行数、批次数与 payload 字节数；apply 在一个事务内重新核对依赖、撤销、删除和写审计，失败全部回滚。维护事务与发布/执行绑定写入互斥，5 秒内拿不到锁就明确失败；没有停用触发器、关闭外键、删除会话或使用 session_replication_role。数据库只允许已退休版本删除 payload，活跃数据仍不可改；新执行绑定必须是 frozen 集合，防止绑定与清理并发时指向已清理数据。

每日自动清理仅在发布 Worker 中启用，03:00（Asia/Shanghai）运行。私有部署配置可设置：

```text
INGEST_RETENTION_ENABLED=true
INGEST_RETENTION_DAYS=30
INGEST_RETENTION_RELEASES=5
```

默认关闭；API/Web 不启动清理调度器。先迁移 V31、检查预览和备份，再重建发布 Worker 启用。采集周期开关与清理独立，用户本批选择继续手动采集。清理失败写 ERROR，沿日志/审计诊断，不自动缩短保留期限；自动备份/告警通知不由这项清理能力提供。DELETE 释放的空间由 PostgreSQL VACUUM 回收复用，不保证数据库文件马上缩小；不在此入口执行阻塞式 VACUUM FULL。

平台库是唯一的权威状态（会话、冻结版本、事实、身份、审计）；EasyV 源库为只读外部依赖，不纳入备份。

```bash
# 备份：pg_dump 自定义格式，覆盖 platform/facts/ingestion/identity/public
scripts/easyv-dev backup [输出目录]        # 默认 ./backups，文件 ontology-agent-<db>-<时间戳>.dump

# 恢复：需先确认，自动停 backend/web，pg_restore --clean 回写后重启并等健康
scripts/easyv-dev restore backups/ontology-agent-<db>-<时间戳>.dump
```

平台库地址从 `JAVA_DATABASE_URL` 解析（与 backend 同源），备份/恢复与 Cube 连接参数
（`CUBE_DB_HOST/PORT/NAME`）都由 `scripts/easyv-dev` 统一派生，不存在第二份可能漂移的地址配置。

注意：`JAVA_DATABASE_USERNAME` 应用账号通常无 `CREATEDB`——恢复到**全新库**需 DBA 先建库；
同库回写可直接执行（`--clean --if-exists`）。恢复属破坏性操作，脚本要求输入库名二次确认。
建议每日备份并保留 7 份归档；升级发布前强制备份一次。

## 凭据交接清单

| 凭据 | 存放位置 | 使用方 | 轮换方式 |
|---|---|---|---|
| 平台库账号 `JAVA_DATABASE_*` | `.env.easyv-dev`（部署机） | backend/migrate/backup | 改库密码后同步 env 并重启 |
| Cube facts 只读账号 `CUBE_DATABASE_*` | `.env.easyv-dev` | cube / migrate（授权校验） | DBA 建角色后写入；改密后同步 env 并重建 cube |
| EasyV 源只读账号 `EASYV_POSTGRES_*` | `source-reader.env`（私有，不进仓库） | ingest / release-worker | 源侧改密后更新私有 env |
| `SESSION_SECRET` | `.env.easyv-dev` | backend 签名会话 Cookie | 更换后全量会话失效需重登 |
| `GRAPH_SYNC_OPS_SECRET` | `.env.easyv-dev` | graph-sync 运维端点 | 更换后同步调用方 |
| 平台管理员初始密码 | `ADMIN_SEED_PASSWORD` 一次性注入 | admin-seed | 种子只在账号不存在时写入；改密见下方“密码轮换” |
| LLM API Key（`LLM_*`） | `.env.easyv-dev` | backend | 供应商控制台轮换后更新 env |

原则：源凭据只存在于采集进程环境（宿主机私有文件），不进入 `.env.easyv-dev`、不进仓库、不进镜像；
`.env.easyv-dev` 文件权限 `600`，仅部署账号可读；任何凭据不得以明文进入提交物或文档。

### 密码轮换

管理员登录后进入 **账号管理**（`/admin/accounts`），选择账号，输入并确认新密码后保存。
页面复用已有管理员 API，普通用户不能列出账号或修改他人密码；暂不提供普通用户自助改密。
管理员 API 为
`PATCH /api/admin/identity/accounts/{id}`（body `{"password":"..."}`，8-1024 位；管理员账号建议 ≥16 位）；
可修改包括自身在内的任意本地账号，操作限 `PLATFORM_ADMIN`。改密不会使既有会话失效；需要立即踢出时
同时更换 `SESSION_SECRET`（影响全部用户）。初始管理员口令轮换后，删除部署机私有 `admin-seed.env`。

### 2026-09-29 账号与物业模块核查

- easyv-dev 的 `18668184122` 是本工作台登录账号，源库 `easyv_saas.dt_easyv_user`
  在部署实际连接的源库（`172.16.124.100:32408/easyv`）通过手机号匹配为用户 3；
  已通过管理员绑定 API 写入 `easyv/userId=3`。验收用户 8 是另一账号。
  数据库连接器默认指向另一环境，同手机号在该库对应用户 16，不能跨环境套用绑定。
- Property 是物业收缴率分析模块。历史提交 `447c4d4` 与 `d5132fb` 记录了 9 月 14 日的封存决定；
  V15 同时停用接入目录。此次查库，物业账单、项目和用户表均为 0 条，Neo4j 未运行。
  当前不具备启用条件；恢复需要落实真实 ERP 数据接入、恢复目录、启用领域与 Neo4j，再完成物化、图投影与收缴率验收。
  这是产品集成待办，不是要求用户维护某个账号。
- 账号管理页面已发布至 `ontology-agent-web:account-passwords-20260929`，发布目录
  `/opt/ontology-agent-releases/49e561e-account-passwords-20260929`；backend/release-worker 继续使用原镜像。
  Web 健康检查与 EasyV health 均通过。真实浏览器验证了密码确认、保存、旧密码拒绝、新密码登录、
  非管理员读取/改密返回 403，以及 390px 无横向溢出；验收后恢复测试账号原密码。
  本地 tsc、lint、构建通过，Web 测试 85 通过、5 跳过；角色种子在事务中验证首次创建、重复执行保留口令后回滚。

## release-worker 看守

release-worker 不提供 HTTP 健康检查。已知两类停摆：宿主 Docker 20.10 下 SIGKILL 后
`restart=unless-stopped` 不触发重启；容器重建时未注入 `source-reader.env` 导致启动失败并无限重启
（2026-09-15 至 09-24 持续 9 天、11116 次，期间 Web 发布任务无人执行）。重建 release-worker 必须
通过 `scripts/easyv-dev release-worker` 并先加载私有源配置。

看守方案（待实施）：宿主机 systemd timer 每分钟检查容器 `State.Status=running` 且 `RestartCount`
未增长；存在 `pending` 超过 5 分钟的 `ingestion.release_tasks` 视为停摆；异常时告警，不在看守脚本中
持有源凭据或自动重建。


### B1.1 对象读取（本地验证，尚未发布 easyv-dev）

以下保留当时的部署边界；2026-10-12 本地已将用户对象浏览改为最新完整发布集合，执行中工具仍固定单轮集合，详见 §14.22。公司尚未发布此变化。

对象 API 随新版 Java 与 Web 发布，Cube 使用同时重新生成的本体模型（新增对象关系及节点/网格属性）。无需额外迁移；V22 仍先于新版应用。对象读取必须使用来源执行的冻结集合，且该集合须包含 application/layout/block/component 四个产品。旧集合缺产品时明确报错，旧 V21 版式没有结构树时返回 not_retained，不将历史执行迁移到最新集合。上线验收须补充真实账号从统计到对象/画布的下钻、范围收窄及历史版本一致性；读取 API 与呈现的本地门禁已通过，原型查看器进度见 B1.2；Agent 工具与真实数据验收仍待实施。


### B1.2 原型查看器（本地验证，尚未发布 easyv-dev）

对象读取响应增加本体属性/关系展示描述，Web 与 Java 应同时升级，保持对象契约一致。该阶段没有新增数据库迁移（结构仍依赖 V22 的 layout_structure 和 v2 版式产品）。满足冻结产品集合且语义条件可表示的原型查询，在聊天结果中显示“查看原型”；旧执行的缺产品集合和不支持的聚合/关联条件不会生成宽化范围的入口。

Java 全量 552 / Web 110 通过、5 个可选容器测试跳过，类型/相关 lint/生产构建通过。两个布局、选择/键盘、390px、缺结构/解析失败/403/空列表的浏览器证据来自隔离测试服务，不连接正式数据库。本地正式 facts 仍为空，不能据此认定完成真实接入与发布；上线后需用新冻结集合逐项验证源结构、同轮次历史读取及非管理员权限。


### B1.3 对象追问发布边界（2026-10-04）

以下为历史方案；2026-10-12 本地对象追问已改为当前选择与最新完整发布集合一致后再校验权限，过期选择提示重新打开。历史来源执行仍提供会话语境，公司尚未发布此变化。

本地实现已接入显式对象选择、同来源冻结集追问、服务端权限收窄与历史恢复；尚未在 easyv-dev 验收。复用 V22 和现有对象产品，没有新增迁移。必须同步升级 Java API/Worker 与 Web：新 Web 会在普通和结构化追问表单中发送 objectSelection，Java 校验来源与产品版本并写入受控快照；旧 Java 会忽略新字段，不能混搭版本后将其描述为已支持对象追问。

按 B1.0/B1.2 的顺序迁移、发布新版结构产品与 Cube 模型，再升级同一代码版本的 Java/Web。发布后须用真实账号核对原型→区域/组件→追问，同对象连续追问、历史回看、切换与取消；独立核对选择 ID、冻结集合与查询证据，并验证撤权和伪造版本拒绝。普通追问保持最新完整集合规则，选中对象的追问固定原集合，不以最新版本替换历史对象。本地隔离 fixture 验证不能替代上述验收。


### B1.4 V26 与方案评估发布边界（2026-10-04，尚未发布 easyv-dev）

先备份并运行独立 migrate 升至 V26，再发布同版本 Java API/Worker 与 Web。V26 区域 transform 为 easyv-prototype-block-v3/schema 3，组件为 easyv-prototype-component-v2/schema 2；源 prototype-task 仍 v2，方案库仍 v1，两份 RECONCILE 配置输入必须共同冻结。发布产品清单仍为八个语义产品加 easyv-scheme-library，共九个。

迁移不回填历史几何或标题状态；需重新物化区域/组件、并将方案库纳入新的完整冻结集合后，新分析才能比较。历史执行保持原集合，不能自动切到最新。新 Web 的评估入口调用 Java /objects/assess；升级 Web 与 Java 时须保持接口和共享 schema 一致。

发布后核对：同冻结区域的固定指标实例、候选集合、实际百分比框和区域尺寸；当前编辑几何与候选库几何分别评估；撤权/错版本失败、旧集合缺库提示、不可读尺寸失败、审计的输入/规则/结果重放。easyv-adaptation-v1 阈值尚待真实数据校准，不能将适配分显示为历史生成评分或最终渲染质量认证。
