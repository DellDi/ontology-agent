package com.dip3.ontologyagent.easyv.internal.application;

import com.dip3.ontologyagent.capability.api.CapabilityExecutionContext;
import com.dip3.ontologyagent.capability.api.ResolvedScopeSnapshot;
import com.dip3.ontologyagent.prompt.api.PromptCatalog;
import com.dip3.ontologyagent.semantic.api.*;
import com.dip3.ontologyagent.easyv.internal.domain.BlockImprovement;
import com.dip3.ontologyagent.easyv.internal.domain.EasyVToolCatalog;
import com.dip3.ontologyagent.support.BackendException;
import com.dip3.ontologyagent.support.JsonCodec;
import com.dip3.ontologyagent.toolregistry.api.ToolRegistry.Access;
import com.dip3.ontologyagent.toolregistry.api.ToolRegistry.Tool;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/** 同一 Agent 的只读对象工具；模型使用真实结果句柄，执行身份与版本不进入模型输入契约。 */
@Service
@ConditionalOnProperty(prefix = "dip3.easyv", name = "enabled", havingValue = "true")
public final class EasyVAgentTools {
  public static final Set<String> OBJECTS = com.dip3.ontologyagent.easyv.internal.domain.EasyVOntologyModel.READABLE_OBJECT_KEYS;
  private static final ObjectMapper JSON = new ObjectMapper();
  private final EasyVObjectReadService objects;
  private final EasyVSchemeAssessmentService assessments;
  private final EasyVObjectSelectionService selections;
  private final EasyVScopeResolver scopes;
  private final SemanticModel semantic;
  private final JsonCodec json;
  private final EasyVTemplateTools templates;

  public EasyVAgentTools(EasyVObjectReadService objects, EasyVSchemeAssessmentService assessments,
      EasyVObjectSelectionService selections, EasyVScopeResolver scopes, SemanticModel semantic, JsonCodec json,
      SqlTemplateQueryPort templateQueries, PromptCatalog prompts) {
    this.objects = objects; this.assessments = assessments; this.selections = selections;
    this.scopes = scopes; this.semantic = semantic; this.json = json;
    this.templates = new EasyVTemplateTools(templateQueries, selections, prompts, semantic);
  }

  public record Prepared(String tool, Map<String, Object> input, EasyVObjectReadService.Request request,
                         ObjectSelection selection) {}
  public record Output(String label, List<Map<String, Object>> rows, Set<String> products,
                       Map<String, Object> observation, Map<String, Object> audit,
                       Map<String, Object> renderBlock, List<ObjectQueryPort.Reference> references) {}

  Map<String, Object> pinTemplates(String selectedObjectKey, Map<String, String> versions, String ontologyVersionId) {
    return templates.pin(selectedObjectKey, versions, ontologyVersionId);
  }

  public Run open(CapabilityExecutionContext context, ResolvedScopeSnapshot scope,
      Map<String, String> versions, ObjectQueryPort.Row selected, List<Map<String, Object>> previousCalls) {
    return new Run(context, scope, versions, selected == null ? List.of() : List.of(selected), previousCalls);
  }

  public Run openBatch(CapabilityExecutionContext context, ResolvedScopeSnapshot scope,
      Map<String, String> versions, List<ObjectQueryPort.Row> selected, List<Map<String, Object>> previousCalls) {
    return new Run(context, scope, versions, selected, previousCalls);
  }

  public static List<Map<String, Object>> catalog(boolean objectTools) {
    return EasyVToolCatalog.REGISTRY.tools().stream()
        .filter(tool -> tool.access() == Access.SEMANTIC || objectTools && tool.access() != Access.SELECTED_SCOPE)
        .map(tool -> tool.describe(tool.input())).toList();
  }

  static Tool requireTool(String id) {
    return EasyVToolCatalog.REGISTRY.find(id).orElseThrow(() -> invalid("未知工具 " + id));
  }

  static void validateToolInput(Tool tool, Map<String, Object> input) {
    if (!tool.accepts(input)) throw invalid(tool.id() + " 的输入字段与工具声明不符：" + tool.input());
  }

  public final class Run {
    private final CapabilityExecutionContext context;
    private final Map<String, String> versions;
    private final ObjectQueryPort.Row selected;
    private final List<ObjectQueryPort.Row> selectedObjects;
    private final List<EasyVTemplateTools.Binding> templateBindings;
    private ResolvedScopeSnapshot scope;
    private final Map<String, ObjectQueryPort.Row> handles = new LinkedHashMap<>();
    private final Map<ObjectQueryPort.Reference, String> byReference = new LinkedHashMap<>();
    private final List<TerminalPage> terminalPages = new ArrayList<>();
    private final List<TerminalPage> completedPages = new ArrayList<>();
    private final Map<ObjectQueryPort.Reference, EasyVSchemeAssessmentService.ImprovementContext> improvementContexts = new HashMap<>();
    private record TerminalPage(EasyVObjectReadService.Request request, int endOffset) {}
    private int nextHandle = 1;
    private boolean scopeResolved;

