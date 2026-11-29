package com.dip3.ontologyagent.easyv.internal.application;

import com.dip3.ontologyagent.easyv.internal.domain.EasyVAnalysisTemplates;
import com.dip3.ontologyagent.easyv.internal.domain.EasyVAnalysisTemplates.Skill;
import com.dip3.ontologyagent.prompt.api.PromptCatalog;
import com.dip3.ontologyagent.semantic.api.ObjectQueryPort;
import com.dip3.ontologyagent.semantic.api.QueryIntent;
import com.dip3.ontologyagent.semantic.api.SemanticModel;
import com.dip3.ontologyagent.semantic.api.SemanticQueryPort;
import com.dip3.ontologyagent.semantic.api.SqlTemplateQueryPort;
import com.dip3.ontologyagent.support.BackendException;
import com.dip3.ontologyagent.toolregistry.api.ToolRegistry.Tool;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 领域 Skill 绑定审核模板、选屏范围与结果呈现。模型只从已绑定的模板 ID 中选择。 */
final class EasyVTemplateTools {
  record Binding(Skill skill, String promptVersionId, String guidance) {
    Map<String, Object> audit() { return facts(skill, promptVersionId); }
  }

  private final SqlTemplateQueryPort queries;
  private final EasyVObjectSelectionService selections;
  private final PromptCatalog prompts;
  private final SemanticModel semantic;

  EasyVTemplateTools(SqlTemplateQueryPort queries, EasyVObjectSelectionService selections, PromptCatalog prompts,
                      SemanticModel semantic) {
    this.queries = queries;
    this.selections = selections;
    this.prompts = prompts;
    this.semantic = semantic;
  }

  List<Map<String, Object>> catalog(Tool tool, List<Binding> bindings) {
    return bindings.stream()
        .filter(binding -> tool.id().equals(binding.skill().toolId()))
        .map(binding -> tool.describe(
            "{templateId: \"" + binding.skill().template().id() + "\"}。 " + binding.guidance()
                + " 结果口径：" + binding.skill().interpretation())).toList();
  }

  Binding require(String toolId, Map<String, Object> input, List<Binding> bindings) {
    return bindings.stream()
        .filter(binding -> binding.skill().toolId().equals(toolId)
            && binding.skill().template().id().equals(input.get("templateId")))
        .findFirst().orElseThrow(() -> invalid("该模板不在所选大屏与冻结产品的可用目录中。"));
  }

  Map<String, Object> pin(String objectKey, Map<String, String> versions, String ontologyVersionId) {
    var pins = new LinkedHashMap<String, Object>();
    for (Skill skill : available(objectKey, versions)) {
      var prompt = prompts.active(skill.promptKey(), ontologyVersionId);
      pins.put(skill.id(), snapshot(skill, prompt));
    }
    return Map.copyOf(pins);
  }

  List<Binding> bind(List<ObjectQueryPort.Row> selected, Map<String, String> versions, String ontologyVersionId,
                     Object rawPins) {
    if (rawPins == null) return List.of();
    if (!(rawPins instanceof Map<?, ?> pins) || selected.isEmpty()) {
      throw badBinding();
    }
    var bindings = new ArrayList<Binding>();
    for (Skill skill : available(selected.getFirst().reference().objectKey(), versions)) {
      if (!pins.containsKey(skill.id())) continue;
      if (selected.stream().anyMatch(row -> !skill.selectionObjectKey().equals(row.reference().objectKey()))) {
        throw badBinding();
      }
      if (!(pins.get(skill.id()) instanceof Map<?, ?> pin) || !(pin.get("promptVersion") instanceof Number version)) {
        throw badBinding();
      }
      var prompt = prompts.pinned(skill.promptKey(), positiveVersion(version), ontologyVersionId);
      var expected = new LinkedHashMap<>(snapshot(skill, prompt));
      expected.put("promptVersion", version);
      if (!pin.equals(expected)) throw badBinding();
      bindings.add(new Binding(skill, prompt.id(), prompt.render(Map.of("templateId", skill.template().id()))));
    }
    if (bindings.size() != pins.size()) throw badBinding();
    return List.copyOf(bindings);
  }

  private List<Skill> available(String objectKey, Map<String, String> versions) {
    if (!queries.available()) return List.of();
    return EasyVAnalysisTemplates.SKILLS.stream()
        .filter(skill -> skill.selectionObjectKey().equals(objectKey)
            && versions.containsKey(semantic.require(skill.output().drilldownObjectKey()).productKey())
            && skill.template().sources().stream()
                .allMatch(source -> versions.containsKey(semantic.require(source.objectKey()).productKey())))
        .toList();
  }

  private static Map<String, Object> snapshot(Skill skill, PromptCatalog.Version prompt) {
    var result = new LinkedHashMap<>(facts(skill, prompt.id()));
    result.put("promptVersion", prompt.version());
    return Map.copyOf(result);
  }

