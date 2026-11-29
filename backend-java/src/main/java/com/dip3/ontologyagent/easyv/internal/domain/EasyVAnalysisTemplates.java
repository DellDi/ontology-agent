package com.dip3.ontologyagent.easyv.internal.domain;

import com.dip3.ontologyagent.semantic.api.OntologyProperty.Type;
import com.dip3.ontologyagent.semantic.api.SqlTemplate;
import com.dip3.ontologyagent.toolregistry.api.ToolRegistry.Access;
import java.util.List;
import java.util.Set;

/** 随代码评审发布。比较采用组件留存场景与当前冻结推荐，含义不等同于质量判断。 */
public final class EasyVAnalysisTemplates {
  private EasyVAnalysisTemplates() {}

  public static final SqlTemplate CHART_RECOMMENDATION = new SqlTemplate("chart-recommendation-comparison", 2,
      List.of(
          new SqlTemplate.Source("components", EasyVOntologyModel.PROTOTYPE_COMPONENT.key(),
              List.of("componentKey", "blockKey", "chartFamily", "sceneType")),
          new SqlTemplate.Source("blocks", EasyVOntologyModel.PROTOTYPE_BLOCK.key(),
              List.of("blockKey", "pageTitle", "blockTitle")),
          new SqlTemplate.Source("charts", EasyVChartConfiguration.CHART_KEY,
              List.of("chartFamily", "chartType", "status")),
          new SqlTemplate.Source("recommendations", EasyVChartConfiguration.PRIORITY_KEY,
              List.of("sceneType", "chartType", "priority"))),
      List.of(
          new SqlTemplate.Column("blockKey", "区域记录 ID", Type.STRING, null),
          new SqlTemplate.Column("screen", "大屏", Type.STRING, null),
          new SqlTemplate.Column("region", "区域", Type.STRING, null),
          new SqlTemplate.Column("status", "与当前推荐的对照", Type.STRING, null),
          new SqlTemplate.Column("componentCount", "组件数", Type.NUMBER, "个")),
      """
      WITH chart_matches AS (
        SELECT "chartFamily", count(*) AS matches, min("chartType") AS "chartType", min(status) AS status
        FROM charts GROUP BY "chartFamily"
      ), rule_matches AS (
        SELECT "sceneType", "chartType",
          min(CASE priority WHEN 'primary' THEN 1 WHEN 'secondary' THEN 2 WHEN 'tertiary' THEN 3
            WHEN 'fallback' THEN 4 END) AS rank
        FROM recommendations
        WHERE "chartType" IS NOT NULL AND priority IN ('primary', 'secondary', 'tertiary', 'fallback')
        GROUP BY "sceneType", "chartType"
      ), covered_scenes AS (
        SELECT DISTINCT "sceneType" FROM rule_matches
      ), components_with_rule_scene AS (
        SELECT c.*, CASE lower(btrim(c."sceneType"))
          WHEN 'realtime' THEN '总览指标'
          WHEN 'trend' THEN '趋势分析'
          WHEN 'comparison' THEN '对比排行'
          WHEN 'geographic' THEN '地理分布'
          ELSE c."sceneType"
        END AS "ruleScene"
        FROM components c
      ), classified AS (
        SELECT c."componentKey", b."blockKey", coalesce(nullif(b."pageTitle", ''), '未留存大屏名称') AS screen,
          coalesce(nullif(b."blockTitle", ''), '未留存区域名称') AS region,
          CASE
            WHEN m.matches IS NULL THEN '图表未匹配'
            WHEN m.matches > 1 THEN '图表匹配不唯一'
            WHEN m.status = '1' THEN '图表已停用'
            WHEN covered."sceneType" IS NULL AND (c."ruleScene" IS NULL OR c."ruleScene" NOT IN
              ('总览指标', '趋势分析', '对比排行', '分布关系', '占比结构', '基础表格', '过程管理', '地理分布', '明细列表'))
              THEN '场景未映射'
            WHEN covered."sceneType" IS NULL THEN '无推荐规则'
            WHEN r.rank = 1 THEN '首选'
            WHEN r.rank = 2 THEN '次选'
            WHEN r.rank = 3 THEN '备选'
            WHEN r.rank = 4 THEN '兜底推荐'
            ELSE '未列入当前推荐'
          END AS status
        FROM components_with_rule_scene c
        JOIN blocks b ON b."blockKey" = c."blockKey"
        LEFT JOIN chart_matches m ON m."chartFamily" = c."chartFamily"
        LEFT JOIN covered_scenes covered ON covered."sceneType" = c."ruleScene"
        LEFT JOIN rule_matches r ON r."sceneType" = c."ruleScene" AND r."chartType" = m."chartType"
      )
      SELECT "blockKey", screen, region, status, count(DISTINCT "componentKey") AS "componentCount"
      FROM classified GROUP BY "blockKey", screen, region, status
      ORDER BY "blockKey", status
      """);

  public static final List<Skill> SKILLS = List.of(new Skill(
      "chart-recommendation-review", 1, EasyVToolCatalog.SQL_TEMPLATE, "easyv-chart-recommendation-planner",
      EasyVOntologyModel.PROTOTYPE_LAYOUT.key(), CHART_RECOMMENDATION, Set.of("components", "blocks"),
      "实际用图与当前冻结推荐对照（按组件留存场景）", "所选原型中已物化且可定位到区域的组件",
      "按组件留存场景与当前冻结推荐对照。场景未知和无推荐规则分别报告。"
          + "用户填写的大屏用途仅供理解问题。判断实际用途适配性、历史生成依据或图表质量，需要相应的独立证据。",
      new BarOutput(List.of("screen", "region", "status"), "componentCount", "count",
          EasyVOntologyModel.PROTOTYPE_BLOCK.key(), "blockKey", "blockKey")));

  public record Skill(String id, int version, String toolId, String promptKey, String selectionObjectKey,
                      SqlTemplate template, Set<String> scopedSources, String label, String coverage,
                      String interpretation, BarOutput output) {
    public Skill {
      scopedSources = Set.copyOf(scopedSources);
      if (EasyVToolCatalog.REGISTRY.find(toolId).filter(tool -> tool.access() == Access.SELECTED_SCOPE).isEmpty()) {
        throw new IllegalArgumentException("Skill must reference a tool registered for selected objects");
      }
      if (scopedSources.isEmpty()
          || !template.sources().stream().map(SqlTemplate.Source::alias).toList().containsAll(scopedSources)) {
        throw new IllegalArgumentException("Skill must declare scoped sources from its SQL template");
      }
      if (!template.columns().stream().map(SqlTemplate.Column::key).toList().containsAll(output.labels())
          || template.columns().stream().noneMatch(column -> column.key().equals(output.objectIdColumn()) && column.type() == Type.STRING)) {
        throw new IllegalArgumentException("Skill output must reference declared labels and an object identity");
      }
      requireMeasure(template, output.measureColumn());
    }

    public SqlTemplate.Column measure() {
      return requireMeasure(template, output.measureColumn());
    }

    private static SqlTemplate.Column requireMeasure(SqlTemplate template, String key) {
      return template.columns().stream().filter(column -> column.key().equals(key) && column.type() == Type.NUMBER)
          .findFirst().orElseThrow(() -> new IllegalArgumentException("Skill output measure must be a numeric column"));
    }
  }

  public record BarOutput(List<String> labels, String measureColumn, String drilldownMetricKey,
                          String drilldownObjectKey, String objectIdColumn, String drilldownMember) {
    public BarOutput {
      labels = List.copyOf(labels);
    }
  }
}