    private Run(CapabilityExecutionContext context, ResolvedScopeSnapshot scope, Map<String, String> versions,
        List<ObjectQueryPort.Row> selectedObjects, List<Map<String, Object>> previousCalls) {
      this.context = context; this.scope = scope; this.versions = Map.copyOf(versions); this.selectedObjects = List.copyOf(selectedObjects);
      this.selected = selectedObjects.size() == 1 ? selectedObjects.getFirst() : null;
      this.templateBindings = templates.bind(this.selectedObjects, this.versions, context.ontology().versionId(),
          context.turn().effectiveContext().get("executionAssets"));
      for (int index = 0; index < selectedObjects.size(); index++) {
        var row = selectedObjects.get(index);
        String handle = selectedObjects.size() == 1 ? "selected" : "selected-" + (index + 1);
        handles.put(handle, row); byReference.put(row.reference(), handle);
      }
      // 普通追问绑定最新集合，历史轨迹只提供对象身份；执行版本来自当前集合。
      // 显式选择仍使用来源集合。属性不继承，使用时必须重新做授权读取。
      for (Map<String, Object> call : previousCalls) {
        if (call.get("references") instanceof List<?> refs) for (Object ref : refs) {
          try {
            var historical = JSON.convertValue(ref, ObjectQueryPort.Reference.class);
            String version = versions.get(semantic.require(historical.objectKey()).productKey());
            if (version == null) throw invalid("当前冻结集合缺少历史对象所需产品");
            var reference = new ObjectQueryPort.Reference(historical.objectKey(), historical.objectId(), version);
            if (!byReference.containsKey(reference)) register(new ObjectQueryPort.Row(reference, Map.of()));
          }
          catch (IllegalArgumentException error) { throw invalid("历史工具对象引用无效"); }
        }
      }
    }

    public List<Map<String, Object>> catalog(boolean objectTools) {
      var catalog = new ArrayList<Map<String, Object>>();
      for (Tool tool : EasyVToolCatalog.REGISTRY.tools()) {
        if (tool.access() == Access.SEMANTIC || objectTools && permits(tool)) {
          if (tool.access() == Access.SELECTED_SCOPE) catalog.addAll(templates.catalog(tool, templateBindings));
          else catalog.add(tool.describe(tool.input()));
        }
      }
      return List.copyOf(catalog);
    }

    private boolean permits(Tool tool) {
      return switch (tool.access()) {
        case SEMANTIC, OBJECT -> true;
        case REVIEW -> !context.turn().readOnlySelection();
        case SELECTED_SCOPE -> !batchReview() && !templateBindings.isEmpty();
      };
    }

    public boolean batchSelected() { return selectedObjects.size() > 1; }
    public boolean batchReview() { return batchSelected() && !context.turn().readOnlySelection(); }
    public String datasetVersionSetId() { return context.datasetVersionSetId(); }
    public String batchCoverageLabel() {
      int metrics = batchRegions().stream().mapToInt(entry -> improvementContexts.get(entry.getValue().reference()).block().metrics().size()).sum();
      return "已读取 " + selectedObjects.size() + " 张大屏、" + batchRegions().size() + " 个区域、" + metrics + " 个指标的已留存语义。";
    }

    public QueryIntent constrainBatch(QueryIntent intent) {
      return batchSelected() ? selections.constrain(intent, selectedObjects) : intent;
    }

    public List<Prepared> batchInputs() {
      var calls = new ArrayList<Prepared>();
      for (int index = 0; index < selectedObjects.size(); index++) calls.add(prepare("read_object", Map.of("handle", "selected-" + (index + 1))));
      calls.add(prepare("query_objects", Map.of("objectKey", "easyv-prototype-block", "limit", 50)));
      return List.copyOf(calls);
    }

    public void requireBatchCoverage() {
      if (!batchReview()) return;
      if (!batchRegionCoverageComplete() || batchRegions().stream().anyMatch(entry -> !improvementContexts.containsKey(entry.getValue().reference())))
        throw new BackendException("EASYV_REVIEW_INCOMPLETE", "尚未完整读取所选大屏的区域与指标依据，本次检查未完成。请缩小范围后重试。");
    }

    public Optional<Prepared> batchInspection() {
      if (!batchReview() || !batchRegionCoverageComplete()) return Optional.empty();
      var pending = batchRegions().stream().filter(entry -> !improvementContexts.containsKey(entry.getValue().reference())).map(Map.Entry::getKey).toList();
      if (pending.isEmpty()) return Optional.empty();
      if (pending.size() > 50) throw new BackendException("EASYV_REVIEW_INCOMPLETE", "所选大屏超过本次可深入检查的 50 个区域，请减少大屏后重新检查。");
      return Optional.of(prepare("inspect_block_improvement", Map.of("handles", pending)));
    }

    private List<Map.Entry<String, ObjectQueryPort.Row>> batchRegions() {
      return handles.entrySet().stream().filter(entry -> "easyv-prototype-block".equals(entry.getValue().reference().objectKey())).toList();
    }