  private static Map<String, Object> facts(Skill skill, String promptVersionId) {
    var tool = EasyVAgentTools.requireTool(skill.toolId());
    return Map.of("templateId", skill.template().id(), "templateVersion", skill.template().version(),
        "toolId", tool.id(), "toolVersion", tool.version(),
        "skillId", skill.id(), "skillVersion", skill.version(), "promptVersionId", promptVersionId);
  }

  private static BackendException badBinding() {
    return new BackendException("SQL_TEMPLATE_BINDING_INVALID", "提交时绑定的专题能力版本或数据范围不可用。");
  }

  private static int positiveVersion(Number raw) {
    try {
      int version = new BigDecimal(raw.toString()).intValueExact();
      if (version > 0) return version;
    } catch (NumberFormatException | ArithmeticException invalid) {
      throw badBinding();
    }
    throw badBinding();
  }

  EasyVAgentTools.Output execute(String invocation, Binding binding, List<ObjectQueryPort.Row> selected,
                                 SemanticQueryPort.AccessContext access, String datasetVersionSetId) {
    var skill = binding.skill();
    var output = skill.output();
    var measure = skill.measure();
    if (selected.stream().anyMatch(row -> !"ok".equals(row.properties().get("parseStatus")))) {
      throw new BackendException("SQL_TEMPLATE_SOURCE_INCOMPLETE", "所选大屏存在未成功解析的原型，请核对原型结构后重试。");
    }
    Map<String, List<QueryIntent.Filter>> filters = new LinkedHashMap<>();
    for (var source : skill.template().sources()) {
      if (skill.scopedSources().contains(source.alias())) {
        var query = new ObjectQueryPort.Query(source.objectKey(), List.of(), List.of(), 1, 0);
        filters.put(source.alias(), selections.constrain(query, selected).filters());
      } else if (!semantic.require(source.objectKey()).referenceData()) {
        throw new BackendException("SQL_TEMPLATE_BINDING_INVALID", "专题查询未约束业务对象范围：" + source.objectKey());
      }
    }
    var result = queries.execute(skill.template(), access, filters);
    var drilldownObject = semantic.require(output.drilldownObjectKey());
    var objectVersion = access.productVersions().get(drilldownObject.productKey());
    List<Map<String, Object>> points = new ArrayList<>();
    List<EasyVResultDrilldown.Binding> drilldowns = new ArrayList<>();
    Set<ObjectQueryPort.Reference> refs = new LinkedHashSet<>();
    for (int i = 0; i < result.rows().size(); i++) {
      var row = result.rows().get(i);
      if (!(row.get(output.objectIdColumn()) instanceof String objectId) || objectId.isBlank()
          || !(row.get(measure.key()) instanceof Number value) || !Double.isFinite(value.doubleValue())) {
        throw new BackendException("SQL_TEMPLATE_RESULT_INVALID", "专题结果缺少下钻对象身份或统计数值。");
      }
      String label = String.join(" · ", output.labels().stream().map(field -> String.valueOf(row.get(field))).toList());
      points.add(Map.of("label", label, "value", value));
      refs.add(new ObjectQueryPort.Reference(output.drilldownObjectKey(), objectId, objectVersion));
      drilldowns.add(new EasyVResultDrilldown.Binding(invocation + ":" + i + ":" + output.drilldownMetricKey(),
          i, 0, output.drilldownObjectKey(), label + " · 查看对应" + drilldownObject.label(),
          List.of(new QueryIntent.Filter(output.drilldownMember(), QueryIntent.Operator.EQUALS, List.of(objectId)))));
    }
    Map<String, Object> render = points.isEmpty() ? null : new LinkedHashMap<>(Map.of(
        "type", "chart", "title", skill.label(), "role", "primary", "chartType", "bar",
        "series", List.of(Map.of("name", measure.label(), "points", List.copyOf(points))),
        "datasetVersionSetId", datasetVersionSetId, "drilldowns", List.copyOf(drilldowns)));
    if (render != null && measure.unit() != null) render.put("unit", measure.unit());
    List<Map<String, Object>> evidence = result.rows().isEmpty()
        ? List.of(Map.of("coverage", "没有匹配的组件记录")) : result.rows();
    var observation = Map.<String, Object>of("id", invocation, "tool", skill.toolId(), "label", skill.label(),
        "rows", evidence, "totalRows", result.rows().size(), "columns", skill.template().columns(),
        "coverage", skill.coverage(),
        "interpretation", skill.interpretation());
    var audit = new LinkedHashMap<>(binding.audit());
    audit.put("columns", skill.template().columns());
    audit.put("coverage", skill.coverage());
    audit.put("interpretation", skill.interpretation());
    audit.put("filters", filters);
    audit.put("resultRows", result.rows().size());
    audit.put("rows", result.rows());
    return new EasyVAgentTools.Output(skill.label(), evidence, result.products(), observation, audit, render, List.copyOf(refs));
  }

  private static BackendException invalid(String message) {
    return new BackendException("EASYV_PLAN_INVALID", message);
  }
}
