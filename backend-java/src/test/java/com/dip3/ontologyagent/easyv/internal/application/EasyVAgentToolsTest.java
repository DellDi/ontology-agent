package com.dip3.ontologyagent.easyv.internal.application;

import com.dip3.ontologyagent.prompt.api.PromptCatalog;
import com.dip3.ontologyagent.easyv.internal.domain.EasyVAnalysisTemplates;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.dip3.ontologyagent.agent.AgentTurn;
import com.dip3.ontologyagent.auth.*;
import com.dip3.ontologyagent.capability.api.*;
import com.dip3.ontologyagent.ontology.OntologyCatalog;
import com.dip3.ontologyagent.semantic.api.*;
import com.dip3.ontologyagent.support.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class EasyVAgentToolsTest {
  private static final String LAYOUT = "easyv-prototype-layout", BLOCK = "easyv-prototype-block", COMPONENT = "easyv-prototype-component";
  private static final ResolvedScopeSnapshot ALL = new ResolvedScopeSnapshot("easyv", 2, Map.of("userId", "7", "accessMode", "all"));
  private final EasyVObjectReadService objects = mock(EasyVObjectReadService.class);
  private final EasyVSchemeAssessmentService assessments = mock(EasyVSchemeAssessmentService.class);
  private final EasyVScopeResolver scopes = mock(EasyVScopeResolver.class);
  private final SemanticModel model = SemanticModel.discover();
  private final Map<String, String> versions = Map.of("easyv-ai-application", "apps-old", LAYOUT, "layouts-old", BLOCK, "blocks-old", COMPONENT, "components-old", "easyv-scheme-library", "schemes-old");
  private final AuthSession principal = new AuthSession("auth", "7", "用户", new AccessScope("org", List.of(), List.of(), List.of()), Instant.MAX);
  private final CapabilityExecutionContext context = new CapabilityExecutionContext(principal,
      new AgentTurn("java-initial-v1", "session", "比较方案", null, null, Map.of(), Map.of(), Instant.now()),
      "execution-old", new OntologyCatalog("ontology-old", "1", List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of()), "set-old", "trace", "worker");
  private final SqlTemplateQueryPort templateQueries = mock(SqlTemplateQueryPort.class);
  private final PromptCatalog prompts = mock(PromptCatalog.class);
  private EasyVAgentTools tools;

  @BeforeEach void setup() {
    tools = new EasyVAgentTools(objects, assessments, new EasyVObjectSelectionService(null, null, null, model),
        scopes, model, new JsonCodec(), templateQueries, prompts);
    when(scopes.executionPrincipal(principal)).thenReturn(principal);
    when(scopes.resolveScope(principal)).thenReturn(ALL);
  }

  @Test void queryCatalogHonorsFrozenAvailabilityAndAdministratorOnlyAudit() {
    var old = tools.open(context, ALL, versions, null, List.of());
    assertTrue(old.canQuery(LAYOUT));
    assertFalse(old.canQuery("easyv-chart-type"));
    var expanded = new HashMap<>(versions);
    expanded.put("easyv-chart-type", "chart-v1");
    expanded.put("easyv-config-audit", "audit-v1");
    assertTrue(tools.open(context, ALL, expanded, null, List.of()).canQuery("easyv-config-audit"));
    var scoped = new ResolvedScopeSnapshot("easyv", 2, Map.of("userId", "7", "accessMode", "scoped", "easyvUserId", "16"));
    when(scopes.resolveScope(principal)).thenReturn(scoped);
    var analyst = tools.open(context, scoped, expanded, null, List.of());
    assertTrue(analyst.canQuery("easyv-chart-type"));
    assertFalse(analyst.canQuery("easyv-config-audit"));
  }

  @Test void batchScopeRejectsForeignRowsAndRequiresContinuousCompleteRegionCoverage() {
    var screens = List.of(row(LAYOUT, "1", Map.of("appId", "1")), row(LAYOUT, "2", Map.of("appId", "2")), row(LAYOUT, "3", Map.of("appId", "3")));
    var run = tools.openBatch(context, ALL, versions, screens, List.of());
    assertEquals(4, run.batchInputs().size());
    assertEquals(List.of("1", "2", "3"), run.batchInputs().getLast().request().filters().getFirst().values());
    code("EASYV_REVIEW_INCOMPLETE", run::requireBatchCoverage);
    var foreign = row(BLOCK, "4:b", Map.of("appId", "4", "blockKey", "4:b"));
    when(objects.readDuringExecution(eq(context), eq(ALL), any())).thenReturn(result(BLOCK, foreign, false));
    code("OBJECT_SCOPE_FORBIDDEN", () -> run.execute("q1", run.prepare("query_objects", Map.of("objectKey", BLOCK))));
    var included = row(BLOCK, "2:b", Map.of("appId", "2", "blockKey", "2:b"));
    when(objects.readDuringExecution(eq(context), eq(ALL), any())).thenReturn(result(BLOCK, included, true));
    run.execute("q2", run.prepare("query_objects", Map.of("objectKey", BLOCK)));
    code("EASYV_REVIEW_INCOMPLETE", run::requireBatchCoverage);
    when(objects.readDuringExecution(eq(context), eq(ALL), any())).thenAnswer(call -> {
      EasyVObjectReadService.Request request = call.getArgument(2);
      return new EasyVObjectReadService.Result(context.executionId(), context.datasetVersionSetId(), "ontology-old",
          new ObjectQueryPort.Page(BLOCK, List.of(), request.limit(), request.offset(), false), null,
          new EasyVObjectReadService.ObjectTypeView(BLOCK, "区域", List.of(), List.of()), Map.of(), null, null, Map.of());
    });
    run.execute("q3", run.prepare("query_objects", Map.of("objectKey", BLOCK, "offset", 50)));
    code("EASYV_REVIEW_INCOMPLETE", run::requireBatchCoverage);
    run.execute("q4", run.prepare("query_objects", Map.of("objectKey", BLOCK, "offset", 1)));
    code("EASYV_REVIEW_INCOMPLETE", run::requireBatchCoverage);
    assertTrue(run.batchInspection().isPresent());
    assertEquals(List.of("1", "2", "3"), run.constrainBatch(new QueryIntent(BLOCK, List.of("count"), List.of(), List.of(), null, null, List.of(), 10)).filters().getFirst().values());
  }

  @Test void batchInspectionReadsEveryRegionsMetricsBeforeReviewCanFinishAndKeepsProposalContext() throws Exception {
    var fixture = assessmentFixture();
    var screens = List.of(row(LAYOUT, "1", Map.of("appId", "1", "pageTitle", "水利")), row(LAYOUT, "2", Map.of("appId", "2", "pageTitle", "医疗")));
    var blocks = List.of(row(BLOCK, "1:b", Map.of("appId", "1", "blockKey", "1:b")), row(BLOCK, "2:b", Map.of("appId", "2", "blockKey", "2:b")));
    var run = tools.openBatch(context, ALL, versions, screens, List.of());
    when(objects.readDuringExecution(eq(context), eq(ALL), any())).thenAnswer(call -> {
      EasyVObjectReadService.Request req = call.getArgument(2);
      var rows = req.objectId() == null ? blocks : blocks.stream().filter(block -> block.reference().objectId().equals(req.objectId())).toList();
      return new EasyVObjectReadService.Result(context.executionId(), context.datasetVersionSetId(), "ontology-old",
          new ObjectQueryPort.Page(BLOCK, rows, req.limit(), req.offset(), false), null,
          new EasyVObjectReadService.ObjectTypeView(BLOCK, "区域", List.of(), List.of()), Map.of(), null, null, Map.of());
    });
    run.execute("q1", run.prepare("query_objects", Map.of("objectKey", BLOCK)));
    code("EASYV_REVIEW_INCOMPLETE", run::requireBatchCoverage);
    when(assessments.inspectImprovementDuringExecution(eq(context), eq(ALL), any())).thenAnswer(call -> {
      ObjectSelection selection = call.getArgument(2);
      var data = new com.dip3.ontologyagent.easyv.internal.domain.BlockImprovement.Context("门诊效率", "观察每日接诊变化",
          List.of(new com.dip3.ontologyagent.easyv.internal.domain.BlockImprovement.Metric("c", "m", "门诊量", "每日接诊人次", null, "人次", "按日求和", "bar")),
          fixture.comparison().input(), fixture.candidateInputs());
      return new EasyVSchemeAssessmentService.ImprovementContext(selection, "ontology-old", versions, "assessment", data, Map.of("bar", "柱状图"), List.of(selection.reference()));
    });
    var inspection = run.batchInspection().orElseThrow();
    assertEquals(List.of("o1", "o2"), inspection.input().get("handles"));
    var output = run.execute("q2", inspection);
    assertEquals(List.of("水利", "医疗"), output.rows().stream().map(row -> row.get("pageTitle")).toList());
    assertEquals(2, ((List<?>) output.audit().get("blocks")).size());
    assertNull(output.renderBlock());
    assertEquals("门诊量", ((Map<?, ?>) ((List<?>) output.rows().getFirst().get("metrics")).getFirst()).get("name"));
    assertDoesNotThrow(run::requireBatchCoverage);
    assertTrue(run.batchInspection().isEmpty());
    var proposal = Map.<String,Object>of("handle", "o2", "textFields", List.of("title", "purpose"));
    var candidate = run.execute("q3", run.prepare("preview_block_improvement", proposal));
    assertEquals("块内文案调整提案（尚未应用）", candidate.label());
    assertEquals(candidate.label(), candidate.observation().get("label"));
    assertEquals("门诊效率 · 文案调整提案（尚未应用）", candidate.renderBlock().get("title"));
    var normalized = (Map<?, ?>) candidate.audit().get("proposal");
    assertEquals("门诊量", normalized.get("title"));
    assertEquals("每日接诊人次", normalized.get("purpose"));
    assertTrue(((Map<?, ?>) normalized.get("diagnosis")).get("themeFit").toString().contains("不判定"));
    code("EASYV_PLAN_INVALID", () -> run.prepare("preview_block_improvement", Map.of("handle", "o2", "textFields", List.of("title"), "title", "自拟内容")));
    code("EASYV_PLAN_INVALID", () -> run.prepare("preview_block_improvement", Map.of("handle", "o2", "textFields", List.of("title"),
        "diagnosis", Map.of("themeFit", "缺少预警阈值所以不能预警"))));
    code("EASYV_PLAN_INVALID", () -> run.prepare("preview_block_improvement", Map.of("handle", "o2", "title", "任意内容", "choices", List.of(),
        "diagnosis", Map.of("themeFit", "已确认缺少能力", "metricChartFit", "保持图形", "composition", "保持位置"), "limitations", List.of())));
    code("EASYV_PLAN_INVALID", () -> run.prepare("preview_block_improvement", Map.of("handle", "o2", "textFields", List.of("title", "title"))));
    code("EASYV_PLAN_INVALID", () -> run.prepare("inspect_block_improvement", Map.of("handles", List.of("o1", "o1"))));
    code("EASYV_PLAN_INVALID", () -> run.prepare("inspect_block_improvement", Map.of("handles", List.of("o1"), "handle", "o1")));
    when(objects.readDuringExecution(eq(context), eq(ALL), any())).thenThrow(new BackendException("OBJECT_SCOPE_FORBIDDEN", "授权已撤回"));
    code("OBJECT_SCOPE_FORBIDDEN", () -> run.execute("q3", inspection));
  }

  @Test void improvementRequiresInspectedEvidenceThenReturnsNamedProposalAndFullAudit() throws Exception {
    var fixture = assessmentFixture();
    var block = row(BLOCK, "1:b", Map.of("appId", "1", "blockKey", "1:b"));
    var run = tools.open(context, ALL, versions, block, List.of());
    var input = improvementInput();
    code("EASYV_PLAN_INVALID", () -> run.prepare("preview_block_improvement", input));
    when(objects.readDuringExecution(eq(context), eq(ALL), any())).thenReturn(result(BLOCK, block, false));
    var binding = fixture.comparison().input().metrics().getFirst();
    var component = row(COMPONENT, "1:c", Map.of("appId", "1", "blockKey", "1:b"));
    var data = new com.dip3.ontologyagent.easyv.internal.domain.BlockImprovement.Context("门诊效率", "观察每日接诊变化",
        List.of(new com.dip3.ontologyagent.easyv.internal.domain.BlockImprovement.Metric(binding.componentId(), binding.metricId(),
            "门诊量", "每日接诊人次", null, "人次", "按日求和", binding.chartFamily())), fixture.comparison().input(), fixture.candidateInputs());
    var inspected = new EasyVSchemeAssessmentService.ImprovementContext(fixture.selection(), "ontology-old", versions,
        fixture.assessmentId(), data, model.require(COMPONENT).requireProperty("chartFamily").valueLabels(), List.of(block.reference(), component.reference()));
    when(assessments.inspectImprovementDuringExecution(eq(context), eq(ALL), any())).thenReturn(inspected);
    var read = run.execute("q1", run.prepare("inspect_block_improvement", Map.of("handle", "selected")));
    assertEquals("table", read.renderBlock().get("type"));
    assertEquals("门诊量", read.rows().getFirst().get("name"));
    var infeasible = new LinkedHashMap<>(input);
    infeasible.put("choices", List.of(Map.of("componentId", "c", "chartFamily", "single-value-metric", "slotIndex", 0, "reason", "突出数值")));
    var invalidPlan = assertThrows(BackendException.class, () -> run.prepare("preview_block_improvement", infeasible));
    assertEquals("EASYV_PLAN_INVALID", invalidPlan.code());
    assertEquals("BLOCK_IMPROVEMENT_INFEASIBLE", ((BackendException) invalidPlan.getCause()).code());
    var displayNames = new LinkedHashMap<>(input);
    displayNames.put("choices", List.of(Map.of("componentId", "c", "chartFamily", "折线图", "slotIndex", 0, "reason", "观察日期变化")));
    code("EASYV_PLAN_INVALID", () -> run.prepare("preview_block_improvement", displayNames));
    var proposed = run.execute("q2", run.prepare("preview_block_improvement", input));
    assertEquals(false, proposed.observation().get("applied"));
    assertEquals("门诊效率 · 重组提案（尚未应用）", proposed.renderBlock().get("title"));
    assertEquals(List.of("门诊量", "柱状图", "折线图", "中部通栏 · 主图", "观察日期变化"), ((List<?>) proposed.renderBlock().get("rows")).getFirst());
    assertEquals(inspected.references(), proposed.references());
    assertEquals("proposal", ((Map<?,?>) proposed.audit().get("preview")).get("status"));
    assertEquals(versions, ((Map<?,?>) proposed.audit().get("input")).get("productVersionIds"));
    var injected = new LinkedHashMap<>(input); injected.put("apply", true);
    code("EASYV_PLAN_INVALID", () -> run.prepare("preview_block_improvement", injected));
    var unknown = new LinkedHashMap<>(input);
    unknown.put("choices", List.of(Map.of("componentId", "c", "chartFamily", "line", "slotIndex", 0, "reason", "调整", "metricId", "invented")));
    code("EASYV_PLAN_INVALID", () -> run.prepare("preview_block_improvement", unknown));
    var restored = tools.open(context, ALL, versions, block, List.of());
    code("EASYV_PLAN_INVALID", () -> restored.prepare("preview_block_improvement", input));
  }

  @Test void improvementCannotRestoreAnOutdatedInspectionOrBypassCurrentAuthorization() throws Exception {
    var fixture = assessmentFixture();
    var block = row(BLOCK, "1:b", Map.of("appId", "1", "blockKey", "1:b"));
    var run = tools.open(context, ALL, versions, block, List.of());
    when(objects.readDuringExecution(eq(context), eq(ALL), any())).thenReturn(result(BLOCK, block, false));
    var wrong = new EasyVSchemeAssessmentService.ImprovementContext(fixture.selection(), "ontology-new", versions,
        "assessment", null, Map.of(), List.of());
    when(assessments.inspectImprovementDuringExecution(eq(context), eq(ALL), any())).thenReturn(wrong);
    code("OBJECT_VERSION_MISMATCH", () -> run.execute("q1", run.prepare("inspect_block_improvement", Map.of("handle", "selected"))));
    code("EASYV_PLAN_INVALID", () -> run.prepare("preview_block_improvement", improvementInput()));
    reset(assessments);
    when(objects.readDuringExecution(eq(context), eq(ALL), any())).thenThrow(new BackendException("OBJECT_SCOPE_FORBIDDEN", "范围失效"));
    code("OBJECT_SCOPE_FORBIDDEN", () -> run.execute("q2", run.prepare("inspect_block_improvement", Map.of("handle", "selected"))));
    verifyNoInteractions(assessments);
  }

  private Map<String,Object> improvementInput() {
    return Map.of("handle", "selected", "schemeId", "current", "choices", List.of(Map.of("componentId", "c", "chartFamily", "line", "slotIndex", 0, "reason", "观察日期变化")),
        "diagnosis", Map.of("themeFit", "服务门诊效率", "metricChartFit", "趋势应表达日期变化", "composition", "突出主要趋势"), "limitations", List.of());
  }

  @Test void listDetailRelationAndAssessmentUseOnlyReturnedHandlesAndFrozenContext() throws Exception {
    var run = tools.open(context, ALL, versions, null, List.of());
    var layout = row(LAYOUT, "1", Map.of("appId", "1"));
    var block = row(BLOCK, "1:b", Map.of("appId", "1", "blockKey", "1:b", "blockId", "b"));
    when(objects.readDuringExecution(eq(context), eq(ALL), any())).thenAnswer(call -> {
      EasyVObjectReadService.Request req = call.getArgument(2);
      return result(req.relation() == null ? LAYOUT : BLOCK, req.relation() == null ? layout : block, false);
    });
    var listed = run.execute("q1", run.prepare("query_objects", Map.of("objectKey", LAYOUT)));
    assertEquals("o1", listed.rows().getFirst().get("handle"));
    assertEquals(false, listed.observation().get("hasMore"));
    var related = run.execute("q2", run.prepare("traverse_objects", Map.of("handle", "o1", "relation", "blocks")));
    assertEquals("o2", related.rows().getFirst().get("handle"));
    assertEquals("1:b", related.references().getFirst().objectId());
    assertEquals("set-old", related.renderBlock().get("datasetVersionSetId"));
    when(objects.readDuringExecution(eq(context), eq(ALL), argThat(req -> "1:b".equals(req.objectId())))).thenReturn(result(BLOCK, block, false));
    var fixture = assessmentFixture();
    var assessment = new EasyVSchemeAssessmentService.Result(fixture.assessmentId(), fixture.selection(), fixture.ontologyVersionId(), versions,
        fixture.status(), fixture.reason(), fixture.geometry(), fixture.candidateInputs(), fixture.comparison());
    when(assessments.assessDuringExecution(eq(context), eq(ALL), eq(assessment.selection()))).thenReturn(assessment);
    var assessed = run.execute("q3", run.prepare("assess_scheme", Map.of("handle", "o2")));
    assertEquals("scheme-comparison", assessed.renderBlock().get("type"));
    assertEquals("primary", assessed.renderBlock().get("role"));
    assertEquals(assessment.comparison().current().score(), assessed.rows().getFirst().get("score"));
    assertEquals(true, assessed.observation().get("candidateSetComplete"));
    assertEquals(versions, assessed.audit().get("productVersionIds"));
    verify(objects, atLeastOnce()).readDuringExecution(eq(context), eq(ALL), argThat(req -> req.executionId().equals(context.executionId()) && req.datasetVersionSetId().equals(context.datasetVersionSetId())));
  }

  @Test void browserEntryUsesDeclaredBusinessTitleInsteadOfTechnicalReadLabels() {
    var item=row(LAYOUT,"private-layout",Map.of("headingFromDomain","季度经营复盘","appId","private-layout"));
    var source=result(LAYOUT,item,false);
    var type=new EasyVObjectReadService.ObjectTypeView(LAYOUT,"原型版式",List.of(
        new EasyVObjectReadService.PropertyView("headingFromDomain","大屏名称",OntologyProperty.Type.STRING,false,true,true,Map.of())),List.of());
    when(objects.readDuringExecution(eq(context),eq(ALL),any())).thenReturn(new EasyVObjectReadService.Result(
        source.executionId(),source.datasetVersionSetId(),source.ontologyVersionId(),source.page(),source.structure(),type,Map.of(),null,null,Map.of()));
    var run=tools.open(context,ALL,versions,null,List.of());
    var output=run.execute("q1",run.prepare("query_objects",Map.of("objectKey",LAYOUT)));
    assertEquals("季度经营复盘 · 原型版式",output.renderBlock().get("title"));
    assertFalse(output.renderBlock().get("title").toString().contains("private-layout"));
  }

  @Test void textFieldsUseExistingOntologyDetailBoundaryAndExcludeClassificationCodes() {
    var withNodes = new LinkedHashMap<>(versions);
    withNodes.put("easyv-pipeline-node", "nodes-old");
    var run = tools.open(context, ALL, withNodes, null, List.of());
    var node = new ObjectQueryPort.Row(new ObjectQueryPort.Reference("easyv-quality-node", "9", "nodes-old"),
        Map.of("nodeId", "9", "appId", "1", "audienceType", "operational", "coreIntent", "面向运维监控人员"));
    when(objects.readDuringExecution(eq(context), eq(ALL), any())).thenReturn(result("easyv-quality-node", node, false));
    var output = run.execute("q1", run.prepare("query_objects", Map.of("objectKey", "easyv-quality-node")));
    var fields = (List<?>) output.observation().get("textFields");
    assertTrue(fields.contains("coreIntent"));
    assertTrue(fields.contains("themes"));
    assertFalse(fields.contains("audienceType"));
    assertFalse(fields.contains("industryCategory"));
    assertFalse(fields.contains("nodeId"));
  }

  @Test void relatedRecordEvidenceCarriesOnlyDeclaredOntologyConnections() {
    var withFeedback = new LinkedHashMap<>(versions);
    withFeedback.put("easyv-generation-feedback", "feedback-old");
    var row = new ObjectQueryPort.Row(new ObjectQueryPort.Reference("easyv-generation-feedback", "9", "feedback-old"),
        Map.of("operationId", "9", "appId", "1", "taskId", "task-1"));
    var run = tools.open(context, ALL, withFeedback, row, List.of());
    when(objects.readDuringExecution(eq(context), eq(ALL), any())).thenReturn(result("easyv-generation-feedback", row, false));
    var output = run.execute("q1", run.prepare("read_object", Map.of("handle", "selected")));
    assertEquals(model.require("easyv-generation-feedback").links(), output.observation().get("relationships"));
    var links = (List<?>) output.observation().get("relationships");
    assertTrue(links.contains(new OntologyLink("qualityNodes", "easyv-quality-node", "taskId", "taskId", OntologyLink.Cardinality.ONE_TO_MANY)));
    assertFalse(output.renderBlock().containsKey("relationships"));
  }

  @Test void strictInputsRejectForgedIdsVersionsHandlesAndRelationsBeforeFacts() {
    var run = tools.open(context, ALL, versions, null, List.of());
    for (var input : List.<Map<String, Object>>of(Map.of("objectKey", LAYOUT, "objectId", "invented"), Map.of("objectKey", LAYOUT, "productVersionId", "new"),
        Map.of("objectKey", LAYOUT, "filters", List.of(Map.of("member", "appId", "operator", "EQUALS", "values", List.of("1"), "sql", "select"))),
        Map.of("objectKey", LAYOUT, "limit", 51))) {
      code("EASYV_PLAN_INVALID", () -> run.prepare("query_objects", input));
    }
    code("EASYV_PLAN_INVALID", () -> run.prepare("read_object", Map.of("handle", "invented")));
    var selected = tools.open(context, ALL, versions, row(LAYOUT, "1", Map.of("appId", "1")), List.of());
    code("EASYV_PLAN_INVALID", () -> selected.prepare("traverse_objects", Map.of("handle", "selected", "relation", "sql")));
    code("EASYV_PLAN_INVALID", () -> selected.prepare("assess_scheme", Map.of("handle", "selected")));
    verifyNoInteractions(objects, assessments);
  }

  @Test void previousReferencesAreReauthorizedAndCannotEscapeSelectedBlock() {
    var selected = row(BLOCK, "1:b", Map.of("appId", "1", "blockKey", "1:b"));
    var other = row(BLOCK, "1:other", Map.of("appId", "1", "blockKey", "1:other"));
    var trace = List.of(Map.<String, Object>of("id", "q1", "tool", "query_objects", "label", "区域", "input", Map.of("objectKey", BLOCK), "references", List.of(other.reference())));
    var run = tools.open(context, ALL, versions, selected, trace);
    assertEquals(false, run.knownObjects().getLast().get("read"));
    assertEquals(new QueryIntent.Filter("blockKey", QueryIntent.Operator.EQUALS, List.of("1:b")), run.prepare("query_objects", Map.of("objectKey", COMPONENT)).request().filters().getFirst());
    when(objects.readDuringExecution(eq(context), eq(ALL), any())).thenReturn(result(BLOCK, other, false));
    code("OBJECT_SCOPE_FORBIDDEN", () -> run.execute("q1", run.prepare("read_object", Map.of("handle", "o1"))));
    verify(objects).readDuringExecution(eq(context), eq(ALL), argThat(req -> req.objectId().equals("1:other")));
  }

  @Test void invalidPresenceFiltersAndRawTextFiltersAreRejectedBeforeFacts() {
    var run = tools.open(context, ALL, versions, null, List.of());
    code("EASYV_PLAN_INVALID", () -> run.prepare("query_objects", Map.of("objectKey", BLOCK,
        "filters", List.of(Map.of("member", "blockId", "operator", "SET", "values", List.of("a", "b"))))));
    code("EASYV_PLAN_INVALID", () -> run.prepare("query_objects", Map.of("objectKey", "easyv-generation-feedback",
        "filters", List.of(Map.of("member", "userInput", "operator", "CONTAINS", "values", List.of("原文"))))));
    assertEquals(QueryIntent.Operator.EQUALS, run.prepare("query_objects", Map.of("objectKey", BLOCK,
        "filters", List.of(Map.of("member", "blockId", "operator", "EQUALS", "values", List.of("a", "b")))))
        .request().filters().getFirst().operator());
    verifyNoInteractions(objects);
  }

  @Test void invalidTimeNumberBooleanAndOperatorTypeFiltersAreRejectedAtPlanTime() {
    var run = tools.open(context, ALL, versions, null, List.of());
    BackendException bareDate = assertThrows(BackendException.class, () -> run.prepare("query_objects",
        Map.of("objectKey", "easyv-ai-application",
            "filters", List.of(Map.of("member", "createdAt", "operator", "GT", "values", List.of("2026-11-20"))))));
    assertEquals("EASYV_PLAN_INVALID", bareDate.code());
    assertTrue(bareDate.getMessage().contains("ISO-8601"));
    assertTrue(bareDate.getMessage().contains("+08:00"));
    code("EASYV_PLAN_INVALID", () -> run.prepare("query_objects", Map.of("objectKey", "easyv-ai-application",
        "filters", List.of(Map.of("member", "createdAt", "operator", "GTE", "values", List.of("2026-11-21T00:00:00"))))));
    code("EASYV_PLAN_INVALID", () -> run.prepare("query_objects", Map.of("objectKey", LAYOUT,
        "filters", List.of(Map.of("member", "blockCount", "operator", "GTE", "values", List.of("many"))))));
    code("EASYV_PLAN_INVALID", () -> run.prepare("query_objects", Map.of("objectKey", LAYOUT,
        "filters", List.of(Map.of("member", "layoutType", "operator", "GT", "values", List.of("a"))))));
    code("EASYV_PLAN_INVALID", () -> run.prepare("query_objects", Map.of("objectKey", LAYOUT,
        "filters", List.of(Map.of("member", "createdAt", "operator", "CONTAINS", "values", List.of("2026-11-20T00:00:00+08:00"))))));
    assertEquals(List.of("2026-11-21T00:00:00+08:00"), run.prepare("query_objects",
        Map.of("objectKey", "easyv-ai-application",
            "filters", List.of(Map.of("member", "createdAt", "operator", "GTE", "values", List.of("2026-11-21T00:00:00+08:00")))))
        .request().filters().getFirst().values());
    verifyNoInteractions(objects);
  }

  @Test void selectedApplicationConstrainsItsRelatedObjectsAndRejectsUndeclaredRelations() {
    var application = row("easyv-ai-application", "1", Map.of("appId", "1"));
    var run = tools.open(context, ALL, versions, application, List.of());
    assertEquals(new QueryIntent.Filter("appId", QueryIntent.Operator.EQUALS, List.of("1")),
        run.prepare("query_objects", Map.of("objectKey", COMPONENT)).request().filters().getFirst());
    assertEquals("appId", run.prepare("query_objects", Map.of("objectKey", "easyv-ai-application")).request().filters().getFirst().member());
    assertEquals("1", run.prepare("read_object", Map.of("handle", "selected")).request().objectId());
    code("EASYV_PLAN_INVALID", () -> run.prepare("traverse_objects", Map.of("handle", "selected", "relation", "components")));
    verifyNoInteractions(objects, assessments);
  }

  @Test void ordinaryFollowUpReauthorizesHistoricalIdentityInCurrentFrozenVersion() {
    var historical = new ObjectQueryPort.Reference(COMPONENT, "1:c", "components-previous");
    var trace = List.of(Map.<String, Object>of("id", "q1", "tool", "read_object", "label", "组件", "input", Map.of("handle", "o1"), "references", List.of(historical)));
    var run = tools.open(context, ALL, versions, null, trace);
    var current = row(COMPONENT, "1:c", Map.of("appId", "1", "blockKey", "1:b"));
    assertEquals(current.reference(), run.knownObjects().getFirst().get("reference"));
    assertEquals(false, run.knownObjects().getFirst().get("read"));
    when(objects.readDuringExecution(eq(context), eq(ALL), any())).thenReturn(result(COMPONENT, current, false));
    var output = run.execute("q1", run.prepare("read_object", Map.of("handle", "o1")));
    assertEquals(List.of(current.reference()), output.references());
    assertEquals(historical, ((List<?>) trace.getFirst().get("references")).getFirst());
    verify(objects).readDuringExecution(eq(context), eq(ALL), argThat(req -> req.objectId().equals("1:c") && req.datasetVersionSetId().equals("set-old")));
  }

  @Test void historicalIdentityDoesNotRestoreMissingOrUnauthorizedCurrentObject() {
    var historical = new ObjectQueryPort.Reference(COMPONENT, "1:c", "components-previous");
    var trace = List.of(Map.<String, Object>of("id", "q1", "tool", "read_object", "label", "组件", "input", Map.of("handle", "o1"), "references", List.of(historical)));
    var run = tools.open(context, ALL, versions, null, trace);
    when(objects.readDuringExecution(eq(context), eq(ALL), any()))
        .thenThrow(new BackendException("OBJECT_NOT_FOUND", "当前版本对象不存在或无权访问"));
    code("OBJECT_NOT_FOUND", () -> run.execute("q1", run.prepare("read_object", Map.of("handle", "o1"))));
    verifyNoInteractions(assessments);
  }

  @Test void runtimeScopeChangesAndReturnedVersionsFailWithoutMixingEvidence() {
    var run = tools.open(context, ALL, versions, null, List.of()); run.currentScope();
    var scoped = new ResolvedScopeSnapshot("easyv", 2, Map.of("userId", "7", "accessMode", "scoped", "easyvUserId", "16"));
    when(scopes.resolveScope(principal)).thenReturn(scoped);
    code("OBJECT_SCOPE_FORBIDDEN", run::currentScope);
    when(scopes.resolveScope(principal)).thenReturn(ALL);
    var bad = new ObjectQueryPort.Row(new ObjectQueryPort.Reference(LAYOUT, "1", "layouts-new"), Map.of("appId", "1"));
    when(objects.readDuringExecution(eq(context), eq(ALL), any())).thenReturn(result(LAYOUT, bad, false));
    code("OBJECT_VERSION_MISMATCH", () -> run.execute("q1", run.prepare("query_objects", Map.of("objectKey", LAYOUT))));
  }

  @Test void terminalPageRejectsOnlyOffsetsBeyondTheSameQueryRangeBeforeFacts() {
    var run = tools.open(context, ALL, versions, null, List.of());
    var component = row(COMPONENT, "1:c", Map.of("componentId", "c"));
    var terminal = new EasyVObjectReadService.Result(context.executionId(), context.datasetVersionSetId(), "ontology-old",
        new ObjectQueryPort.Page(COMPONENT, List.of(component), 50, 50, false), null,
        new EasyVObjectReadService.ObjectTypeView(COMPONENT, "组件", List.of(), List.of()), Map.of(), null, null, Map.of());
    when(objects.readDuringExecution(eq(context), eq(ALL), any())).thenReturn(terminal);
    run.execute("q1", run.prepare("query_objects", Map.of("objectKey", COMPONENT, "offset", 50)));
    clearInvocations(objects);
    for (int offset : List.of(51, 100, 150)) {
      code("EASYV_PLAN_INVALID", () -> run.prepare("query_objects", Map.of("objectKey", COMPONENT, "offset", offset)));
    }
    // 可以重读已存在的行；不同过滤、排序或对象不继承这个末页结论。
    assertNotNull(run.prepare("query_objects", Map.of("objectKey", COMPONENT, "offset", 50, "limit", 1)));
    assertNotNull(run.prepare("query_objects", Map.of("objectKey", COMPONENT, "offset", 100,
        "filters", List.of(Map.of("member", "chartFamily", "operator", "EQUALS", "values", List.of("line"))))));
    assertNotNull(run.prepare("query_objects", Map.of("objectKey", COMPONENT, "offset", 100,
        "order", List.of(Map.of("member", "gridRow", "direction", "DESC")))));
    assertNotNull(run.prepare("query_objects", Map.of("objectKey", BLOCK, "offset", 100)));
    verifyNoInteractions(objects);
  }

  @Test void terminalEmptyPageAlsoRejectsAPreparedLaterPageBeforeReadingFacts() {
    var run = tools.open(context, ALL, versions, null, List.of());
    var first = run.prepare("query_objects", Map.of("objectKey", COMPONENT));
    var later = run.prepare("query_objects", Map.of("objectKey", COMPONENT, "offset", 50));
    when(objects.readDuringExecution(eq(context), eq(ALL), any())).thenReturn(
        new EasyVObjectReadService.Result(context.executionId(), context.datasetVersionSetId(), "ontology-old",
            new ObjectQueryPort.Page(COMPONENT, List.of(), 50, 0, false), null,
            new EasyVObjectReadService.ObjectTypeView(COMPONENT, "组件", List.of(), List.of()), Map.of(), null, null, Map.of()));
    run.execute("q1", first);
    clearInvocations(objects);
    code("EASYV_PLAN_INVALID", () -> run.execute("q2", later));
    code("EASYV_PLAN_INVALID", () -> run.prepare("query_objects", Map.of("objectKey", COMPONENT)));
    verifyNoInteractions(objects);
  }

  @Test void paginationAndUnassessableScoresStayExplicit() {
    var selected = row(BLOCK, "1:b", Map.of("appId", "1", "blockKey", "1:b"));
    var run = tools.open(context, ALL, versions, selected, List.of());
    when(objects.readDuringExecution(eq(context), eq(ALL), any())).thenReturn(result(BLOCK, selected, true));
    var listed = run.execute("q1", run.prepare("query_objects", Map.of("objectKey", BLOCK)));
    assertEquals(true, listed.observation().get("hasMore"));
    var selection = new ObjectSelection(context.executionId(), context.datasetVersionSetId(), selected.reference());
    var unassessable = new EasyVSchemeAssessmentService.Result("assessment", selection, "ontology-old", versions, "unassessable", "SCHEME_CANDIDATES_NOT_RETAINED", null, List.of(), null);
    when(assessments.assessDuringExecution(context, ALL, selection)).thenReturn(unassessable);
    var output = run.execute("q2", run.prepare("assess_scheme", Map.of("handle", "selected")));
    assertFalse(output.rows().getFirst().containsKey("score"));
    assertEquals("SCHEME_CANDIDATES_NOT_RETAINED", output.rows().getFirst().get("reason"));
    assertNull(output.audit().get("comparison"));
  }

  @Test void fullAssessmentAuditAndComparisonRemainIntactWhenModelEvidenceIsCapped() throws Exception {
    var fixture = assessmentFixture();
    var block = row(BLOCK, "1:b", Map.of("appId", "1", "blockKey", "1:b"));
    var run = tools.open(context, ALL, versions, block, List.of());
    when(objects.readDuringExecution(eq(context), eq(ALL), any())).thenReturn(result(BLOCK, block, false));
    var base = fixture.comparison().current();
    var candidates = java.util.stream.IntStream.range(0, 60).mapToObj(i ->
        new com.dip3.ontologyagent.easyv.internal.domain.SchemeAdaptation.Assessment("candidate-" + i, base.status(), base.score(), base.assignments(), base.findings())).toList();
    var comparison = new com.dip3.ontologyagent.easyv.internal.domain.SchemeAdaptation.Comparison(fixture.comparison().rules(), fixture.comparison().input(), base, candidates);
    var source = fixture.candidateInputs().getFirst();
    var inputs = java.util.stream.IntStream.range(0, 60).mapToObj(i -> new com.dip3.ontologyagent.easyv.internal.domain.SchemeAdaptation.Candidate("candidate-" + i,
        source.blockTypeId(), source.chartCount(), source.parseStatus(), source.parseErrorCode(), source.slots())).toList();
    var result = new EasyVSchemeAssessmentService.Result(fixture.assessmentId(), fixture.selection(), fixture.ontologyVersionId(), versions, fixture.status(), fixture.reason(), fixture.geometry(), inputs, comparison);
    when(assessments.assessDuringExecution(eq(context), eq(ALL), any())).thenReturn(result);
    var output = run.execute("q1", run.prepare("assess_scheme", Map.of("handle", "selected")));
    assertEquals(61, output.observation().get("totalRows"));
    assertEquals(50, ((List<?>) output.observation().get("rows")).size());
    assertEquals(false, output.observation().get("candidateSetComplete"));
    assertEquals(60, ((List<?>) ((Map<?, ?>) output.audit().get("comparison")).get("candidates")).size());
    assertEquals(output.audit(), output.renderBlock().get("result"));
  }

  @Test void persistedTraceRejectsUnknownFieldsNoncontiguousIdsAndInvalidReferences() {
    var trace = Map.<String, Object>of("id", "q1", "tool", "read_object", "label", "读取区域", "input", Map.of("handle", "o1"), "references", List.of(Map.of("objectKey", BLOCK, "objectId", "1:b", "productVersionId", "blocks-old")));
    assertEquals(List.of(trace), EasyVAgentTools.readTrace(List.of(trace)));
    var invalid = new LinkedHashMap<>(trace); invalid.put("id", "q2");
    code("FOLLOW_UP_CONTEXT_INVALID", () -> EasyVAgentTools.readTrace(List.of(invalid)));
    invalid.put("id", "q1"); invalid.put("sql", "select");
    code("FOLLOW_UP_CONTEXT_INVALID", () -> EasyVAgentTools.readTrace(List.of(invalid)));
    invalid.remove("sql"); invalid.put("tool", "unknown_tool");
    code("FOLLOW_UP_CONTEXT_INVALID", () -> EasyVAgentTools.readTrace(List.of(invalid)));
    invalid.put("tool", "read_object");
    invalid.put("references", List.of(Map.of("objectKey", BLOCK, "objectId", "1:b", "productVersionId", "blocks-old", "properties", Map.of())));
    code("FOLLOW_UP_CONTEXT_INVALID", () -> EasyVAgentTools.readTrace(List.of(invalid)));
  }

  @Test
  void approvedTemplateUsesServerSelectionAndExactRegionDrilldown() {
    var layout = row(LAYOUT, "a-1", Map.of("appId", "a-1", "parseStatus", "ok"));
    Map<String, String> ready = new HashMap<>(versions);
    ready.putAll(Map.of("easyv-chart-type", "charts", "easyv-chart-priority", "rules"));
    when(templateQueries.available()).thenReturn(true);
    var template = com.dip3.ontologyagent.easyv.internal.domain.EasyVAnalysisTemplates.CHART_RECOMMENDATION;
    var input = Map.<String, Object>of("templateId", template.id());
    String promptKey = "easyv-chart-recommendation-planner";
    var first = new PromptCatalog.Version(promptKey, 1, "ontology-old", "指引一 {{templateId}}", Set.of("templateId"));
    var second = new PromptCatalog.Version(promptKey, 2, "ontology-old", "指引二 {{templateId}}", Set.of("templateId"));
    when(prompts.active(promptKey, "ontology-old")).thenReturn(first, second, first);
    when(prompts.pinned(promptKey, 1, "ontology-old")).thenReturn(first);
    when(prompts.pinned(promptKey, 2, "ontology-old")).thenReturn(second);
    var queued = tools.pinTemplates(LAYOUT, ready, "ontology-old");
    var afterPublish = tools.pinTemplates(LAYOUT, ready, "ontology-old");
    var run = tools.open(withPins(queued), ALL, ready, layout, List.of());
    var newRun = tools.open(withPins(afterPublish), ALL, ready, layout, List.of());

    assertTrue(newRun.catalog(true).stream().anyMatch(tool -> "query_template".equals(tool.get("name"))
        && tool.get("input").toString().contains("指引二 " + template.id())));
    assertTrue(run.catalog(true).stream().anyMatch(tool -> "query_template".equals(tool.get("name"))
        && tool.get("input").toString().contains("指引一 " + template.id())
        && tool.get("input").toString().contains("按组件留存场景")));
    var pin = queued.entrySet().iterator().next();
    Map<Object, Object> numericPin = new LinkedHashMap<>((Map<?, ?>) pin.getValue());
    numericPin.put("promptVersion", 1L);
    assertEquals(run.catalog(true), tools.open(withPins(Map.of(pin.getKey(), numericPin)), ALL, ready, layout, List.of()).catalog(true));
    numericPin.put("promptVersion", 1.5);
    code("SQL_TEMPLATE_BINDING_INVALID", () ->
        tools.open(withPins(Map.of(pin.getKey(), numericPin)), ALL, ready, layout, List.of()));
    assertEquals(queued, tools.pinTemplates(LAYOUT, ready, "ontology-old"));
    code("SQL_TEMPLATE_BINDING_INVALID",
        () -> tools.open(withPins(queued), ALL, ready, null, List.of()));
    code("EASYV_PLAN_INVALID", () -> run.prepare("query_template", Map.of("templateId", template.id(), "appId", "foreign")));
    code("EASYV_PLAN_INVALID",
        () -> tools.open(context, ALL, versions, layout, List.of()).prepare("query_template", input));
    code("EASYV_PLAN_INVALID", () -> tools.open(context, ALL, ready, null, List.of()).prepare("query_template", input));

    var filter = new QueryIntent.Filter("appId", QueryIntent.Operator.EQUALS, List.of("a-1"));
    var access = new SemanticQueryPort.AccessContext(ready, SemanticQueryPort.Scope.everything());
    var result = new SqlTemplateQueryPort.Result(List.of(Map.of(
        "blockKey", "7:b", "screen", "大屏", "region", "区域", "status", "首选", "componentCount", 3L)),
        Set.of(BLOCK, COMPONENT, "easyv-ai-application", "easyv-chart-type", "easyv-chart-priority"));
    when(templateQueries.execute(template, access, Map.of("components", List.of(filter), "blocks", List.of(filter))))
        .thenReturn(result);

    var output = run.execute("q1", run.prepare("query_template", input));
    assertEquals(template.version(), output.audit().get("templateVersion"));
    assertEquals(1, output.audit().get("toolVersion"));
    assertEquals(promptKey + ":1", output.audit().get("promptVersionId"));
    assertEquals("set-old", output.renderBlock().get("datasetVersionSetId"));
    assertEquals(result.rows(), output.rows());
    assertEquals(result.rows(), output.audit().get("rows"));
    assertEquals(output.observation().get("coverage"), output.audit().get("coverage"));
    assertEquals(output.observation().get("interpretation"), output.audit().get("interpretation"));
    var binding = (EasyVResultDrilldown.Binding) ((List<?>) output.renderBlock().get("drilldowns")).getFirst();
    assertEquals("q1:0:count", binding.id());
    assertEquals(List.of("7:b"), binding.filters().getFirst().values());
    assertEquals(List.of(new ObjectQueryPort.Reference(BLOCK, "7:b", "blocks-old")), output.references());
    verify(templateQueries).execute(template, access, Map.of("components", List.of(filter), "blocks", List.of(filter)));
  }

  @Test
  void templateOutputUsesDeclaredMeasureAndObjectType() {
    var layout = row(LAYOUT, "a-1", Map.of("appId", "a-1", "parseStatus", "ok"));
    var declaration = new SqlTemplate("layout-test-measure", 1,
        List.of(new SqlTemplate.Source("screens", LAYOUT, List.of("appId", "pageTitle"))),
        List.of(new SqlTemplate.Column("layoutId", "大屏 ID", OntologyProperty.Type.STRING, null),
            new SqlTemplate.Column("title", "大屏名称", OntologyProperty.Type.STRING, null),
            new SqlTemplate.Column("amount", "合计", OntologyProperty.Type.NUMBER, "元")),
        "SELECT \"appId\" AS \"layoutId\", \"pageTitle\" AS title, 12.5 AS amount FROM screens");
    var output = new EasyVAnalysisTemplates.BarOutput(List.of("title"), "amount", "amount", LAYOUT,
        "layoutId", "appId");
    var skill = new EasyVAnalysisTemplates.Skill("layout-measure", 1, "query_template", "example-planner", LAYOUT,
        declaration, Set.of("screens"), "大屏统计", "所选大屏", "窗口内合计", output);
    var reader = new EasyVTemplateTools(templateQueries, new EasyVObjectSelectionService(null, null, null, model), prompts, model);
    var access = new SemanticQueryPort.AccessContext(versions, SemanticQueryPort.Scope.everything());
    var filter = new QueryIntent.Filter("appId", QueryIntent.Operator.EQUALS, List.of("a-1"));
    when(templateQueries.execute(declaration, access, Map.of("screens", List.of(filter)))).thenReturn(
        new SqlTemplateQueryPort.Result(List.of(Map.of("layoutId", "a-1", "title", "A 屏", "amount", 12.5)), Set.of(LAYOUT)));

    var result = reader.execute("q1", new EasyVTemplateTools.Binding(skill, "example-planner:1", "guidance"),
        List.of(layout), access, "set-old");
    assertEquals("元", result.renderBlock().get("unit"));
    assertEquals(List.of(Map.of("name", "合计", "points", List.of(Map.of("label", "A 屏", "value", 12.5)))),
        result.renderBlock().get("series"));
    assertEquals(List.of(layout.reference()), result.references());
    var binding = (EasyVResultDrilldown.Binding) ((List<?>) result.renderBlock().get("drilldowns")).getFirst();
    assertEquals("q1:0:amount", binding.id());
    assertEquals(List.of(filter), binding.filters());
  }

  private CapabilityExecutionContext withPins(Map<String, Object> pins) {
    var turn = new AgentTurn("java-initial-v1", "session", "比较用图", null, null, Map.of(),
        Map.of("executionAssets", pins), Instant.now());
    return new CapabilityExecutionContext(principal, turn, context.executionId(), context.ontology(),
        context.datasetVersionSetId(), context.traceId(), context.leaseOwner());
  }

  private ObjectQueryPort.Row row(String key, String id, Map<String, Object> properties) { return new ObjectQueryPort.Row(new ObjectQueryPort.Reference(key, id, versions.get(key)), properties); }
  private EasyVObjectReadService.Result result(String key, ObjectQueryPort.Row row, boolean more) {
    return new EasyVObjectReadService.Result(context.executionId(), context.datasetVersionSetId(), "ontology-old", new ObjectQueryPort.Page(key, List.of(row), 50, 0, more), null,
        new EasyVObjectReadService.ObjectTypeView(key, model.require(key).label(), List.of(), List.of()), Map.of(), null, null, Map.of());
  }
  private static EasyVSchemeAssessmentService.Result assessmentFixture() throws Exception {
    Path path = Path.of("../contracts/backend/fixtures/scheme-assessment.json");
    if (!Files.exists(path)) path = Path.of("contracts/backend/fixtures/scheme-assessment.json");
    return new ObjectMapper().readValue(Files.readString(path), EasyVSchemeAssessmentService.Result.class);
  }
  private static void code(String code, Runnable action) { assertEquals(code, assertThrows(BackendException.class, action::run).code()); }
}