    private boolean batchRegionCoverageComplete() {
      var expected = selections.constrain(new ObjectQueryPort.Query("easyv-prototype-block", List.of(), List.of(), 50, 0), selectedObjects).filters();
      // 末页本身不足以证明完整读取，必须从 offset=0 连续读取同一范围。
      var pages = completedPages.stream().filter(page -> page.request().objectKey().equals("easyv-prototype-block")
          && page.request().objectId() == null && page.request().relation() == null && page.request().order().isEmpty() && page.request().filters().equals(expected)).toList();
      int offset = 0;
      for (var page : pages) {
        if (page.request().offset() != offset) continue;
        offset = page.endOffset();
        if (terminalPages.contains(page)) return true;
      }
      return false;
    }

    public ResolvedScopeSnapshot currentScope() {
      var principal = scopes.executionPrincipal(context.principal());
      scopes.validateScope(scope, principal);
      var narrowed = EasyVScopeResolver.narrowScope(scope, scopes.resolveScope(principal));
      if (scopeResolved && !scope.equals(narrowed)) throw new BackendException("OBJECT_SCOPE_FORBIDDEN", "执行期间账号范围已变化，请重新发起分析。");
      scope = narrowed; scopeResolved = true;
      return scope;
    }
    public SemanticQueryPort.AccessContext access() {
      return new SemanticQueryPort.AccessContext(versions, EasyVScopeResolver.dataScope(currentScope()));
    }
    public boolean canQuery(String objectKey) {
      var object = semantic.require(objectKey);
      var access = access();
      return versions.containsKey(object.productKey())
          && (access.scope().all() || object.referenceData() || !object.scopeBindings().isEmpty());
    }
    public List<Map<String, Object>> knownObjects() {
      return handles.entrySet().stream().map(entry -> Map.<String, Object>of("handle", entry.getKey(),
          "reference", entry.getValue().reference(), "read", !entry.getValue().properties().isEmpty())).toList();
    }
    public ObjectQueryPort.Row requireHandle(Object raw) {
      if (!(raw instanceof String handle) || !handles.containsKey(handle)) throw invalid("只能使用 knownObjects 或真实结果中返回的 handle");
      return handles.get(handle);
    }

    public Prepared prepare(String tool, Map<String, Object> input) {
      var definition = requireTool(tool);
      if (!permits(definition) || definition.access() == Access.SEMANTIC)
        throw invalid("工具 " + tool + " 未对本次分析的对象范围或模式开放");
      validateToolInput(definition, input);
      if (definition.access() == Access.SELECTED_SCOPE) {
        templates.require(tool, input, templateBindings);
        return new Prepared(tool, Map.copyOf(input), null, null);
      }
      if (tool.equals("inspect_block_improvement") && input.containsKey("handles")) {
        if (!(input.get("handles") instanceof List<?> members)
            || members.isEmpty() || members.size() > 50 || new HashSet<>(members).size() != members.size()) throw invalid("批量检查需要 1–50 个不重复的区域句柄");
        for (var member : members) prepare(tool, Map.of("handle", text(member)));
        return new Prepared(tool, Map.copyOf(input), null, null);
      }
      if (tool.equals("query_objects")) {
        String key = text(input.get("objectKey")); requireObject(key);
        return new Prepared(tool, Map.copyOf(input), request(key, null, null, input), null);
      }
      var row = requireHandle(input.get("handle"));
      requireObject(row.reference().objectKey());
      if (definition.access() == Access.REVIEW) {
        if (!"easyv-prototype-block".equals(row.reference().objectKey())) throw invalid("评估与改造工具只能处理区域对象");
        if (tool.equals("preview_block_improvement")) {
          if (!improvementContexts.containsKey(row.reference())) throw invalid("须先 inspect_block_improvement 读取该块的真实输入");
          var inspected = improvementContexts.get(row.reference());
          try {
            var proposal = improvementProposal(input, inspected);
            BlockImprovement.preview(inspected.block(), proposal, inspected.chartTypes().keySet());
          } catch (BackendException error) {
            if (!Set.of("BLOCK_IMPROVEMENT_INVALID", "BLOCK_IMPROVEMENT_INFEASIBLE", "BLOCK_IMPROVEMENT_NO_CHANGE").contains(error.code())) throw error;
            throw new BackendException("EASYV_PLAN_INVALID", error.getMessage(), error);
          }
        }
        return new Prepared(tool, Map.copyOf(input), null,
            new ObjectSelection(context.executionId(), context.datasetVersionSetId(), row.reference()));
      }
      String relation = tool.equals("traverse_objects") ? text(input.get("relation")) : null;
      if (relation != null) {
        var link = semantic.require(row.reference().objectKey()).links().stream().filter(item -> item.key().equals(relation)).findFirst()
            .orElseThrow(() -> invalid("对象没有声明该关系 " + relation));
        requireObject(link.targetObjectKey());
      }
      return new Prepared(tool, Map.copyOf(input), request(row.reference().objectKey(), row.reference().objectId(), relation, input), null);
    }

