package com.dip3.ontologyagent.followup;

import static com.dip3.ontologyagent.support.CapabilityTestFixtures.propertyBinding;
import static com.dip3.ontologyagent.support.CapabilityTestFixtures.easyvBinding;
import static com.dip3.ontologyagent.property.internal.application.PropertyFollowUpPolicyTestSupport.policy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dip3.ontologyagent.analysis.AnalysisService;
import com.dip3.ontologyagent.analysis.AnalysisSession;
import com.dip3.ontologyagent.auth.AccessScope;
import com.dip3.ontologyagent.auth.AuthSession;
import com.dip3.ontologyagent.capability.api.CapabilityBinding;
import com.dip3.ontologyagent.capability.api.FollowUpPolicy;
import com.dip3.ontologyagent.execution.ExecutionRepository;
import com.dip3.ontologyagent.execution.ExecutionSnapshotEntity;
import com.dip3.ontologyagent.execution.ExecutionSubmission;
import com.dip3.ontologyagent.execution.WakeupPublisher;
import com.dip3.ontologyagent.ontology.OntologyCatalog;
import com.dip3.ontologyagent.ontology.OntologyRepository;
import com.dip3.ontologyagent.property.internal.application.PropertyProjectScopeResolver;
import com.dip3.ontologyagent.support.BackendException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class AnalysisFollowUpServiceTest {
  private final AnalysisService analyses = mock(AnalysisService.class);
  private final AnalysisFollowUpRepository repository = mock(AnalysisFollowUpRepository.class);
  private final OntologyRepository ontologies = mock(OntologyRepository.class);
  private final PropertyProjectScopeResolver scopedProjects = mock(PropertyProjectScopeResolver.class);
  private final FollowUpPolicy propertyPolicy = policy(scopedProjects);
  private final AuthSession owner =
      new AuthSession(
          "auth-1",
          "user-1",
          "用户",
          new AccessScope(
              "org-1", List.of("project-1", "project-2"), List.of(), List.of("analyst")),
          Instant.MAX);
  private final AnalysisSession session =
      new AnalysisSession(
          "session-1",
          "user-1",
          owner.scope(),
          "分析收缴率",
          Map.of(),
          "completed",
          Instant.parse("2026-08-01T00:00:00Z"),
          Instant.parse("2026-08-01T00:00:00Z"));
  private AnalysisFollowUpService service;

  @BeforeEach
  void setUp() {
    service = new AnalysisFollowUpService(analyses, repository, ontologies);
    when(analyses.ownedSession("session-1", owner)).thenReturn(session);
    when(ontologies.published("ontology-1")).thenReturn(ontology());
    when(analyses.followUpPolicy(owner, propertyBinding(owner, "ontology-1")))
        .thenReturn(propertyPolicy);
    when(scopedProjects.resolve(owner)).thenReturn(owner.scope().projectIds());
    when(scopedProjects.targets(owner))
        .thenReturn(
            List.of(
                new PropertyProjectScopeResolver.ProjectTarget("project-1", "项目一"),
                new PropertyProjectScopeResolver.ProjectTarget("project-2", "项目二")));
    when(repository.create(any())).thenAnswer(invocation -> invocation.getArgument(0));
    when(repository.replace(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));
  }

  @Test
  void createInheritsOnlyCompletedSnapshotFactsAndMapsCanonicalContext() {
    when(repository.latestCompletedRootSnapshot("session-1", "user-1"))
        .thenReturn(Optional.of(snapshot()));

    AnalysisFollowUp result = service.create("session-1", owner, "  为什么下降？ ", "");

    assertEquals("为什么下降?", result.questionText());
    assertEquals("execution-root", result.referencedExecutionId());
    assertEquals("综合证据结论", result.referencedConclusionTitle());
    assertEquals("收缴率下降。", result.referencedConclusionSummary());
    assertEquals("ontology-1", result.ontologyVersionId());
    assertEquals("inherited", result.ontologyVersionBinding().get("source"));
    assertEquals(propertyBinding(owner, "ontology-1").snapshot(), result.capabilityBinding());
    assertEquals("collection-rate", fieldValue(result.inheritedContext(), "targetMetric"));
    assertEquals("project-1", fieldValue(result.inheritedContext(), "entity"));
    assertEquals("2026-01-01/2026-01-31", fieldValue(result.inheritedContext(), "timeRange"));
    assertEquals(result.inheritedContext(), result.mergedContext());
  }

  @Test
  void readOnlyScreenFollowUpKeepsAndReauthorizesThePreviousSelection() {
    var selectedSession = new AnalysisSession(session.id(), session.ownerUserId(), session.scope(), "对照所选用图",
        Map.of(AnalysisSession.READ_ONLY_SELECTION, true), "completed", session.createdAt(), session.updatedAt());
    when(analyses.ownedSession("session-1", owner)).thenReturn(selectedSession);
    var source = snapshot();
    var binding = com.dip3.ontologyagent.support.CapabilityTestFixtures.easyvBinding(owner, "ontology-1");
    source.capabilityBinding = binding.snapshot();
    var ref = new com.dip3.ontologyagent.semantic.api.ObjectQueryPort.Reference("easyv-prototype-layout", "a", "layouts-v");
    var original = new com.dip3.ontologyagent.semantic.api.ObjectSelection("old-execution", "set-v", ref);
    var anchored = new com.dip3.ontologyagent.semantic.api.ObjectSelection(source.executionId, "set-v", ref);
    source.planSnapshot = Map.of("_objectSelection", original.snapshot());
    when(repository.latestCompletedRootSnapshot("session-1", "user-1")).thenReturn(Optional.of(source));
    when(analyses.resolveExecutionDatasetVersionSet(owner, binding)).thenReturn("set-v");
    var policy = mock(FollowUpPolicy.class);
    when(analyses.followUpPolicy(owner, binding)).thenReturn(policy);
    when(policy.validateObjectSelection(owner, binding, anchored)).thenReturn(binding.resolvedScope());
    when(policy.inheritedContext(source.planSnapshot)).thenReturn(Map.of());
    when(policy.applyQuestionContext(any(), any(), eq(owner))).thenAnswer(call -> call.getArgument(1));

    var followUp = service.create("session-1", owner, "再看推荐层级", "");
    assertEquals(anchored.snapshot(), followUp.mergedContext().get("objectSelection"));
    verify(policy).validateObjectSelection(owner, binding, anchored);

    when(analyses.resolveExecutionDatasetVersionSet(owner, binding)).thenReturn("new-set");
    assertEquals("OBJECT_VERSION_MISMATCH", assertThrows(BackendException.class,
        () -> service.create("session-1", owner, "再看推荐层级", "")).code());
  }

  @Test
  void createFailsLoudWhenResolvedContextIsMissing() {
    ExecutionSnapshotEntity snapshot = snapshot();
    snapshot.planSnapshot = Map.of("steps", List.of());
    when(repository.latestCompletedRootSnapshot("session-1", "user-1"))
        .thenReturn(Optional.of(snapshot));

    BackendException error =
        assertThrows(BackendException.class, () -> service.create("session-1", owner, "为什么？", ""));

    assertEquals("FOLLOW_UP_CONTEXT_MISSING", error.code());
  }

  @Test
  void createFailsLoudWhenLegacySourceBindingIsMissing() {
    ExecutionSnapshotEntity snapshot = snapshot();
    snapshot.capabilityBinding = CapabilityBinding.legacySnapshot();
    when(repository.latestCompletedRootSnapshot("session-1", "user-1"))
        .thenReturn(Optional.of(snapshot));

    BackendException error =
        assertThrows(BackendException.class, () -> service.create("session-1", owner, "为什么？", ""));

    assertEquals("FOLLOW_UP_CAPABILITY_BINDING_MISSING", error.code());
    verify(analyses, never()).followUpPolicy(any(), any());
  }

  @Test
  void easyVFollowUpReusesPersistedBindingVersionAndScopeWithoutInitialReselection() {
    AuthSession easyvOwner =
        new AuthSession(
            "auth-easyv",
            "123",
            "用户",
            new AccessScope("org-1", List.of(), List.of(), List.of("EASYV_ANALYST")),
            Instant.MAX);
    AnalysisSession easyvSession =
        new AnalysisSession(
            "easyv-session",
            "123",
            easyvOwner.scope(),
            "分析大屏生成质量",
            Map.of(),
            "completed",
            Instant.parse("2026-08-01T00:00:00Z"),
            Instant.parse("2026-08-01T00:00:00Z"));
    CapabilityBinding easyv = easyvBinding(easyvOwner, "ontology-v2");
    Map<String, Object> easyvContext =
        Map.of(
            "entity", "easyv-ai-application",
            "metric", "easyv-generation-quality",
            "time", "easyv-generation-time",
            "from", "2026-08-01",
            "to", "2026-08-18",
            "accessMode", "all",
            "userId", "123");
    ExecutionSnapshotEntity source = snapshot();
    source.executionId = "easyv-execution";
    source.sessionId = "easyv-session";
    source.ownerUserId = "123";
    source.ontologyVersionId = "ontology-v2";
    source.capabilityBinding = easyv.snapshot();
    source.datasetVersionSetId = "easyv-set-1";
    source.planSnapshot = Map.of("_resolvedContext", easyvContext, "steps", List.of(Map.of("id", "read")));
    source.conclusionState =
        Map.of("causes", List.of(Map.of("title", "EasyV 结论", "summary", "生成质量结论")));
    FollowUpPolicy easyvPolicy = mock(FollowUpPolicy.class);
    when(analyses.ownedSession("easyv-session", easyvOwner)).thenReturn(easyvSession);
    when(repository.latestCompletedRootSnapshot("easyv-session", "123"))
        .thenReturn(Optional.of(source));
    when(analyses.followUpPolicy(easyvOwner, easyv)).thenReturn(easyvPolicy);
    when(analyses.resolveExecutionDatasetVersionSet(easyvOwner, easyv))
        .thenReturn("easyv-set-2");
    when(easyvPolicy.inheritedContext(source.planSnapshot)).thenReturn(easyvContext);
    when(easyvPolicy.applyQuestionContext("继续看下一周", easyvContext, easyvOwner))
        .thenReturn(easyvContext);

    AnalysisFollowUp result =
        service.create("easyv-session", easyvOwner, "继续看下一周", "");

    assertEquals("easyv-execution", result.referencedExecutionId());
    assertEquals("ontology-v2", result.ontologyVersionId());
    assertEquals(easyv.snapshot(), result.capabilityBinding());
    // 新消息绑定提交时刻解析到的最新冻结集，而非来源执行的旧集合
    assertEquals("easyv-set-2", result.datasetVersionSetId());
    assertEquals(easyvContext, result.inheritedContext());
    assertEquals(easyvContext, result.mergedContext());
    verify(analyses).followUpPolicy(easyvOwner, easyv);
    verify(analyses, never()).validateDatasetVersionSet(easyvOwner, easyv, "easyv-set-1");
    verify(analyses, never()).createSession(any(), any());
  }

  @Test
  void createStructuredPersistsStructuredPlanAndSubmitRunsWithoutReplan() {
    ExecutionRepository executions = mock(ExecutionRepository.class);
    WakeupPublisher wakeups = mock(WakeupPublisher.class);
    service = new AnalysisFollowUpService(analyses, repository, ontologies, executions, wakeups);

    AuthSession easyvOwner =
        new AuthSession(
            "auth-easyv",
            "123",
            "用户",
            new AccessScope("org-1", List.of(), List.of(), List.of("EASYV_ANALYST")),
            Instant.MAX);
    AnalysisSession easyvSession =
        new AnalysisSession(
            "easyv-session",
            "123",
            easyvOwner.scope(),
            "分析大屏生成质量",
            Map.of(),
            "completed",
            Instant.parse("2026-08-01T00:00:00Z"),
            Instant.parse("2026-08-01T00:00:00Z"));
    CapabilityBinding easyv = easyvBinding(easyvOwner, "ontology-v2");
    Map<String, Object> resolvedContext =
        Map.of(
            "userId", "123", "accessMode", "all", "dataScope", "全部数据",
            "queries", List.of(Map.of("id", "q1", "label", "生成任务 · 生成任务数",
                "intent", Map.of("object", "easyv-forge-task"), "range", "最近 7 天")));
    ExecutionSnapshotEntity source = snapshot();
    source.executionId = "easyv-execution";
    source.sessionId = "easyv-session";
    source.ownerUserId = "123";
    source.ontologyVersionId = "ontology-v2";
    source.capabilityBinding = easyv.snapshot();
    source.datasetVersionSetId = "easyv-set-1";
    source.planSnapshot =
        Map.of(
            "mode", "semantic-query-read-only",
            "summary", "EasyV 数据问答",
            "steps", List.of(Map.of("id", "query-q1", "order", 2, "kind", "semantic-query",
                "title", "应用生成任务 · 生成任务数")),
            "_executionContract", "java-initial-v1",
            "_resolvedContext", resolvedContext);
    List<Map<String, Object>> edits =
        List.of(Map.of("id", "q1", "intent", Map.of("object", "easyv-forge-task")));
    FollowUpPolicy policy = mock(FollowUpPolicy.class);
    Map<String, Object> context =
        Map.of("targetMetric", Map.of("label", "目标指标", "value", "生成任务数", "state", "confirmed"));
    when(analyses.ownedSession("easyv-session", easyvOwner)).thenReturn(easyvSession);
    when(repository.latestCompletedRootSnapshot("easyv-session", "123")).thenReturn(Optional.of(source));
    when(analyses.followUpPolicy(easyvOwner, easyv)).thenReturn(policy);
    when(analyses.resolveExecutionDatasetVersionSet(easyvOwner, easyv)).thenReturn("easyv-set-2");
    when(policy.inheritedContext(source.planSnapshot)).thenReturn(context);
    when(policy.structuredPlan(source.planSnapshot, edits))
        .thenReturn(
            Map.of(
                "mode", "semantic-query-read-only",
                "summary", "按结构化调整执行",
                "steps", List.of(Map.of("id", "query-q1", "order", 1, "kind", "semantic-query",
                    "title", "应用生成任务 查询")),
                "_executionContract", "java-follow-up-v1",
                "_resolvedContext", resolvedContext,
                "_queryOverride", edits));

    AnalysisFollowUp result =
        service.createStructured("easyv-session", easyvOwner, "调整时间", "", edits);

    assertEquals(2, result.planVersion());
    assertEquals(result.id(), result.currentPlanSnapshot().get("_followUpId"));
    assertEquals("easyv-execution", result.currentPlanSnapshot().get("_referencedExecutionId"));
    assertEquals(edits, result.currentPlanSnapshot().get("_queryOverride"));
    assertEquals(source.planSnapshot, result.previousPlanSnapshot());
    assertEquals(result.inheritedContext(), result.mergedContext());
    assertEquals(1, ((List<?>) result.currentPlanDiff().get("invalidatedSteps")).size());
    verify(policy, never()).applyQuestionContext(any(), any(), any());

    when(repository.lockOwned(result.id(), "easyv-session", "123")).thenReturn(Optional.of(result));
    when(repository.completedSourceSnapshot(result)).thenReturn(Optional.of(source));
    when(ontologies.published("ontology-v2"))
        .thenReturn(new OntologyCatalog("ontology-v2", "2.0.0", List.of(), List.of(), List.of(),
            List.of(), List.of(), List.of(), List.of()));
    when(policy.executableContext(any(), any(), any())).thenReturn(Map.of("override", edits));
    when(executions.submitFollowUp(any(), any(), any(), any(), any(), any(), any(), any(), eq(easyv),
            eq("easyv-set-2"), eq(Map.of())))
        .thenReturn(new ExecutionSubmission("execution-follow", true));

    TransactionSynchronizationManager.initSynchronization();
    try {
      assertEquals(
          "execution-follow",
          service.submit("easyv-session", result.id(), easyvOwner, "idem", "trace-1"));
    } finally {
      TransactionSynchronizationManager.clearSynchronization();
    }
    verify(policy).executableContext(source.planSnapshot, result.currentPlanSnapshot(), context);
  }

  @Test
  void createStructuredPropagatesPolicyViolations() {
    when(repository.latestCompletedRootSnapshot("session-1", "user-1"))
        .thenReturn(Optional.of(snapshot()));

    BackendException error =
        assertThrows(
            BackendException.class,
            () -> service.createStructured("session-1", owner, "调整时间", "", List.of()));

    assertEquals("FOLLOW_UP_STRUCTURED_UNSUPPORTED", error.code());
    verify(repository, never()).create(any());
  }

  @Test
  void createRejectsExplicitCapabilitySwitchesAndAppliesNaturalLanguageScope() {
    when(repository.latestCompletedRootSnapshot("session-1", "user-1"))
        .thenReturn(Optional.of(snapshot()));
    for (String question : List.of("那投诉量呢", "尾欠收缴率呢", "按实收日期呢")) {
      BackendException error =
          assertThrows(
              BackendException.class, () -> service.create("session-1", owner, question, ""));
      assertEquals("FOLLOW_UP_CAPABILITY_UNSUPPORTED", error.code());
    }
    AnalysisFollowUp unchanged = service.create("session-1", owner, "为什么下降", "");
    assertEquals(unchanged.inheritedContext(), unchanged.mergedContext());
    AnalysisFollowUp month = service.create("session-1", owner, "二月呢", "");
    assertEquals("2026-02-01/2026-02-28", fieldValue(month.mergedContext(), "timeRange"));
    AnalysisFollowUp explicitMonth = service.create("session-1", owner, "改看2026年2月", "");
    assertEquals("2026-02-01/2026-02-28", fieldValue(explicitMonth.mergedContext(), "timeRange"));
    AnalysisFollowUp project = service.create("session-1", owner, "项目二呢", "");
    assertEquals("project-2", fieldValue(project.mergedContext(), "entity"));
    assertEquals(List.of("project-2"), projectIds(project.mergedContext()));
    AnalysisFollowUp allProjects = service.create("session-1", owner, "所有项目呢", "");
    assertEquals(List.of("project-1", "project-2"), projectIds(allProjects.mergedContext()));

    BackendException mixedScope =
        assertThrows(
            BackendException.class, () -> service.create("session-1", owner, "所有项目和项目一呢", ""));
    assertEquals("FOLLOW_UP_SCOPE_INVALID", mixedScope.code());
  }

  @Test
  void createRejectsUnknownOrAmbiguousProjectReferences() {
    when(repository.latestCompletedRootSnapshot("session-1", "user-1"))
        .thenReturn(Optional.of(snapshot()));

    BackendException unknown =
        assertThrows(
            BackendException.class, () -> service.create("session-1", owner, "project-999 呢", ""));
    assertEquals("FOLLOW_UP_SCOPE_INVALID", unknown.code());

    when(scopedProjects.targets(owner))
        .thenReturn(
            List.of(
                new PropertyProjectScopeResolver.ProjectTarget("project-1", "阳光花园"),
                new PropertyProjectScopeResolver.ProjectTarget("project-2", "阳光花园")));
    BackendException duplicate =
        assertThrows(BackendException.class, () -> service.create("session-1", owner, "阳光花园呢", ""));
    assertEquals("FOLLOW_UP_SCOPE_INVALID", duplicate.code());

    when(scopedProjects.targets(owner))
        .thenReturn(List.of(new PropertyProjectScopeResolver.ProjectTarget("project-1", "花园")));
    BackendException substring =
        assertThrows(BackendException.class, () -> service.create("session-1", owner, "五月花园呢", ""));
    assertEquals("FOLLOW_UP_SCOPE_INVALID", substring.code());
  }

  @Test
  void parentMustBelongToSameOwnedSessionAndHaveItsOwnCompletedSnapshot() {
    AnalysisFollowUp foreign =
        followUp("follow-1", "other-session", null, null, context(), null, null);
    when(repository.findOwned("follow-1", "user-1")).thenReturn(Optional.of(foreign));

    BackendException error =
        assertThrows(
            BackendException.class, () -> service.create("session-1", owner, "继续", "follow-1"));

    assertEquals("FOLLOW_UP_NOT_FOUND", error.code());
  }

  @Test
  void multiRoundCreateInheritsTheCompletedParentBindingWithoutReselection() {
    AnalysisFollowUp parent =
        followUp("follow-1", "session-1", null, "execution-follow-1", context(), 2, plan(resolved()));
    when(repository.findOwned("follow-1", "user-1")).thenReturn(Optional.of(parent));
    ExecutionSnapshotEntity parentResult = snapshot();
    parentResult.executionId = "execution-follow-1";
    parentResult.followUpId = "follow-1";
    parentResult.planSnapshot = new java.util.LinkedHashMap<>(plan(resolved()));
    parentResult.planSnapshot.put("_executionContract", "java-follow-up-v1");
    parentResult.capabilityBinding = propertyBinding(owner, "ontology-1").snapshot();
    when(repository.completedFollowUpSnapshot(
            "execution-follow-1", "session-1", "user-1", "follow-1"))
        .thenReturn(Optional.of(parentResult));

    AnalysisFollowUp child = service.create("session-1", owner, "继续看二月", "follow-1");

    assertEquals("follow-1", child.parentFollowUpId());
    assertEquals("execution-follow-1", child.referencedExecutionId());
    assertEquals(propertyBinding(owner, "ontology-1").snapshot(), child.capabilityBinding());
    verify(analyses).followUpPolicy(owner, propertyBinding(owner, "ontology-1"));
  }

  @Test
  void adjustmentRequiresExplicitConflictConfirmationAndInvalidatesCurrentPlan() {
    Map<String, Object> plan = plan(resolved());
    AnalysisFollowUp current = followUp("follow-1", "session-1", null, null, context(), 2, plan);
    when(repository.findOwned("follow-1", "user-1")).thenReturn(Optional.of(current));

    AnalysisFollowUpService.FollowUpConflictException conflict =
        assertThrows(
            AnalysisFollowUpService.FollowUpConflictException.class,
            () ->
                service.adjust(
                    "session-1",
                    "follow-1",
                    owner,
                    Map.of("timeRange", "2026-02-01/2026-02-28"),
                    false));
    assertEquals("timeRange", conflict.conflicts().getFirst().get("key"));

    AnalysisFollowUpService.AdjustmentResult result =
        service.adjust(
            "session-1", "follow-1", owner, Map.of("timeRange", "2026-02-01/2026-02-28"), true);
    assertEquals(
        "2026-02-01/2026-02-28", fieldValue(result.followUp().mergedContext(), "timeRange"));
    assertNull(result.followUp().planVersion());
    assertNull(result.followUp().currentPlanSnapshot());
    assertNull(result.followUp().previousPlanSnapshot());
    assertNull(result.followUp().currentPlanDiff());
    assertEquals(1, ((List<?>) result.diff().get("overridden")).size());
    verify(analyses, times(2)).followUpPolicy(owner, propertyBinding(owner, "ontology-1"));
  }

  @Test
  void adjustmentRejectsOversizedFieldsAndSubmittedRounds() {
    AnalysisFollowUp current = followUp("follow-1", "session-1", null, null, context(), null, null);
    when(repository.findOwned("follow-1", "user-1")).thenReturn(Optional.of(current));
    BackendException oversized =
        assertThrows(
            BackendException.class,
            () ->
                service.adjust(
                    "session-1", "follow-1", owner, Map.of("factor", "x".repeat(201)), false));
    assertEquals("INVALID_FOLLOW_UP_ADJUSTMENT", oversized.code());

    AnalysisFollowUp submitted =
        followUp("follow-1", "session-1", null, "execution-follow", context(), 2, plan(resolved()));
    when(repository.findOwned("follow-1", "user-1")).thenReturn(Optional.of(submitted));
    BackendException adjust =
        assertThrows(
            BackendException.class,
            () -> service.adjust("session-1", "follow-1", owner, Map.of("factor", "入住率"), false));
    assertEquals("FOLLOW_UP_ALREADY_SUBMITTED", adjust.code());
    BackendException replan =
        assertThrows(BackendException.class, () -> service.replan("session-1", "follow-1", owner));
    assertEquals("FOLLOW_UP_ALREADY_SUBMITTED", replan.code());
    verify(repository, never()).replace(any(), any());
  }

  @Test
  void replanUpdatesStructuredResolvedContextAndBuildsVersionedDiff() {
    Map<String, Object> inherited = context();
    Map<String, Object> merged = new java.util.LinkedHashMap<>(inherited);
    merged.put(
        "timeRange",
        Map.of("label", "时间范围", "value", "2026-02-01/2026-02-28", "state", "confirmed"));
    AnalysisFollowUp current =
        followUp("follow-1", "session-1", null, null, Map.copyOf(merged), null, null);
    current =
        new AnalysisFollowUp(
            current.id(),
            current.sessionId(),
            current.ownerUserId(),
            current.questionText(),
            current.parentFollowUpId(),
            current.referencedExecutionId(),
            current.referencedConclusionTitle(),
            current.referencedConclusionSummary(),
            current.resultExecutionId(),
            current.ontologyVersionId(),
            current.ontologyVersionBinding(),
            current.capabilityBinding(),
            inherited,
            current.mergedContext(),
            null,
            null,
            null,
            null,
            current.createdAt(),
            current.updatedAt());
    when(repository.findOwned("follow-1", "user-1")).thenReturn(Optional.of(current));
    ExecutionSnapshotEntity source = snapshot();
    when(repository.completedSourceSnapshot(current)).thenReturn(Optional.of(source));

    AnalysisFollowUp result = service.replan("session-1", "follow-1", owner);

    assertEquals(2, result.planVersion());
    Map<?, ?> nextResolved = (Map<?, ?>) result.currentPlanSnapshot().get("_resolvedContext");
    assertEquals("2026-02-01", nextResolved.get("from"));
    assertEquals("2026-02-28", nextResolved.get("to"));
    assertEquals("java-follow-up-v1", result.currentPlanSnapshot().get("_executionContract"));
    assertEquals("follow-1", result.currentPlanSnapshot().get("_followUpId"));
    assertEquals("execution-root", result.currentPlanSnapshot().get("_referencedExecutionId"));
    assertEquals(source.planSnapshot, result.previousPlanSnapshot());
    assertEquals(1, ((List<?>) result.currentPlanDiff().get("invalidatedSteps")).size());
    verify(analyses).followUpPolicy(owner, propertyBinding(owner, "ontology-1"));
  }

  @Test
  void executionAttachmentIsIdempotentButRejectsOntologyOrExecutionMismatch() {
    AnalysisFollowUp current =
        followUp("follow-1", "session-1", null, null, context(), 2, plan(resolved()));
    when(repository.findOwned("follow-1", "user-1")).thenReturn(Optional.of(current));

    AnalysisFollowUp attached =
        service.attachResultExecution(
            "session-1", "follow-1", owner, "execution-follow", "ontology-1");
    assertEquals("execution-follow", attached.resultExecutionId());

    BackendException ontologyMismatch =
        assertThrows(
            BackendException.class,
            () ->
                service.attachResultExecution(
                    "session-1", "follow-1", owner, "execution-follow", "ontology-other"));
    assertEquals("FOLLOW_UP_ONTOLOGY_MISMATCH", ontologyMismatch.code());

    AnalysisFollowUp alreadyAttached =
        new AnalysisFollowUp(
            attached.id(),
            attached.sessionId(),
            attached.ownerUserId(),
            attached.questionText(),
            attached.parentFollowUpId(),
            attached.referencedExecutionId(),
            attached.referencedConclusionTitle(),
            attached.referencedConclusionSummary(),
            attached.resultExecutionId(),
            attached.ontologyVersionId(),
            attached.ontologyVersionBinding(),
            attached.capabilityBinding(),
            attached.inheritedContext(),
            attached.mergedContext(),
            attached.planVersion(),
            attached.currentPlanSnapshot(),
            attached.previousPlanSnapshot(),
            attached.currentPlanDiff(),
            attached.createdAt(),
            attached.updatedAt());
    when(repository.findOwned("follow-1", "user-1")).thenReturn(Optional.of(alreadyAttached));
    assertEquals(
        "execution-follow",
        service
            .attachResultExecution("session-1", "follow-1", owner, "execution-follow", "ontology-1")
            .resultExecutionId());
    BackendException executionConflict =
        assertThrows(
            BackendException.class,
            () ->
                service.attachResultExecution(
                    "session-1", "follow-1", owner, "execution-other", "ontology-1"));
    assertEquals("FOLLOW_UP_EXECUTION_CONFLICT", executionConflict.code());
  }

  @Test
  void replanRejectsMetricEntityAndComparisonOutsideTheCurrentCapability() {
    Map<String, Object> inherited = context();
    for (Map.Entry<String, String> unsupported :
        Map.of("targetMetric", "another-metric", "entity", "unknown-project", "comparison", "同比")
            .entrySet()) {
      Map<String, Object> merged = new java.util.LinkedHashMap<>(inherited);
      Map<?, ?> original = (Map<?, ?>) inherited.get(unsupported.getKey());
      merged.put(
          unsupported.getKey(),
          Map.of(
              "label",
              original.get("label"),
              "value",
              unsupported.getValue(),
              "state",
              "confirmed"));
      AnalysisFollowUp current =
          followUp("follow-1", "session-1", null, null, Map.copyOf(merged), null, null);
      current =
          new AnalysisFollowUp(
              current.id(),
              current.sessionId(),
              current.ownerUserId(),
              current.questionText(),
              current.parentFollowUpId(),
              current.referencedExecutionId(),
              current.referencedConclusionTitle(),
              current.referencedConclusionSummary(),
              current.resultExecutionId(),
              current.ontologyVersionId(),
              current.ontologyVersionBinding(),
              current.capabilityBinding(),
              inherited,
              current.mergedContext(),
              null,
              null,
              null,
              null,
              current.createdAt(),
              current.updatedAt());
      when(repository.findOwned("follow-1", "user-1")).thenReturn(Optional.of(current));
      when(repository.completedSourceSnapshot(current)).thenReturn(Optional.of(snapshot()));

      BackendException error =
          assertThrows(
              BackendException.class, () -> service.replan("session-1", "follow-1", owner));
      assertEquals("FOLLOW_UP_REPLAN_UNSUPPORTED", error.code());
    }
  }

  @Test
  void submitUsesFiveDependencyConstructorAndRequiresARealTransaction() {
    ExecutionRepository executions = mock(ExecutionRepository.class);
    WakeupPublisher wakeups = mock(WakeupPublisher.class);
    service = new AnalysisFollowUpService(analyses, repository, ontologies, executions, wakeups);
    AnalysisFollowUp current =
        followUp("follow-1", "session-1", null, null, context(), 2, plan(resolved()));
    when(repository.lockOwned("follow-1", "session-1", "user-1")).thenReturn(Optional.of(current));
    when(repository.findOwned("follow-1", "user-1")).thenReturn(Optional.of(current));
    when(executions.submitFollowUp(any(), any(), any(), any(), any(), any(), any(), any(), any()))
        .thenReturn(new ExecutionSubmission("execution-follow", true));

    BackendException error =
        assertThrows(
            BackendException.class,
            () -> service.submit("session-1", "follow-1", owner, "idem", "trace-1"));

    assertEquals("FOLLOW_UP_TRANSACTION_REQUIRED", error.code());
    verify(wakeups, never()).publish(any());
  }

  @Test
  void submitUsesThePersistedBindingForValidationPolicyAndExecution() {
    ExecutionRepository executions = mock(ExecutionRepository.class);
    WakeupPublisher wakeups = mock(WakeupPublisher.class);
    service = new AnalysisFollowUpService(analyses, repository, ontologies, executions, wakeups);
    AnalysisFollowUp current =
        followUp("follow-1", "session-1", null, null, context(), 2, plan(resolved()));
    CapabilityBinding binding = propertyBinding(owner, "ontology-1");
    when(repository.lockOwned("follow-1", "session-1", "user-1"))
        .thenReturn(Optional.of(current));
    when(repository.completedSourceSnapshot(current)).thenReturn(Optional.of(snapshot()));
    when(executions.submitFollowUp(any(), any(), any(), any(), any(), any(), any(), any(), eq(binding),
            org.mockito.ArgumentMatchers.isNull(), eq(Map.of())))
        .thenReturn(new ExecutionSubmission("execution-follow", true));

    TransactionSynchronizationManager.initSynchronization();
    try {
      assertEquals(
          "execution-follow",
          service.submit("session-1", "follow-1", owner, "idem", "trace-1"));
    } finally {
      TransactionSynchronizationManager.clearSynchronization();
    }

    verify(analyses).validateCapabilityBinding(owner, binding);
    verify(analyses).followUpPolicy(owner, binding);
    verify(executions)
        .submitFollowUp(any(), any(), any(), any(), any(), any(), any(), any(), eq(binding),
            org.mockito.ArgumentMatchers.isNull(), eq(Map.of()));
    verify(wakeups, never()).publish(any());
  }

  @Test
  void selectedFollowUpUsesLatestObjectFromOwnedHistoricalExecution() {
    var selection = new com.dip3.ontologyagent.semantic.api.ObjectSelection("execution-root", "set-new",
        new com.dip3.ontologyagent.semantic.api.ObjectQueryPort.Reference("easyv-prototype-block", "a:b", "blocks-new"));
    ExecutionSnapshotEntity source = snapshot(); source.datasetVersionSetId = "set-old";
    var frozen = propertyBinding(owner, "ontology-1");
    var narrowedScope = new com.dip3.ontologyagent.capability.api.ResolvedScopeSnapshot("property", 1,
        Map.of("projectIds", List.of("project-1")));
    var narrowed = new CapabilityBinding(frozen.id(), frozen.ontologyVersionId(), narrowedScope);
    FollowUpPolicy selectionPolicy = mock(FollowUpPolicy.class);
    when(repository.completedJavaSnapshot("execution-root", "session-1", "user-1")).thenReturn(Optional.of(source));
    when(analyses.followUpPolicy(eq(owner), any())).thenReturn(selectionPolicy);
    when(selectionPolicy.validateObjectSelection(owner, frozen, selection)).thenReturn(narrowedScope);
    when(selectionPolicy.inheritedContext(source.planSnapshot)).thenReturn(Map.of("entity", "test"));
    when(selectionPolicy.applyQuestionContext(any(), any(), eq(owner))).thenAnswer(call -> call.getArgument(1));
    when(analyses.resolveExecutionDatasetVersionSet(eq(owner), any())).thenReturn("set-new");
    var selected = service.createSelected("session-1", owner, "看这个区域", selection);
    assertEquals("set-new", selected.datasetVersionSetId());
    assertEquals("execution-root", selected.referencedExecutionId());
    assertEquals(narrowed.snapshot(), selected.capabilityBinding());
    assertEquals(selection.snapshot(), selected.mergedContext().get("objectSelection"));
    assertEquals(selected.inheritedContext(), selected.mergedContext());
    verify(repository, never()).latestCompletedRootSnapshot(any(), any());
    verify(analyses).resolveExecutionDatasetVersionSet(owner, frozen);

    var executions = mock(ExecutionRepository.class); var wakeups = mock(WakeupPublisher.class);
    service = new AnalysisFollowUpService(analyses, repository, ontologies, executions, wakeups);
    when(repository.lockOwned(selected.id(), "session-1", "user-1")).thenReturn(Optional.of(selected));
    when(repository.completedSourceSnapshot(selected)).thenReturn(Optional.of(source));
    when(selectionPolicy.validateObjectSelection(owner, narrowed, selection)).thenReturn(narrowedScope);
    when(selectionPolicy.executableContext(any(), any(), any())).thenReturn(Map.of("objectSelection", selection.snapshot()));
    var assets = Map.<String, Object>of("skill", Map.of("promptVersionId", "guide:2"));
    when(analyses.pinSelectedExecutionAssets(eq(narrowed), eq(selection), any(), eq(false))).thenReturn(assets);
    when(executions.submitFollowUp(any(), any(), any(), any(), any(), any(), any(), any(), eq(narrowed),
        eq("set-new"), eq(assets)))
        .thenReturn(new ExecutionSubmission("execution-selected", false));
    TransactionSynchronizationManager.initSynchronization();
    try {
      assertEquals("execution-selected", service.submit("session-1", selected.id(), owner, "idem", "trace"));
      verify(selectionPolicy).validateObjectSelection(owner, narrowed, selection);
      verify(executions).submitFollowUp(any(), eq(selected.id()), eq("execution-root"), any(), any(),
          eq(Map.of("objectSelection", selection.snapshot())), any(), any(), eq(narrowed), eq("set-new"), eq(assets));
      org.mockito.Mockito.clearInvocations(executions);
      when(selectionPolicy.validateObjectSelection(owner, narrowed, selection)).thenThrow(new BackendException("OBJECT_SCOPE_FORBIDDEN", "权限已撤销"));
      assertEquals("OBJECT_SCOPE_FORBIDDEN", assertThrows(BackendException.class,
          () -> service.submit("session-1", selected.id(), owner, "idem", "trace")).code());
      org.mockito.Mockito.verifyNoInteractions(executions);
    } finally { TransactionSynchronizationManager.clearSynchronization(); }
  }

  @Test
  void selectedContinuationDerivesParentFromOwnedSourceExecution() {
    var selection = new com.dip3.ontologyagent.semantic.api.ObjectSelection("execution-follow-1", "set-old",
        new com.dip3.ontologyagent.semantic.api.ObjectQueryPort.Reference("easyv-prototype-layout", "a", "layouts-old"));
    var parent = followUp("follow-1", "session-1", null, "execution-follow-1", context(), 2, plan(resolved()));
    var source = snapshot(); source.executionId = "execution-follow-1"; source.followUpId = "follow-1"; source.datasetVersionSetId = "set-old";
    when(repository.completedJavaSnapshot(source.executionId, "session-1", "user-1")).thenReturn(Optional.of(source));
    when(repository.findOwned("follow-1", "user-1")).thenReturn(Optional.of(parent));
    FollowUpPolicy selectedPolicy = mock(FollowUpPolicy.class);
    when(analyses.followUpPolicy(any(), any())).thenReturn(selectedPolicy);
    when(selectedPolicy.validateObjectSelection(any(), any(), eq(selection))).thenReturn(propertyBinding(owner,"ontology-1").resolvedScope());
    when(selectedPolicy.inheritedContext(any())).thenReturn(context());
    when(selectedPolicy.applyQuestionContext(any(), any(), any())).thenAnswer(call -> call.getArgument(1));
    when(analyses.resolveExecutionDatasetVersionSet(eq(owner), any())).thenReturn("set-old");
    var child = service.createSelected("session-1", owner, "再看组件", selection);
    assertEquals("follow-1", child.parentFollowUpId()); assertEquals("execution-follow-1", child.referencedExecutionId());
    assertEquals("set-old", child.datasetVersionSetId());
    source.executionId = "forged";
    assertEquals("FOLLOW_UP_SOURCE_NOT_FOUND", assertThrows(BackendException.class,
        () -> service.createSelected("session-1", owner, "继续", selection)).code());
  }

  @Test
  void selectedSourceOwnershipAndManifestMustMatchBeforePolicyReads() {
    var selection = new com.dip3.ontologyagent.semantic.api.ObjectSelection("execution-root", "set-old",
        new com.dip3.ontologyagent.semantic.api.ObjectQueryPort.Reference("easyv-prototype-layout", "a", "layouts-old"));
    when(repository.completedJavaSnapshot("execution-root", "session-1", "user-1")).thenReturn(Optional.empty());
    assertEquals("FOLLOW_UP_SOURCE_NOT_FOUND", assertThrows(BackendException.class,
        () -> service.createSelected("session-1", owner, "看这个", selection)).code());
    var source = snapshot(); source.datasetVersionSetId = "set-new";
    when(repository.completedJavaSnapshot("execution-root", "session-1", "user-1")).thenReturn(Optional.of(source));
    assertEquals("OBJECT_VERSION_MISMATCH", assertThrows(BackendException.class,
        () -> service.createSelected("session-1", owner, "看这个", selection)).code());
    verify(analyses, never()).followUpPolicy(any(), any());
  }

  private ExecutionSnapshotEntity snapshot() {
    ExecutionSnapshotEntity row = new ExecutionSnapshotEntity();
    row.executionId = "execution-root";
    row.sessionId = "session-1";
    row.ownerUserId = "user-1";
    row.status = "completed";
    row.ontologyVersionId = "ontology-1";
    row.capabilityBinding = propertyBinding(owner, "ontology-1").snapshot();
    row.planSnapshot = plan(resolved());
    row.conclusionState = Map.of("causes", List.of(Map.of("title", "综合证据结论", "summary", "收缴率下降。")));
    return row;
  }

  private static Map<String, Object> resolved() {
    return Map.of(
        "entityKey",
        "property-project",
        "metricDefinitionKey",
        "collection-rate-definition",
        "metricVariantKey",
        "collection-rate",
        "timeSemanticKey",
        "receivable-period",
        "projectIds",
        List.of("project-1"),
        "from",
        "2026-01-01",
        "to",
        "2026-01-31");
  }

  private static Map<String, Object> plan(Map<String, Object> resolved) {
    return Map.of(
        "mode",
        "multi-step",
        "summary",
        "计划",
        "_resolvedContext",
        resolved,
        "steps",
        List.of(
            Map.of(
                "id",
                "step-1",
                "order",
                1,
                "title",
                "确认口径",
                "objective",
                "确认",
                "dependencyIds",
                List.of())));
  }

  private static Map<String, Object> context() {
    return Map.of(
        "targetMetric",
        Map.of("label", "目标指标", "value", "collection-rate", "state", "confirmed"),
        "entity",
        Map.of("label", "实体对象", "value", "project-1", "state", "confirmed"),
        "timeRange",
        Map.of("label", "时间范围", "value", "2026-01-01/2026-01-31", "state", "confirmed"),
        "comparison",
        Map.of("label", "比较方式", "value", "无需比较", "state", "confirmed"),
        "constraints",
        List.of());
  }

  private AnalysisFollowUp followUp(
      String id,
      String sessionId,
      String parentId,
      String resultExecutionId,
      Map<String, Object> merged,
      Integer planVersion,
      Map<String, Object> plan) {
    Instant now = Instant.parse("2026-08-01T00:00:00Z");
    return new AnalysisFollowUp(
        id,
        sessionId,
        "user-1",
        "为什么",
        parentId,
        "execution-root",
        "结论",
        "摘要",
        resultExecutionId,
        "ontology-1",
        Map.of("ontologyVersionId", "ontology-1", "source", "inherited"),
        propertyBinding(owner, "ontology-1").snapshot(),
        context(),
        merged,
        planVersion,
        plan,
        null,
        null,
        now,
        now);
  }

  private static OntologyCatalog ontology() {
    return new OntologyCatalog(
        "ontology-1",
        "1.0.0",
        List.of(new OntologyCatalog.Item("property-project", "物业项目", Map.of())),
        List.of(),
        List.of(new OntologyCatalog.Item("collection-rate", "收缴率", Map.of())),
        List.of(),
        List.of(),
        List.of(),
        List.of());
  }

  private static Object fieldValue(Map<String, Object> context, String key) {
    return ((Map<?, ?>) context.get(key)).get("value");
  }

  private static List<String> projectIds(Map<String, Object> context) {
    return ((List<?>) context.get("constraints"))
        .stream()
            .map(Map.class::cast)
            .filter(item -> "项目 ID".equals(item.get("label")))
            .map(item -> item.get("value").toString())
            .toList();
  }
}
