package com.dip3.ontologyagent.semantic.internal.adapter.out.postgres;

import static org.junit.jupiter.api.Assertions.*;

import com.dip3.ontologyagent.easyv.internal.domain.EasyVAnalysisTemplates;
import com.dip3.ontologyagent.semantic.api.*;
import com.dip3.ontologyagent.support.BackendException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class PostgresSqlTemplateAdapterTest {
  @Container static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17.8-alpine");
  private static final SqlTemplate QUERY = EasyVAnalysisTemplates.CHART_RECOMMENDATION;
  private static final Map<String, String> VERSIONS = Map.of(
      "easyv-ai-application", "apps", "easyv-prototype-component", "components", "easyv-prototype-block", "blocks",
      "easyv-chart-type", "charts", "easyv-chart-priority", "rules");
  private static final SemanticQueryPort.AccessContext ANALYST =
      new SemanticQueryPort.AccessContext(VERSIONS, SemanticQueryPort.Scope.restricted(Map.of("userId", List.of("7"))));
  private static PostgresSqlTemplateAdapter adapter;
  private static PostgresObjectQueryAdapter compiler;
  private static JdbcTemplate reader;

  @BeforeAll
  static void setup() throws Exception {
    String url = POSTGRES.getJdbcUrl();
    var owner = new JdbcTemplate(new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword()));
    owner.execute("""
        CREATE SCHEMA facts;
        CREATE SCHEMA platform;
        CREATE TABLE platform.private_audit (id text);
        CREATE TABLE facts.easyv_ai_application (product_version_id text, app_id text, user_id int, is_deleted bool);
        CREATE TABLE facts.easyv_prototype_component
          (product_version_id text, source_id int, app_id text, component_id text, block_id text, chart_family text, scene_type text);
        CREATE TABLE facts.easyv_prototype_block
          (product_version_id text, source_id int, app_id text, block_id text, page_title text, block_title text);
        CREATE TABLE facts.easyv_chart_type (product_version_id text, chart_type text, chart_family text, status text);
        CREATE TABLE facts.easyv_chart_priority (product_version_id text, scene_type text, chart_type text, priority text);
        INSERT INTO facts.easyv_ai_application VALUES
          ('apps','own',7,false),('apps','other-own',7,false),('apps','foreign',8,false),('apps','deleted',7,true),
          ('apps','legacy',7,false),
          ('previous','foreign',7,false);
        INSERT INTO facts.easyv_prototype_block VALUES
          ('blocks',1,'own','b','大屏','本区域'),('blocks',2,'foreign','b','他人','他人'),
          ('blocks',3,'deleted','b','已删除','已删除'),('blocks',4,'other-own','b','另一张','另一张'),
          ('blocks',5,'legacy','overview','旧场景','总览'),('blocks',5,'legacy','trend','旧场景','走势'),
          ('blocks',5,'legacy','comparison','旧场景','同比'),('blocks',5,'legacy','geo','旧场景','地理'),
          ('blocks',5,'legacy','unknown','旧场景','未知');
        INSERT INTO facts.easyv_chart_type VALUES
          ('charts','折线图','line','0'),('charts','旧条形图','disabled','1'),
          ('charts','地图','map','0'),('charts','双轴图','double','0'),('charts','第二个双轴图','double','0'),
          ('charts','单值指标','single','0'),('charts','柱状图','bar','0'),
          ('previous','旧版本图表','line','0');
        INSERT INTO facts.easyv_chart_priority VALUES
          ('rules','趋势分析','折线图','primary'),('rules','趋势分析','折线图','fallback'),
          ('rules','用户新增场景','折线图','secondary'),('rules','过程管理','折线图',null),
          ('rules','总览指标','单值指标','primary'),('rules','对比排行','柱状图','primary'),
          ('rules','地理分布','地图','fallback'),('rules','分布关系','柱状图','fallback'),
          ('previous','总览指标','折线图','primary');
        INSERT INTO facts.easyv_prototype_component VALUES
          ('components',1,'own','a','b','line','趋势分析'),('components',1,'own','b','b','line','趋势分析'),
          ('components',1,'own','c','b','disabled','趋势分析'),('components',1,'own','d','b','unknown','趋势分析'),
          ('components',1,'own','e','b','double','趋势分析'),('components',1,'own','f','b','line','未知'),
          ('components',1,'own','g','b','line','过程管理'),('components',1,'own','h','b','map','趋势分析'),
          ('components',1,'own','next-scene','b','line','用户新增场景'),
          ('components',1,'own','i','missing','line','趋势分析'),
          ('previous',1,'own','old','b','line','趋势分析'),
          ('components',2,'foreign','foreign','b','line','趋势分析'),
          ('components',3,'deleted','deleted','b','line','趋势分析'),
          ('components',4,'other-own','another','b','line','趋势分析'),
          ('components',5,'legacy','overview','overview','single','realtime'),
          ('components',5,'legacy','trend','trend','line',' TREND '),
          ('components',5,'legacy','comparison','comparison','bar','comparison'),
          ('components',5,'legacy','geo','geo','map','geographic'),
          ('components',5,'legacy','unknown','unknown','single','aggregate');
        CREATE ROLE template_reader LOGIN PASSWORD 'integration-fixture-only';
        """);
    Path grants = Path.of("../scripts/sql/grant-easyv-template-reader.sql");
    if (!Files.exists(grants)) grants = Path.of("scripts/sql/grant-easyv-template-reader.sql");
    owner.execute(Files.readString(grants).replace("\\set ON_ERROR_STOP on", "")
        .replace(":\"role\"", "template_reader"));
    var source = new DriverManagerDataSource(url, "template_reader", "integration-fixture-only");
    reader = new JdbcTemplate(source);
    compiler = new PostgresObjectQueryAdapter(owner, SemanticModel.discover());
    var platform = new DataSourceProperties();
    platform.setUrl(url);
    platform.setUsername(POSTGRES.getUsername());
    adapter = new PostgresSqlTemplateAdapter(compiler, platform, "template_reader", "integration-fixture-only");
  }

  @AfterAll
  static void closeReader() {
    if (adapter != null) adapter.close();
  }

  @Test
  void comparesSelectedRegionsWithoutMixingVersionsOwnersOrDuplicateRecommendations() {
    var result = adapter.execute(QUERY, ANALYST, screens("own", "foreign", "deleted"));
    assertEquals(Set.of("1:b"), result.rows().stream().map(row -> row.get("blockKey")).collect(Collectors.toSet()));
    assertEquals(Map.of("首选", 2L, "图表已停用", 1L, "图表未匹配", 1L, "图表匹配不唯一", 1L,
        "场景未映射", 1L, "无推荐规则", 1L, "未列入当前推荐", 1L, "次选", 1L),
        result.rows().stream().collect(Collectors.toMap(row -> row.get("status"), row -> row.get("componentCount"))));
    assertEquals(VERSIONS.keySet(), result.products(), "审计应包含成员资格关联使用的应用产品");
    assertTrue(adapter.execute(QUERY, ANALYST, screens("own' OR 1=1 --")).rows().isEmpty());

    var batch = adapter.execute(QUERY, ANALYST, screens("own", "other-own", "foreign"));
    assertEquals(Set.of("1:b", "4:b"), batch.rows().stream().map(row -> row.get("blockKey")).collect(Collectors.toSet()));
    assertEquals(Map.of("1:b", 2L, "4:b", 1L), batch.rows().stream().filter(row -> "首选".equals(row.get("status")))
        .collect(Collectors.toMap(row -> (String) row.get("blockKey"), row -> row.get("componentCount"))));

    var oversized = new SqlTemplate("oversized-detailed-result", 1, QUERY.sources(), QUERY.columns(),
        "SELECT comparison.* FROM (" + QUERY.select() + ") comparison CROSS JOIN generate_series(1, 51)");
    assertEquals("SQL_TEMPLATE_RESULT_LIMIT", assertThrows(BackendException.class,
        () -> adapter.execute(oversized, ANALYST, screens("own"))).code());
  }

  @Test
  void matchesTheApprovedLegacyScenesAgainstTheFrozenRecommendationRules() {
    var rows = adapter.execute(QUERY, ANALYST, screens("legacy")).rows();
    assertEquals(Map.of("5:overview", "首选", "5:trend", "首选", "5:comparison", "首选",
            "5:geo", "兜底推荐", "5:unknown", "场景未映射"),
        rows.stream().collect(Collectors.toMap(row -> row.get("blockKey"), row -> row.get("status"))));
  }

  @Test
  void missingFrozenProductFailsBeforeSqlAndReaderCannotAccessUnrelatedTablesOrWrite() {
    var access = new SemanticQueryPort.AccessContext(Map.of("easyv-prototype-component", "components"), ANALYST.scope());
    assertEquals("DATASET_VERSION_SET_INCOMPLETE",
        assertThrows(BackendException.class, () -> adapter.execute(QUERY, access, screens("own"))).code());
    assertThrows(org.springframework.dao.DataAccessException.class, () -> reader.queryForList("SELECT * FROM platform.private_audit"));
    assertThrows(org.springframework.dao.DataAccessException.class, () -> reader.update("DELETE FROM facts.easyv_chart_type"));
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "SELECT * FROM facts.easyv_prototype_component",
      "SELECT * FROM \"facts\" . \"easyv_prototype_component\"",
      "WITH components AS (SELECT 1) SELECT * FROM components",
      "WITH \"components\"(value) AS MATERIALIZED (SELECT 1) SELECT * FROM components"
  })
  void templatesRejectPhysicalRelationsAndRedefinitionOfScopedSources(String sql) {
    assertThrows(IllegalArgumentException.class, () -> new SqlTemplate("invalid", 1, QUERY.sources(), QUERY.columns(), sql));
  }

  @Test
  void rejectsAnElevatedReaderBeforeTheTemplateExecutes() {
    var owner = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    var unrestricted = new PostgresSqlTemplateAdapter(compiler, owner);
    assertEquals("SQL_TEMPLATE_READER_INVALID", assertThrows(BackendException.class,
        () -> unrestricted.execute(QUERY, ANALYST, screens("own"))).code());
  }

  @Test
  void cancelsAnOverBudgetStatementAndReturnsThePooledConnection() {
    var sleep = new SqlTemplate("slow", 1, QUERY.sources(), QUERY.columns(), "SELECT pg_sleep(11)");
    var error = assertThrows(BackendException.class, () -> adapter.execute(sleep, ANALYST, screens("own")));
    assertEquals("SQL_TEMPLATE_EXECUTION_FAILED", error.code());
    assertEquals("57014", ((SQLException) error.getCause().getCause()).getSQLState());
    assertFalse(adapter.execute(QUERY, ANALYST, screens("own")).rows().isEmpty());
  }

  private static Map<String, List<QueryIntent.Filter>> screens(String... appIds) {
    var selected = new QueryIntent.Filter("appId", QueryIntent.Operator.EQUALS, List.of(appIds));
    return Map.of("components", List.of(selected), "blocks", List.of(selected));
  }
}