    private BlockImprovement.Proposal improvementProposal(Map<String, Object> input,
        EasyVSchemeAssessmentService.ImprovementContext inspected) {
      if (input.containsKey("textFields")) {
        if (!input.keySet().equals(Set.of("handle", "textFields")) || !(input.get("textFields") instanceof List<?> fields)
            || fields.stream().anyMatch(field -> !(field instanceof String)))
          throw invalid("按指标原文对齐只接受 handle 与 textFields，不接受自拟文案、诊断或附加参数");
        return BlockImprovement.sourceTextProposal(inspected.block(), fields.stream().map(String.class::cast).toList());
      }
      if (batchSelected() && (input.containsKey("title") || input.containsKey("purpose")
          || input.get("choices") instanceof List<?> choices && choices.isEmpty()))
        throw invalid("批量文案候选必须使用 textFields 选择源指标名称/含义，不接受自由文案和诊断；多指标命名须另行确认");
      return EasyVAgentTools.improvementProposal(input);
    }

    private EasyVObjectReadService.Request request(String key, String id, String relation, Map<String, Object> input) {
      int limit = number(input.get("limit"), 50, 1, 50), offset = number(input.get("offset"), 0, 0, 10000);
      String target = relation == null ? key : semantic.require(key).requireLink(relation).targetObjectKey();
      List<QueryIntent.Filter> filters = decode(input.get("filters"), QueryIntent.Filter.class, 10);
      List<QueryIntent.Order> order = decode(input.get("order"), QueryIntent.Order.class, 4);
      var type = semantic.require(target);
      for (var filter : filters) {
        if (filter.member() == null || type.findProperty(filter.member()).isEmpty() || filter.operator() == null
            || filter.values() == null) throw invalid("对象过滤必须使用已声明属性和有效值");
        ObjectFilterValidator.validateAndConvert(type.requireProperty(filter.member()), filter,
            message -> new BackendException("EASYV_PLAN_INVALID", message));
      }
      for (var item : order) if (item.member() == null || type.findProperty(item.member()).isEmpty() || type.requireProperty(item.member()).detailOnly() || item.direction() == null) throw invalid("对象排序必须使用已声明属性");
      var query = new ObjectQueryPort.Query(target, filters, order, limit, offset);
      if (!selectedObjects.isEmpty() && (id == null || relation != null)) query = selectedObjects.size() == 1
          ? selections.constrain(query, selected) : selections.constrain(query, selectedObjects);
      if (query.filters().size() > (relation == null ? 10 : 9)) throw invalid("对象过滤没有足够空间保留所选范围与关系约束");
      var request = new EasyVObjectReadService.Request(context.executionId(), context.datasetVersionSetId(), key, id, relation,
          query.filters(), query.order(), id != null && relation == null ? 1 : limit, offset);
      requirePage(request);
      return request;
    }

    private void requirePage(EasyVObjectReadService.Request request) {
      for (var terminal : terminalPages) {
        var previous = terminal.request();
        if (request.objectKey().equals(previous.objectKey())
            && Objects.equals(request.objectId(), previous.objectId())
            && Objects.equals(request.relation(), previous.relation())
            && request.filters().equals(previous.filters()) && request.order().equals(previous.order())
            && request.offset() >= terminal.endOffset()) {
          throw invalid("该对象范围已返回 hasMore=false，末页结束位置为 " + terminal.endOffset()
              + "；不能继续查询 offset=" + request.offset() + "。已有足够结果时应 finished，需要其他范围时请明确更改查询。");
        }
      }
    }

    public Output execute(String id, Prepared call) {
      if (requireTool(call.tool()).access() == Access.SELECTED_SCOPE) {
        var binding = templates.require(call.tool(), call.input(), templateBindings);
        var result = templates.execute(id, binding, selectedObjects, access(), datasetVersionSetId());
        result.references().forEach(ref -> register(new ObjectQueryPort.Row(ref, Map.of())));
        return result;
      }
      var scope = currentScope();
      if (call.tool().equals("inspect_block_improvement") && call.input().get("handles") instanceof List<?> members) {
        List<Map<String, Object>> rows = new ArrayList<>();
        List<Map<String, Object>> inputs = new ArrayList<>();
        List<ObjectQueryPort.Reference> references = new ArrayList<>();
        for (var member : members) {
          var single = execute(id, prepare(call.tool(), Map.of("handle", member)));
          var row = requireHandle(member);
          var inspected = improvementContexts.get(row.reference());
          String pageTitle = selectedObjects.stream().filter(screen -> Objects.equals(screen.properties().get("appId"), row.properties().get("appId")))
              .map(screen -> display((String) screen.properties().get("pageTitle"))).findFirst().orElse("所属大屏");
          Map<String, Object> values = new LinkedHashMap<>();
          values.put("handle", member); values.put("pageTitle", pageTitle);
          values.put("title", inspected.block().title()); values.put("purpose", inspected.block().purpose());
          values.put("metrics", single.rows()); rows.add(Collections.unmodifiableMap(values));
          inputs.add(single.audit()); references.add(row.reference());
        }
        var observation = new LinkedHashMap<String, Object>();
        observation.put("id", id); observation.put("tool", call.tool()); observation.put("label", "读取所选区域的完整指标依据");
        observation.put("rows", List.copyOf(rows)); observation.put("totalRows", rows.size()); observation.put("complete", true);
        observation.put("notice", "已逐区读取全部指标语义；源文案仅为设计意图，真实数值与最终渲染仍未核验。单指标块的文案候选用 textFields 选择 title/purpose，系统逐字使用源指标名称/含义；多指标命名不在本批自动对齐范围。图形调整须先读取单块方案。");
        // 整批读取用于判断与证据，不在正文重复展开清单；已有区域浏览入口负责按需查看。
        return new Output("读取所选区域的完整指标依据", List.copyOf(rows), improvementProducts(), observation, Map.of("blocks", inputs), null, List.copyOf(references));
      }
      if (call.request() != null) requirePage(call.request());
      if (call.input().containsKey("handle")) {
        var known = requireHandle(call.input().get("handle"));
        var detailRequest = new EasyVObjectReadService.Request(context.executionId(), context.datasetVersionSetId(),
            known.reference().objectKey(), known.reference().objectId(), null, List.of(), List.of(), 1, 0);
        var detail = objects.readDuringExecution(context, scope, detailRequest);
        var fresh = detail.page().rows().getFirst();
        if (!fresh.reference().equals(known.reference())) throw new BackendException("OBJECT_VERSION_MISMATCH", "工具对象引用与当前冻结版本不一致。");
        requireSelected(fresh);
        handles.put((String) call.input().get("handle"), fresh);
        if (call.tool().equals("read_object")) return readOutput(id, call, detail);
      }
      if (call.tool().equals("assess_scheme")) {
        var result = assessments.assessDuringExecution(context, scope, call.selection());
        if (!call.selection().equals(result.selection()) || !context.ontology().versionId().equals(result.ontologyVersionId())
            || !versions.equals(result.productVersionIds())) throw new BackendException("OBJECT_VERSION_MISMATCH", "评估输出与执行冻结输入不一致。");
        var audit = json.map(json.write(result));
        List<Map<String, Object>> rows = new ArrayList<>();
        if (result.comparison() == null) rows.add(Map.of("status", result.status(), "reason", result.reason(), "assessmentId", result.assessmentId()));
        else {
          rows.add(assessmentRow("current", result.comparison().current(), result));
          result.comparison().candidates().forEach(candidate -> rows.add(assessmentRow("candidate", candidate, result)));
        }
        Map<String, Object> observation = Map.of("id", id, "tool", call.tool(), "label", "区域方案适配评估", "totalRows", rows.size(), "rows", rows.stream().limit(EasyVSemanticAgent.EVIDENCE_ROW_CAP).toList(),
            "candidateSetComplete", rows.size() <= EasyVSemanticAgent.EVIDENCE_ROW_CAP, "calibration", "heuristic_pending_real_data_calibration");
        var products = new LinkedHashSet<>(List.of("easyv-ai-application", "easyv-prototype-layout", "easyv-prototype-block", "easyv-prototype-component"));
        if (versions.containsKey("easyv-scheme-library")) products.add("easyv-scheme-library");
        return new Output("区域方案适配评估", List.copyOf(rows), products, observation, audit,
            Map.of("type", "scheme-comparison", "title", "区域方案比较", "role", "primary", "result", audit), List.of(call.selection().reference()));
      }
      if (call.tool().equals("inspect_block_improvement")) {
        var result = assessments.inspectImprovementDuringExecution(context, scope, call.selection());
        if (!call.selection().equals(result.selection()) || !versions.equals(result.productVersionIds())
            || !context.ontology().versionId().equals(result.ontologyVersionId()))
          throw new BackendException("OBJECT_VERSION_MISMATCH", "改造输入与执行冻结版本不一致。");
        improvementContexts.put(call.selection().reference(), result);
        var rows = result.block().metrics().stream().map(metric -> {
          Map<String,Object> values = new LinkedHashMap<>();
          values.put("componentId", metric.componentId()); values.put("metricId", metric.metricId());
          values.put("name", metric.name()); values.put("description", metric.description());
          values.put("insight", metric.insight()); values.put("unit", metric.unit());
          values.put("aggregationRule", metric.aggregationRule()); values.put("chartFamily", metric.chartFamily());
          return Collections.unmodifiableMap(values);
        }).toList();
        var observation = new LinkedHashMap<String,Object>();
        observation.put("id", id); observation.put("tool", call.tool()); observation.put("label", "读取块内改造依据");
        observation.put("rows", rows); observation.put("block", result.block()); observation.put("chartTypes", result.chartTypes());
        observation.put("notice", "源文案是设计意图；还未核验真实字段、维度、数值分布与最终渲染。只可提出建议，不执行写入。");
        var tableRows = result.block().metrics().stream().map(metric -> List.of(display(metric.name()), display(metric.description()),
            display(metric.unit()), chartLabel(result, metric.chartFamily()))).toList();
        return new Output("读取块内改造依据", rows, improvementProducts(), observation, json.map(json.write(result)),
            Map.of("type", "table", "title", result.block().title() + " · 当前内容", "role", "supporting", "columns", List.of("指标", "业务含义", "单位", "当前图形"), "rows", tableRows), result.references());
      }
      if (call.tool().equals("preview_block_improvement")) {
        var inspected = improvementContexts.get(call.selection().reference());
        var proposal = improvementProposal(call.input(), inspected);
        var preview = BlockImprovement.preview(inspected.block(), proposal, inspected.chartTypes().keySet());
        var rows = preview.changes().stream().map(change -> Map.<String,Object>of("name", change.name(), "beforeChart", chartLabel(inspected, change.beforeChart()),
            "afterChart", chartLabel(inspected, change.afterChart()), "beforeSlot", change.beforeSlot(), "afterSlot", change.afterSlot(), "reason", change.reason())).toList();
        var proposalTitle = (rows.isEmpty() ? "文案调整提案" : "重组提案") + "（尚未应用）";
        var label = "块内" + proposalTitle;
        var audit = Map.<String,Object>of("input", json.map(json.write(inspected)), "proposal", json.map(json.write(proposal)), "preview", json.map(json.write(preview)));
        var observation = Map.<String,Object>of("id", id, "tool", call.tool(), "label", label, "rows", rows,
            "preview", preview, "judgmentSource", "model_recommendation", "applied", false);
        List<List<String>> tableRows = new ArrayList<>(preview.changes().stream().map(change -> List.of(change.name(), chartLabel(inspected, change.beforeChart()),
            chartLabel(inspected, change.afterChart()), placementLabel(inspected, preview, change), change.reason())).toList());
        if (preview.textChange() != null) {
          var text = preview.textChange();
          if (!text.beforeTitle().equals(text.afterTitle())) tableRows.add(List.of("模块标题", text.beforeTitle(), text.afterTitle(), "保持当前图形与位置", proposal.diagnosis().themeFit()));
          if (!text.beforePurpose().equals(text.afterPurpose())) tableRows.add(List.of("模块用途", text.beforePurpose(), text.afterPurpose(), "保持当前图形与位置", proposal.diagnosis().themeFit()));
        }
        return new Output(label, rows, improvementProducts(), observation, audit,
            Map.of("type", "table", "title", preview.title() + " · " + proposalTitle, "role", "primary",
                "columns", List.of("内容", "调整前", "调整后", "位置", "依据"), "rows", tableRows), inspected.references());
      }
      return readOutput(id, call, objects.readDuringExecution(context, scope, call.request()));
    }

    private void requireSelected(ObjectQueryPort.Row row) {
      if (selectedObjects.isEmpty()) return;
      var query = new ObjectQueryPort.Query(row.reference().objectKey(), List.of(), List.of(), 1, 0);
      var constraints = (selectedObjects.size() == 1 ? selections.constrain(query, selected) : selections.constrain(query, selectedObjects)).filters();
      for (var filter : constraints) if (!filter.values().contains(String.valueOf(row.properties().get(filter.member())))) {
        throw new BackendException("OBJECT_SCOPE_FORBIDDEN", "工具对象超出用户所选对象的分析范围。");
      }
    }

    private Output readOutput(String id, Prepared call, EasyVObjectReadService.Result result) {
      if (!context.executionId().equals(result.executionId()) || !context.datasetVersionSetId().equals(result.datasetVersionSetId())
          || !context.ontology().versionId().equals(result.ontologyVersionId())) throw new BackendException("OBJECT_VERSION_MISMATCH", "工具返回的执行、冻结集合或本体不一致。");
      var rows = result.page().rows().stream().map(row -> {
        requireSelected(row);
        Map<String, Object> values = new LinkedHashMap<>(row.properties());
        values.put("handle", register(row)); values.put("objectId", row.reference().objectId());
        return Collections.unmodifiableMap(values);
      }).toList();
      if (!result.page().hasMore() && (call.tool().equals("query_objects") || call.tool().equals("traverse_objects"))) {
        terminalPages.add(new TerminalPage(call.request(), result.page().offset() + rows.size()));
      }
      if (call.tool().equals("query_objects") || call.tool().equals("traverse_objects")) completedPages.add(new TerminalPage(call.request(), result.page().offset() + rows.size()));
      String label = result.objectType().label() + (call.tool().equals("traverse_objects") ? " · 关联对象" : " · 对象读取");
      Map<String, Object> observation = new LinkedHashMap<>();
      observation.put("id", id); observation.put("tool", call.tool()); observation.put("label", label);
      observation.put("rows", rows); observation.put("hasMore", result.page().hasMore());
      observation.put("offset", result.page().offset()); observation.put("returnedRows", rows.size());
      observation.put("objectType", result.objectType());
      // 回答核对跨记录关联时复用正式本体关系，不让模型自行推断连接字段。
      observation.put("relationships", semantic.require(result.page().objectKey()).links());
      observation.put("textFields", semantic.require(result.page().objectKey()).properties().stream()
          .filter(com.dip3.ontologyagent.semantic.api.OntologyProperty::detailOnly)
          .map(com.dip3.ontologyagent.semantic.api.OntologyProperty::key).toList());
      if (result.structure() != null) observation.put("structureStatus", result.structure().status());
      List<QueryIntent.Filter> filters = call.request().filters();
      if (call.tool().equals("traverse_objects")) {
        var link = semantic.require(call.request().objectKey()).requireLink(call.request().relation());
        var source = requireHandle(call.input().get("handle"));
        filters = new ArrayList<>(filters);
        filters.add(new QueryIntent.Filter(link.targetProperty(), QueryIntent.Operator.EQUALS, List.of(String.valueOf(source.properties().get(link.sourceProperty())))));
      } else if (call.request().objectId() != null) {
        filters = List.of(new QueryIntent.Filter(semantic.require(result.page().objectKey()).primaryKey().key(), QueryIntent.Operator.EQUALS, List.of(call.request().objectId())));
      }
      String browserTitle = "浏览" + result.objectType().label();
      if (result.page().rows().size() == 1) {
        var values = result.page().rows().getFirst().properties();
        browserTitle = result.objectType().properties().stream().filter(EasyVObjectReadService.PropertyView::title)
            .filter(property -> !property.identifier()).map(property -> values.get(property.key()))
            .filter(value -> value instanceof String name && !name.isBlank()).map(String::valueOf)
            .findFirst().map(name -> name + " · " + result.objectType().label()).orElse(browserTitle);
      }
      Map<String, Object> block = Map.of("type", "object-browser", "title", browserTitle, "role", "supporting",
          "datasetVersionSetId", context.datasetVersionSetId(), "objectKey", result.page().objectKey(), "filters", filters,
          "scopeDescription", "工具读取的冻结对象范围，分页结果不代表全集。");
      return new Output(label, rows, Set.of("easyv-ai-application", "easyv-prototype-layout", "easyv-prototype-block", "easyv-prototype-component",
              "easyv-pipeline-node", "easyv-generation-feedback", "easyv-forge-task"),
          Collections.unmodifiableMap(observation), json.map(json.write(result)), block, result.page().rows().stream().map(ObjectQueryPort.Row::reference).toList());
    }

    private String register(ObjectQueryPort.Row row) {
      requireObject(row.reference().objectKey());
      if (!Objects.equals(versions.get(semantic.require(row.reference().objectKey()).productKey()), row.reference().productVersionId())) throw new BackendException("OBJECT_VERSION_MISMATCH", "对象句柄来自其他产品版本。");
      String handle = byReference.computeIfAbsent(row.reference(), ignored -> "o" + nextHandle++);
      handles.put(handle, row);
      return handle;
    }
  }

  @SuppressWarnings("unchecked")
  public static List<Map<String, Object>> readTrace(Object raw) {
    if (raw == null) return List.of(); // 已发布的历史指标计划没有工具轨迹。
    if (!(raw instanceof List<?> list) || list.isEmpty() || list.size() > EasyVSemanticAgent.MAX_TOOL_CALLS) throw traceInvalid();
    List<Map<String, Object>> out = new ArrayList<>();
    for (int i = 0; i < list.size(); i++) {
      if (!(list.get(i) instanceof Map<?, ?> item) || !item.keySet().equals(Set.of("id", "tool", "label", "input", "references"))
          || !("q" + (i + 1)).equals(item.get("id"))
          || !(item.get("tool") instanceof String tool) || EasyVToolCatalog.REGISTRY.find(tool).isEmpty()
          || !(item.get("label") instanceof String label) || label.isBlank() || !(item.get("input") instanceof Map<?, ?>)
          || !(item.get("references") instanceof List<?> refs) || refs.size() > 50) throw traceInvalid();
      for (Object rawRef : refs) {
        try {
          var ref = JSON.convertValue(rawRef, ObjectQueryPort.Reference.class);
          if (!OBJECTS.contains(ref.objectKey()) || ref.objectId() == null || ref.objectId().isBlank()
              || ref.productVersionId() == null || ref.productVersionId().isBlank()) throw traceInvalid();
        } catch (IllegalArgumentException error) { throw traceInvalid(); }
      }
      out.add((Map<String, Object>) item);
    }
    return List.copyOf(out);
  }
  private static BackendException traceInvalid() { return new BackendException("FOLLOW_UP_CONTEXT_INVALID", "历史工具轨迹或对象引用无效。"); }

  private static Map<String, Object> assessmentRow(String kind, com.dip3.ontologyagent.easyv.internal.domain.SchemeAdaptation.Assessment assessment, EasyVSchemeAssessmentService.Result result) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("kind", kind); row.put("schemeId", assessment.schemeId()); row.put("status", assessment.status());
    row.put("score", assessment.score()); row.put("findings", assessment.findings().stream().map(item -> item.code() + ": " + item.message()).toList().toString());
    row.put("ruleVersion", result.comparison().rules().version()); row.put("assessmentId", result.assessmentId());
    return Collections.unmodifiableMap(row);
  }
  private static BlockImprovement.Proposal improvementProposal(Map<String,Object> input) {
    if (input.get("schemeId") != null) text(input.get("schemeId"));
    if (input.get("title") != null) text(input.get("title"));
    if (input.get("purpose") != null) text(input.get("purpose"));
    if (!(input.get("choices") instanceof List<?> choices) || choices.size() > 7
        || choices.stream().anyMatch(item -> !(item instanceof Map<?,?> map) || !map.keySet().equals(Set.of("componentId", "chartFamily", "slotIndex", "reason")))
        || !(input.get("diagnosis") instanceof Map<?,?> diagnosis) || !diagnosis.keySet().equals(Set.of("themeFit", "metricChartFit", "composition"))
        || !(input.get("limitations") instanceof List<?> limitations) || limitations.size() > 10
        || limitations.stream().anyMatch(item -> !(item instanceof String))) throw invalid("改造提案必须包含完整且受控的变化、诊断和信息缺口");
    for (var item : choices) {
      var choice = (Map<?,?>) item;
      text(choice.get("componentId")); text(choice.get("chartFamily")); text(choice.get("reason"));
      number(choice.get("slotIndex"), -1, 0, 6);
      if (choice.get("slotIndex") == null) throw invalid("改造提案缺少明确的目标槽位");
    }
    diagnosis.values().forEach(EasyVAgentTools::text);
    var values = new LinkedHashMap<>(input); values.remove("handle");
    try { return JSON.convertValue(values, BlockImprovement.Proposal.class); }
    catch (IllegalArgumentException failure) { throw invalid("改造提案结构无效"); }
  }
  private static Set<String> improvementProducts() {
    return Set.of("easyv-ai-application", "easyv-prototype-layout", "easyv-prototype-block", "easyv-prototype-component", "easyv-scheme-library");
  }
  private static String display(String text) { return text == null || text.isBlank() ? "未保存" : text; }
  private static String chartLabel(EasyVSchemeAssessmentService.ImprovementContext input, String family) {
    return input.chartTypes().getOrDefault(family, "未识别的图形");
  }
  private static String placementLabel(EasyVSchemeAssessmentService.ImprovementContext source, BlockImprovement.Preview preview, BlockImprovement.Change change) {
    var assignment = preview.placement().assignments().stream().filter(item -> item.componentId().equals(change.componentId())).findFirst().orElseThrow();
    var bounds = source.block().input().bounds();
    var rect = assignment.bounds();
    double y = (rect.y() + rect.height() / 2 - bounds.y()) / bounds.height();
    double x = (rect.x() + rect.width() / 2 - bounds.x()) / bounds.width();
    String vertical = y < .4 ? "上部" : y > .6 ? "下部" : "中部";
    String horizontal = rect.width() / bounds.width() > .75 ? "通栏" : x < .4 ? "左侧" : x > .6 ? "右侧" : "居中";
    var scheme = source.block().schemes().stream().filter(item -> item.schemeId().equals(preview.placement().schemeId())).findFirst().orElseThrow();
    String role = switch (scheme.slots().get(assignment.slotIndex()).role()) { case "main" -> "主图"; case "summary" -> "概览"; default -> "明细"; };
    return vertical + horizontal + " · " + role;
  }
  private static <T> List<T> decode(Object raw, Class<T> type, int max) {
    if (raw == null) return List.of();
    if (!(raw instanceof List<?> items) || items.size() > max) throw invalid("工具过滤或排序数量超过限制");
    Set<String> fields = type == QueryIntent.Filter.class ? Set.of("member", "operator", "values") : Set.of("member", "direction");
    if (items.stream().anyMatch(item -> !(item instanceof Map<?, ?> map) || !map.keySet().equals(fields)
        || map.values().stream().anyMatch(Objects::isNull))) throw invalid("工具过滤或排序必须包含完整的声明字段");
    try { return items.stream().map(item -> JSON.convertValue(item, type)).toList(); }
    catch (IllegalArgumentException error) { throw invalid("工具过滤或排序结构无效"); }
  }
  private static int number(Object raw, int fallback, int min, int max) {
    if (raw == null) return fallback;
    if (!(raw instanceof Number n) || n.doubleValue() != n.intValue() || n.intValue() < min || n.intValue() > max) throw invalid("工具分页参数无效");
    return n.intValue();
  }
  private static String text(Object raw) {
    if (!(raw instanceof String s) || s.isBlank()) throw invalid("工具缺少必填字符串");
    return s;
  }
  private static void requireObject(String key) { if (!OBJECTS.contains(key)) throw invalid("不支持对象 " + key); }
  private static BackendException invalid(String message) { return new BackendException("EASYV_PLAN_INVALID", message + "。"); }
}
