package com.dip3.ontologyagent.execution;

import com.dip3.ontologyagent.analysis.AnalysisSessionRepository;
import com.dip3.ontologyagent.agent.AgentTurn;
import com.dip3.ontologyagent.capability.api.ExecutionProgress;
import com.dip3.ontologyagent.easyv.internal.application.EasyVAnalysisModel;
import com.dip3.ontologyagent.easyv.internal.application.EasyVAnalysisModel.PlanDecision;
import com.dip3.ontologyagent.easyv.internal.application.EasyVAnalysisModel.PlanStatus;
import com.dip3.ontologyagent.easyv.internal.application.EasyVAnalysisModel.ComposedAnswer;
import com.dip3.ontologyagent.easyv.internal.application.EasyVAnalysisModel.Citation;
import com.dip3.ontologyagent.easyv.internal.application.EasyVObjectSelectionService;
import com.dip3.ontologyagent.easyv.internal.application.EasyVAgentTools;
import com.dip3.ontologyagent.action.api.ActionRuntime;
import com.dip3.ontologyagent.action.internal.application.ActionStore;
import com.dip3.ontologyagent.easyv.internal.application.EasyVObjectReadService;
import com.dip3.ontologyagent.easyv.internal.application.EasyVSchemeAssessmentService;
import com.dip3.ontologyagent.easyv.internal.application.EasyVScopeResolver;
import com.dip3.ontologyagent.easyv.internal.application.EasyVSemanticAgent;
import com.dip3.ontologyagent.easyv.internal.domain.EasyVGenerationOntology;
import com.dip3.ontologyagent.ingestion.api.DatasetVersionSetRegistry;
import com.dip3.ontologyagent.ingestion.api.DatasetVersionSet;
import com.dip3.ontologyagent.semantic.api.ObjectQueryPort;
import com.dip3.ontologyagent.semantic.api.SemanticModel;
import com.dip3.ontologyagent.semantic.api.SemanticQueryCompiler;
import com.dip3.ontologyagent.semantic.api.SemanticQueryPort.SemanticQueryResult;
import com.dip3.ontologyagent.semantic.api.SemanticQueryPort.DataCoverage;
import com.dip3.ontologyagent.semantic.api.SemanticQueryPort;
import com.dip3.ontologyagent.prompt.api.PromptCatalog;
import com.dip3.ontologyagent.semantic.api.SqlTemplateQueryPort;
import com.dip3.ontologyagent.ontology.OntologyCatalog;
import com.dip3.ontologyagent.support.JsonCodec;
import com.dip3.ontologyagent.analysis.AnalysisService;
import com.dip3.ontologyagent.auth.AccessScope;
import com.dip3.ontologyagent.auth.AuthSession;
import com.dip3.ontologyagent.auth.AuthIdentity;
import com.dip3.ontologyagent.auth.AuthSessionRepository;
import com.dip3.ontologyagent.auth.CookieSessionAuthenticator;
import com.dip3.ontologyagent.auth.IdentityAccountService;
import com.dip3.ontologyagent.capability.api.CapabilityRegistry;
import com.dip3.ontologyagent.support.BackendException;
import com.dip3.ontologyagent.integration.erp.ErpEvidenceMapper;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.UserMessage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import com.dip3.ontologyagent.support.MigrationTestSupport;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import jakarta.servlet.http.Cookie;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static com.dip3.ontologyagent.support.CapabilityTestFixtures.propertyBinding;
import static com.dip3.ontologyagent.support.CapabilityTestFixtures.easyvBinding;
import static com.dip3.ontologyagent.support.CapabilityTestFixtures.EASYV_ID;
import static com.dip3.ontologyagent.support.CapabilityTestFixtures.PROPERTY_ID;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@SpringBootTest(properties = {
        "dip3.worker.enabled=false",
        "dip3.easyv.enabled=true"
})
class MybatisPersistenceTest {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17.8-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.data.redis.url", () -> "redis://127.0.0.1:1");
        registry.add("spring.ai.openai.base-url", () -> "http://127.0.0.1:1");
        registry.add("spring.ai.openai.api-key", () -> "test-key");
        registry.add("spring.ai.openai.chat.model", () -> "test-model");
        registry.add("spring.ai.openai.chat.max-retries", () -> "0");
        registry.add("spring.ai.openai.chat.parallel-tool-calls", () -> "false");
        registry.add("dip3.ai.provider.mode", () -> "openai-compatible");
        registry.add("dip3.ai.provider.tool-calling", () -> "true");
        registry.add("dip3.ai.provider.structured-output", () -> "native-json-schema");
        registry.add("spring.ai.chat.memory.repository.jdbc.initialize-schema", () -> "never");
        registry.add("dip3.session-secret", () -> "test-session-secret-with-adequate-entropy");
        registry.add("dip3.redis-key-prefix", () -> "test");
        registry.add("dip3.cube.api-url", () -> "http://127.0.0.1:1/cubejs-api/v1");
        registry.add("dip3.cube.api-secret", () -> "cube-secret");
        registry.add("dip3.cube.timeout", () -> "1s");
        registry.add("dip3.neo4j.uri", () -> "bolt://127.0.0.1:1");
        registry.add("dip3.neo4j.username", () -> "neo4j");
        registry.add("dip3.neo4j.password", () -> "neo4j-test-password");
        registry.add("dip3.neo4j.database", () -> "neo4j");
        registry.add("dip3.worker.poll-delay", () -> "1s");
        registry.add("dip3.stream.poll-delay", () -> "10ms");
        registry.add("dip3.stream.timeout", () -> "1s");
    }

    @BeforeAll
    static void migrate() {
        MigrationTestSupport.migrate(POSTGRES);
    }

    @Autowired EasyVScopeResolver easyvScopes;
    @Autowired AnalysisSessionRepository sessions;
    @Autowired ExecutionRepository executions;
    @Autowired AgentInvocationRepository invocations;
    @Autowired InvocationEventRecorder invocationEvents;
    @Autowired AnalysisService analyses;
    @Autowired CapabilityRegistry capabilities;
    @Autowired JdbcTemplate jdbc;
    @Autowired ErpEvidenceMapper erpEvidence;
    @Autowired ChatMemory chatMemory;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired EasyVAgentTools easyvTools;
    @Autowired ActionStore blockActions;
    @Autowired WebApplicationContext webContext;
    @Autowired AuthSessionRepository authSessions;
    @Autowired CookieSessionAuthenticator cookieAuth;

    @Test
    @org.springframework.transaction.annotation.Transactional
    void promptAdminRoutesPublishAndRollbackWithLiveSessionAndOntology() throws Exception {
        String ontologyId = "ontology-java-multidomain-v2";
        jdbc.update("""
            insert into platform.ontology_versions
              (id,semver,display_name,status,published_at,created_by,created_at,updated_at)
            values (?, '2.0.0', 'Prompt 测试本体', 'deprecated', now(), 'test', now(), now())
            on conflict (id) do nothing
            """, ontologyId);
        var mvc = MockMvcBuilders.webAppContextSetup(webContext).build();
        var admin = authSessions.create(new AuthIdentity("prompt-admin", "Prompt 管理员",
            new AccessScope("org-1", List.of(), List.of(), List.of(IdentityAccountService.PLATFORM_ADMIN))));
        var analyst = authSessions.create(new AuthIdentity("prompt-analyst", "业务用户",
            new AccessScope("org-1", List.of(), List.of(), List.of("analyst"))));
        var adminCookie = new Cookie(CookieSessionAuthenticator.COOKIE_NAME, cookieAuth.createCookieValue(admin.sessionId()));
        var analystCookie = new Cookie(CookieSessionAuthenticator.COOKIE_NAME, cookieAuth.createCookieValue(analyst.sessionId()));
        String path = "/api/admin/prompts/easyv-chart-recommendation-planner/versions";
        String payload = """
            {"expectedActiveVersion":1,"ontologyVersionId":"ontology-java-multidomain-v2",
             "content":"对照实际用图时调用 {{templateId}}"}
            """;
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(post(path).cookie(analystCookie).contentType("application/json").content(payload))
            .andExpect(status().isForbidden());
        mvc.perform(post(path).cookie(adminCookie).contentType("application/json").content("{"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PROMPT_REQUEST_INVALID"));
        mvc.perform(get(path).cookie(adminCookie)).andExpect(status().isOk())
            .andExpect(jsonPath("$.activeVersion").value(1));
        jdbc.update("""
            insert into platform.ontology_versions (id,semver,display_name,status,created_by,created_at,updated_at)
            values ('prompt-review-draft', '0.0.1', '未发布本体', 'draft', 'test', now(), now())
            """);
        mvc.perform(post(path).cookie(adminCookie).contentType("application/json")
                .content(payload.replace(ontologyId, "prompt-review-draft")))
            .andExpect(status().isUnprocessableContent())
            .andExpect(jsonPath("$.code").value("ONTOLOGY_PIN_NOT_PUBLISHED"));
        mvc.perform(post(path).cookie(adminCookie).contentType("application/json").content(payload))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2))
            .andExpect(jsonPath("$.id").value("easyv-chart-recommendation-planner:2"))
            .andExpect(jsonPath("$.createdBy").value("prompt-admin"))
            .andExpect(jsonPath("$.createdAt").isString());
        mvc.perform(get(path).cookie(adminCookie)).andExpect(status().isOk())
            .andExpect(jsonPath("$.activeVersion").value(2))
            .andExpect(jsonPath("$.versions[0].createdBy").value("prompt-admin"))
            .andExpect(jsonPath("$.versions[1].createdBy").value("migration"));
        mvc.perform(post(path + "/1/activate").cookie(adminCookie).contentType("application/json")
                .content("{\"expectedActiveVersion\":2}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        mvc.perform(get(path).cookie(adminCookie)).andExpect(status().isOk())
            .andExpect(jsonPath("$.activeVersion").value(1)).andExpect(jsonPath("$.versions.length()").value(2));
    }

    @Test
    void blockActionReusesConcurrentPreparationAndFencesExpiredConfirmation() throws Exception {
        String userId = "action-user-" + UUID.randomUUID();
        AuthSession owner = new AuthSession("auth-action", userId, "测试用户",
                new AccessScope("org-action", List.of(), List.of(), List.of("analyst")), Instant.MAX);
        var session = sessions.create(owner, "调整区域文案", Map.of());
        String invocation = invocations.start(session.id(), "action-execution-" + UUID.randomUUID(), userId,
                "easyv-semantic-agent", "preview_block_improvement", "subtool", null, Map.of(), "trace-action");
        invocations.succeed(invocation, Map.of());
        String type = "easyv-block-improvement";
        var proposal = new ActionRuntime.Proposal(type, invocation, "preview_block_improvement");
        var start = new CountDownLatch(1);
        java.util.concurrent.Callable<ActionRuntime.Action> prepare = () -> {
            start.await();
            return blockActions.create(proposal, session.id(), userId, Map.of("title", "首个预览"));
        };
        ActionRuntime.Action first;
        try (var submitters = Executors.newFixedThreadPool(2)) {
            var firstPreparation = submitters.submit(prepare);
            var secondPreparation = submitters.submit(prepare);
            start.countDown();
            first = firstPreparation.get(15, TimeUnit.SECONDS);
            assertEquals(first.id(), secondPreparation.get(15, TimeUnit.SECONDS).id());
        }
        assertEquals(1, jdbc.queryForObject("select count(*) from platform.easyv_block_actions where invocation_id=?",
                Integer.class, invocation));
        var firstClaim = blockActions.claim(first.id()).orElseThrow();
        assertTrue(blockActions.claim(first.id()).isEmpty());
        blockActions.finish(first.id(), firstClaim.at(), new ActionRuntime.Outcome("conflict", Map.of(), "源前态已变更"));
        var retry = blockActions.create(proposal, session.id(), userId, Map.of("title", "新的实时预览"));
        assertNotEquals(first.id(), retry.id());
        assertEquals(Map.of("title", "新的实时预览"), retry.prepared());
        assertEquals("conflict", blockActions.require(type, first.id(), session.id(), userId).status());

        var expiredClaim = blockActions.claim(retry.id()).orElseThrow();
        jdbc.update("update platform.easyv_block_actions set updated_at=now()-interval '61 seconds' where id=?", retry.id());
        var currentClaim = blockActions.claim(retry.id()).orElseThrow();
        assertFalse(expiredClaim.recovery());
        assertTrue(currentClaim.recovery());
        assertEquals("ACTION_STATE_CONFLICT", assertThrows(BackendException.class,
                () -> blockActions.finish(retry.id(), expiredClaim.at(), new ActionRuntime.Outcome("unknown", Map.of(), "过期确认晚到"))).code());
        blockActions.finish(retry.id(), currentClaim.at(), new ActionRuntime.Outcome("verified", Map.of("readBack", true), null));
        assertEquals("verified", blockActions.require(type, retry.id(), session.id(), userId).status());
    }

    @Test
    void mybatisMappingsPreserveScopeIdempotencyLeaseEventsSnapshotAndAudit() {
        String userId = "user-" + UUID.randomUUID();
        AuthSession owner = new AuthSession("auth-1", userId, "测试用户",
                new AccessScope("org-1", List.of("project-1"), List.of(), List.of("analyst")),
                Instant.now().plusSeconds(3600));
        var session = sessions.create(owner, "分析项目收缴率", Map.of("state", "missing"));
        var loaded = sessions.findOwned(session.id(), owner).orElseThrow();
        assertEquals(List.of("project-1"), loaded.scope().projectIds());
        assertEquals("missing", loaded.savedContext().get("state"));

        ExecutionSubmission submission = executions.submit(loaded, "same-request", "trace-1",
                propertyBinding(owner, "ontology-1"));
        String executionId = submission.executionId();
        assertTrue(submission.created());
        ExecutionSubmission replay = executions.submit(loaded, "same-request", "trace-2",
                propertyBinding(owner, "ontology-2"));
        assertEquals(executionId, replay.executionId());
        assertFalse(replay.created());
        ExecutionJob job = executions.claim("worker-1", Duration.ofMinutes(1)).orElseThrow();
        assertEquals(executionId, job.executionId());
        assertEquals(List.of("project-1"), job.projectIds());
        assertEquals(1, job.attemptCount());
        assertEquals(2, job.maxAttempts());
        assertEquals("ontology-1", job.ontologyVersionId());
        assertEquals("property", job.capabilityBinding().id().domainKey());
        assertEquals("collection-rate-analysis", job.capabilityBinding().id().capabilityKey());
        assertEquals("org-1", job.capabilityBinding().resolvedScope().values().get("organizationId"));
        assertEquals("worker-1", job.workerId());
        assertTrue(executions.claim("worker-2", Duration.ofMinutes(1)).isEmpty());
        BackendException wrongLeaseOwner = assertThrows(BackendException.class,
                () -> executions.renewLease(executionId, "worker-2", Duration.ofMinutes(1)));
        assertEquals("JOB_LEASE_LOST", wrongLeaseOwner.code());
        executions.renewLease(executionId, "worker-1", Duration.ofMinutes(1));

        ExecutionEvent first = executions.append(userId, event(session.id(), executionId, "processing", "trace-1"));
        assertEquals(1, first.sequence());

        String invocation = invocations.start(session.id(), executionId, userId, "main-agent",
                "analysis_workflow", "workflow-tool", null, Map.of("metric", "collection-rate"), "trace-1");
        invocations.succeed(invocation, Map.of("evidenceCount", 3));
        assertEquals(1, invocations.count(executionId, "workflow-tool", "analysis_workflow"));
        invocations.startAgentRun(session.id(), executionId, userId, Map.of("attemptCount", 1), "trace-1");
        BackendException duplicateAgentRun = assertThrows(BackendException.class,
                () -> invocations.startAgentRun(session.id(), executionId, userId,
                        Map.of("attemptCount", 2), "trace-1"));
        assertEquals("AGENT_RUN_ALREADY_STARTED", duplicateAgentRun.code());

        AuthSession wrongScope = new AuthSession("auth-2", userId, "测试用户",
                new AccessScope("org-2", List.of("project-1"), List.of(), List.of("analyst")),
                Instant.now().plusSeconds(3600));
        BackendException denied = assertThrows(BackendException.class,
                () -> analyses.events(session.id(), executionId, wrongScope, 0));
        assertEquals("SESSION_NOT_FOUND", denied.code());

        Instant now = Instant.now();
        ExecutionSnapshot completion = new ExecutionSnapshot(executionId, session.id(), userId, null, "ontology-1",
                Map.of("ontologyVersionId", "ontology-1", "source", "grounded-context"),
                propertyBinding(owner, "ontology-1").snapshot(),
                "completed", Map.of("mode", "multi-step", "_executionContract",
                        ExecutionRepository.EXECUTION_CONTRACT), List.of(),
                Map.of("causes", List.of()), List.of(Map.of("type", "markdown")),
                Map.of("summary", "done", "status", "completed", "updatedAt", now.toString()), null,
                null, "trace-1", now, now);
        ExecutionEvent terminal = event(session.id(), executionId, "completed", "trace-1");
        BackendException staleWorker = assertThrows(BackendException.class,
                () -> executions.completeAtomically(userId, "worker-2", terminal, completion,
                        Map.of("workflowInvocations", 1)));
        assertEquals("JOB_STATE_CONFLICT", staleWorker.code());
        assertEquals(1, analyses.events(session.id(), executionId, owner, 0).size());
        assertTrue(executions.findSnapshot(session.id(), executionId, userId).isEmpty());
        executions.completeAtomically(userId, "worker-1", terminal, completion, Map.of("workflowInvocations", 1));

        List<ExecutionEvent> resumed = analyses.events(session.id(), executionId, owner, 1);
        assertEquals(1, resumed.size());
        assertEquals(terminal.id(), resumed.getFirst().id());
        assertEquals(2, resumed.getFirst().sequence());
        ExecutionSnapshot snapshot = executions.findSnapshot(session.id(), executionId, userId).orElseThrow();
        assertEquals(2, snapshot.stepResults().size());
        assertEquals("trace-1", snapshot.traceId());
        assertEquals("grounded-context", snapshot.ontologyVersionBinding().get("source"));
        assertEquals(propertyBinding(owner, "ontology-1").snapshot(), snapshot.capabilityBinding());
        assertNull(snapshot.failurePoint());

        BackendException conflict = assertThrows(BackendException.class, () -> executions.completeAtomically(userId,
                "worker-1", event(session.id(), executionId, "completed", "trace-2"), completion,
                Map.of("workflowInvocations", 1)));
        assertEquals("JOB_STATE_CONFLICT", conflict.code());
        assertEquals(2, analyses.events(session.id(), executionId, owner, 0).size());
        assertEquals("trace-1", executions.findSnapshot(session.id(), executionId, userId).orElseThrow().traceId());
    }

    @Test
    void mybatisRoundTripsAnEasyVBindingThroughTheQueuedJobPayload() {
        String suffix = UUID.randomUUID().toString();
        String userId = "123";
        AuthSession owner = new AuthSession("auth-easyv-" + suffix, userId, "测试用户",
                new AccessScope("easyv-org-" + suffix, List.of(), List.of(), List.of("EASYV_ANALYST")),
                Instant.now().plusSeconds(3600));
        String versionSetId = "easyv-set-" + suffix;
        var selected = new com.dip3.ontologyagent.semantic.api.InitialObjectSelection(versionSetId, List.of(
                new ObjectQueryPort.Reference("easyv-prototype-layout", "app-a", "layouts"),
                new ObjectQueryPort.Reference("easyv-prototype-layout", "app-b", "layouts")));
        var session = sessions.create(owner, "对照所选大屏的用图", Map.of(
                "_executionContract", ExecutionRepository.EXECUTION_CONTRACT,
                "initialObjectSelection", selected.snapshot(),
                "readOnlySelection", true,
                "_capabilityId", Map.of("domainKey", EASYV_ID.domainKey(), "capabilityKey", EASYV_ID.capabilityKey())));
        var expected = easyvBinding(owner, "ontology-v2");
        jdbc.update("""
                insert into ingestion.dataset_version_sets
                  (set_id,status,captured_at,frozen_at,created_by,created_at)
                values (?,'frozen',now(),now(),'test',now())
                """, versionSetId);

        ExecutionSubmission submission = executions.submit(session, "easyv-roundtrip-" + suffix,
                "trace-easyv-" + suffix, expected, versionSetId);
        ExecutionJob reloaded = executions.claim("worker-easyv-" + suffix, Duration.ofMinutes(1)).orElseThrow();

        assertEquals(submission.executionId(), reloaded.executionId());
        assertEquals("ontology-v2", reloaded.ontologyVersionId());
        assertEquals(EASYV_ID, reloaded.capabilityBinding().id());
        assertEquals("easyv", reloaded.capabilityBinding().resolvedScope().domainKey());
        assertEquals(2, reloaded.capabilityBinding().resolvedScope().schemaVersion());
        assertEquals(Map.of("userId", "123", "accessMode", "all"),
                reloaded.capabilityBinding().resolvedScope().values());
        assertEquals(expected.scopeSnapshotRef(submission.executionId()),
                reloaded.capabilityBinding().scopeSnapshotRef(submission.executionId()));
        assertEquals(expected.snapshot(), reloaded.capabilityBinding().snapshot());
        assertEquals(Map.of("initialObjectSelection", selected.snapshot(), "readOnlySelection", true), reloaded.effectiveContext());
        assertEquals(versionSetId, reloaded.datasetVersionSetId());
        assertEquals(versionSetId, jdbc.queryForObject(
                "select dataset_version_set_id from platform.jobs where id=?", String.class,
                submission.executionId()));

        executions.fail(reloaded.executionId(), reloaded.workerId(), "TEST_END", "test cleanup",
                reloaded.traceId());
    }

    @Test
    void easyVMultiStepQueriesPersistFullChildAuditWithFrozenScopeAndParent() {
        String suffix = UUID.randomUUID().toString();
        long accountId = jdbc.queryForObject("insert into identity.accounts(account,display_name,organization_id) values (?,?,?) returning id", Long.class, "multi-" + suffix, "测试用户", "easyv-test-" + suffix);
        jdbc.update("insert into identity.role_grants(account_id,role_code) values (?,'PLATFORM_ADMIN')", accountId);
        AuthSession owner = new AuthSession("auth-multi-" + suffix, String.valueOf(accountId), "测试用户",
                new AccessScope("easyv-test-" + suffix, List.of(), List.of(), List.of("PLATFORM_ADMIN")), Instant.MAX);
        var session = sessions.create(owner, "查询任务数后按状态排查", Map.of());
        var binding = easyvBinding(owner, "ontology-multi");
        String setId = "multi-set-" + suffix;
        jdbc.update("insert into ingestion.dataset_version_sets (set_id,status,captured_at,frozen_at,created_by,created_at) values (?,'frozen',now(),now(),'test',now())", setId);
        String executionId = executions.submit(session, "multi-query-" + suffix, "trace-multi", binding, setId).executionId();
        ExecutionJob job = executions.claim("worker-multi-" + suffix, Duration.ofMinutes(1)).orElseThrow();
        assertEquals(executionId, job.executionId());
        var semantic = SemanticModel.discover();
        var model = mock(EasyVAnalysisModel.class);
        var queries = mock(SemanticQueryPort.class);
        var datasets = mock(DatasetVersionSetRegistry.class);
        var selection = mock(EasyVObjectSelectionService.class);
        var agent = new EasyVSemanticAgent(model, semantic,
                new SemanticQueryCompiler(semantic), queries, datasets, invocationEvents, selection, easyvTools);
        var products = EasyVGenerationOntology.REQUIRED_DATA_PRODUCT_KEYS;
        Map<String, String> versions = products.stream().collect(java.util.stream.Collectors.toMap(key -> key, key -> "frozen-" + key));
        Instant anchor = Instant.parse("2026-10-04T00:00:00Z");
        when(datasets.requireFrozen(setId, products)).thenReturn(new DatasetVersionSet(
                setId, versions, anchor, DatasetVersionSet.Status.FROZEN, anchor, anchor, "test"));
        var time = Map.of("expression", Map.of("sourceText", "全部", "kind", "all"));
        var first = Map.of("object", "easyv-forge-task", "measures", List.of("count"), "time", time);
        var second = Map.of("object", "easyv-forge-task", "measures", List.of("count"), "dimensions", List.of("status"), "time", time);
        when(model.plan(any())).thenReturn(
                new PlanDecision(PlanStatus.READY, List.of(Map.of("tool", "query_metrics", "input", Map.of("intent", first))), null, List.of()),
                new PlanDecision(PlanStatus.READY, List.of(Map.of("tool", "query_metrics", "input", Map.of("intent", second))), null, List.of()),
                new PlanDecision(PlanStatus.FINISHED, List.of(), null, List.of()));
        when(queries.execute(any(), any())).thenReturn(
                new SemanticQueryResult(List.of(Map.of("count", 3)), List.of(), "select frozen-q1"),
                new SemanticQueryResult(List.of(Map.of("status", "failed", "count", 1)), List.of(), "select frozen-q2"));
        when(queries.coverage(any(), any())).thenReturn(
                new DataCoverage(LocalDate.parse("2026-10-01"), LocalDate.parse("2026-10-03")));
        when(model.compose(any(), any())).thenReturn(
                new ComposedAnswer("失败 1 个任务", List.of(
                        new Citation("q2", 0, "count")), List.of(), List.of(), List.of()));
        var turn = new AgentTurn(ExecutionRepository.INITIAL_EXECUTION_CONTRACT,
                session.id(), session.questionText(), null, null, Map.of(), Map.of(), anchor);
        var ontology = new OntologyCatalog("ontology-multi", "1.0.0", List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
        var result = agent.execute(owner, turn, executionId, ontology, setId, binding.resolvedScope(), "trace-multi", job.workerId(),
                ExecutionProgress.NOOP);
        assertEquals(3, result.evidence().size());
        String rootId = jdbc.queryForObject("select id from platform.agent_invocations where execution_id=? and parent_invocation_id is null", String.class, executionId);
        var children = jdbc.queryForList("select parent_invocation_id,status,input::text,output::text from platform.agent_invocations where execution_id=? and tool_name='query_metrics' order by input->>'id'", executionId);
        assertEquals(2, children.size());
        var json = new JsonCodec();
        for (int i = 0; i < children.size(); i++) {
            var row = children.get(i);
            assertEquals(rootId, row.get("parent_invocation_id"));
            assertEquals("completed", row.get("status"));
            var input = json.map(row.get("input"));
            assertEquals("q" + (i + 1), input.get("id"));
            assertEquals(1, input.get("toolVersion"));
            assertEquals(versions, input.get("productVersions"));
            assertEquals(Map.of("all", true, "values", Map.of()), input.get("scope"));
            assertNull(input.get("from"));
            assertEquals("2026-10-04", input.get("to"));
            var output = json.map(row.get("output"));
            assertEquals("select frozen-q" + (i + 1), output.get("sql"));
            assertEquals(Map.of("from", "2026-10-01", "to", "2026-10-03"), output.get("coverage"));
        }
        assertEquals(List.of(Map.of("status", "failed", "count", 1)), json.map(children.get(1).get("output")).get("rows"));
        executions.fail(executionId, job.workerId(), "TEST_END", "test cleanup", "trace-multi");
    }

    @Test
    void objectAndAssessmentChildrenPersistFrozenOutputsAndReplayTraceWithRealWorkerIdentity() {
        String suffix = UUID.randomUUID().toString();
        String org = "objects-" + suffix;
        long accountId = jdbc.queryForObject("insert into identity.accounts(account,display_name,organization_id) values (?,?,?) returning id", Long.class, "objects-" + suffix, "测试用户", org);
        jdbc.update("insert into identity.role_grants(account_id,role_code) values (?,'PLATFORM_ADMIN')", accountId);
        AuthSession worker = new AuthSession("worker", String.valueOf(accountId), "测试用户", new AccessScope(org, List.of(), List.of(), List.of()), Instant.MAX);
        var session = sessions.create(worker, "比较区域方案", Map.of());
        var binding = easyvBinding(worker, "ontology-objects");
        String setId = "objects-set-" + suffix;
        jdbc.update("insert into ingestion.dataset_version_sets (set_id,status,captured_at,frozen_at,created_by,created_at) values (?,'frozen',now(),now(),'test',now())", setId);
        String executionId = executions.submit(session, "objects-query-" + suffix, "trace-objects", binding, setId).executionId();
        var job = executions.claim("worker-objects-" + suffix, Duration.ofMinutes(1)).orElseThrow();
        assertEquals(executionId, job.executionId());
        var semantic = SemanticModel.discover();
        var model = mock(EasyVAnalysisModel.class);
        var objects = mock(EasyVObjectReadService.class);
        var assessments = mock(EasyVSchemeAssessmentService.class);
        var datasets = mock(DatasetVersionSetRegistry.class);
        var selection = new EasyVObjectSelectionService(null, null, null, semantic);
        Map<String, String> versions = new java.util.HashMap<>(EasyVGenerationOntology.REQUIRED_DATA_PRODUCT_KEYS.stream().collect(java.util.stream.Collectors.toMap(k -> k, k -> "frozen-" + k)));
        for (String key : List.of("easyv-prototype-layout", "easyv-prototype-block", "easyv-prototype-component")) versions.put(key, "frozen-" + key);
        var anchor = Instant.parse("2026-10-04T00:00:00Z");
        when(datasets.requireFrozen(setId, EasyVGenerationOntology.REQUIRED_DATA_PRODUCT_KEYS)).thenReturn(new DatasetVersionSet(setId, versions, anchor, DatasetVersionSet.Status.FROZEN, anchor, anchor, "test"));
        var ref = new ObjectQueryPort.Reference("easyv-prototype-block", "a:b", "frozen-easyv-prototype-block");
        when(objects.readDuringExecution(any(), any(), any())).thenReturn(new EasyVObjectReadService.Result(executionId, setId, "ontology-objects",
                new ObjectQueryPort.Page(ref.objectKey(), List.of(new ObjectQueryPort.Row(ref, Map.of("appId", "a", "blockKey", "a:b"))), 50, 0, false), null,
                new EasyVObjectReadService.ObjectTypeView(ref.objectKey(), "原型区域", List.of(), List.of()), Map.of(), null, null, Map.of()));
        when(assessments.assessDuringExecution(any(), any(), any())).thenAnswer(call -> new EasyVSchemeAssessmentService.Result("assessment", call.getArgument(2), "ontology-objects", versions,
                "unassessable", "SCHEME_LIBRARY_NOT_RETAINED", null, List.of(), null));
        when(model.plan(any())).thenReturn(new PlanDecision(PlanStatus.READY, List.of(Map.of("tool", "query_objects", "input", Map.of("objectKey", ref.objectKey()))), null, List.of()),
                new PlanDecision(PlanStatus.READY, List.of(Map.of("tool", "assess_scheme", "input", Map.of("handle", "o1"))), null, List.of()), new PlanDecision(PlanStatus.FINISHED, List.of(), null, List.of()));
        when(model.compose(any(), any())).thenReturn(new ComposedAnswer("尚未保留方案库", List.of(new Citation("q2", 0, "reason")), List.of(), List.of(), List.of()));
        var tools = new EasyVAgentTools(objects, assessments, selection, easyvScopes, semantic, new JsonCodec(), mock(SqlTemplateQueryPort.class), mock(PromptCatalog.class));
        var agent = new EasyVSemanticAgent(model, semantic, new SemanticQueryCompiler(semantic), mock(SemanticQueryPort.class), datasets, invocationEvents, selection, tools);
        var result = agent.execute(worker, new AgentTurn(ExecutionRepository.INITIAL_EXECUTION_CONTRACT, session.id(), session.questionText(), null, null, Map.of(), Map.of(), anchor), executionId,
                new OntologyCatalog("ontology-objects", "1", List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of()), setId, binding.resolvedScope(), "trace-objects", job.workerId(), ExecutionProgress.NOOP);
        var children = jdbc.queryForList("select parent_invocation_id,status,tool_name,input::text,output::text from platform.agent_invocations where execution_id=? and kind='subtool' order by input->>'id'", executionId);
        assertEquals(2, children.size());
        assertEquals(children.getFirst().get("parent_invocation_id"), children.getLast().get("parent_invocation_id"));
        var json = new JsonCodec();
        assertEquals("completed", children.getLast().get("status"));
        assertEquals("assess_scheme", children.getLast().get("tool_name"));
        var input = json.map(children.getLast().get("input"));
        assertEquals(versions, input.get("productVersions"));
        assertEquals(1, input.get("toolVersion"));
        var output = json.map(children.getLast().get("output"));
        assertEquals("SCHEME_LIBRARY_NOT_RETAINED", output.get("reason"));
        assertEquals(setId, ((Map<?, ?>) output.get("selection")).get("datasetVersionSetId"));
        assertEquals(2, ((List<?>) ((Map<?, ?>) result.plan().get("_resolvedContext")).get("toolCalls")).size());
        executions.fail(executionId, job.workerId(), "TEST_END", "test cleanup", "trace-objects");
    }

    @Test
    void enabledSpringContextWiresBothDomainRegistrations() {
        assertEquals(PROPERTY_ID, capabilities.selectInitial("分析项目收缴率"));
        assertEquals(EASYV_ID, capabilities.selectInitial("分析 EasyV 大屏生成质量"));
    }

    @Test
    void javaWorkerNeverClaimsATypeScriptJobWithoutTheJavaContractMarker() {
        String suffix = UUID.randomUUID().toString();
        String userId = "isolated-user-" + suffix;
        String organizationId = "isolated-org-" + suffix;
        AuthSession owner = new AuthSession("auth-" + suffix, userId, "测试用户",
                new AccessScope(organizationId, List.of("project-" + suffix), List.of(), List.of("analyst")),
                Instant.now().plusSeconds(3600));
        var session = sessions.create(owner, "分析项目收缴率", Map.of());
        String foreignExecutionId = "ts-execution-" + suffix;
        Instant older = Instant.now().minusSeconds(60);
        jdbc.update("""
                insert into platform.jobs
                (id,type,status,payload,attempt_count,max_attempts,available_at,dispatch_status,
                 owner_user_id,organization_id,session_id,origin_correlation_id,created_at,updated_at)
                values (?,'analysis-execution','queued',cast(? as jsonb),0,2,?,'published',?,?,?,?,?,?)
                """, foreignExecutionId, "{\"sessionId\":\"" + session.id() + "\"}", Timestamp.from(older),
                userId, organizationId, session.id(), "trace-ts", Timestamp.from(older), Timestamp.from(older));
        assertTrue(executions.findOwnedJob(session.id(), foreignExecutionId, userId).isEmpty());

        ExecutionSubmission javaSubmission = executions.submit(session, "java", "trace-java",
                propertyBinding(owner, "ontology-pinned"));
        ExecutionJob claimed = executions.claim("worker-java", Duration.ofMinutes(1)).orElseThrow();

        assertEquals(javaSubmission.executionId(), claimed.executionId());
        assertEquals("ontology-pinned", claimed.ontologyVersionId());
        executions.fail(claimed.executionId(), "worker-java", "TEST_END", "test cleanup", "trace-java");
        assertEquals("queued", jdbc.queryForObject("select status from platform.jobs where id=?",
                String.class, foreignExecutionId));
    }

    @Test
    void malformedJavaJobIsFailedOnceAndNeverLeftInTheLeaseLoop() {
        String suffix = UUID.randomUUID().toString();
        String executionId = "malformed-java-" + suffix;
        Instant createdAt = Instant.now().minusSeconds(120);
        String payload = """
                {"executionContract":"java-initial-v1","projectIds":["project-1"],"areaIds":[],
                 "questionText":"分析项目收缴率","traceId":"trace-malformed"}
                """;
        jdbc.update("""
                insert into platform.jobs
                (id,type,status,payload,attempt_count,max_attempts,available_at,dispatch_status,
                 owner_user_id,organization_id,session_id,origin_correlation_id,created_at,updated_at)
                values (?,'analysis-execution','queued',cast(? as jsonb),0,2,?,'published',?,?,?,?,?,?)
                """, executionId, payload, Timestamp.from(createdAt), "malformed-user", "malformed-org",
                "malformed-session", "trace-malformed", Timestamp.from(createdAt), Timestamp.from(createdAt));

        BackendException error = assertThrows(BackendException.class,
                () -> executions.claim("worker-malformed", Duration.ofMinutes(1)));

        assertEquals("JOB_PAYLOAD_INVALID", error.code());
        assertEquals("failed", jdbc.queryForObject("select status from platform.jobs where id=?",
                String.class, executionId));
        assertTrue(executions.claim("worker-malformed", Duration.ofMinutes(1)).isEmpty());
    }

    @Test
    void invocationTransitionRollsBackWhenItsAuditEventCannotBeAppended() {
        String suffix = UUID.randomUUID().toString();
        String userId = "audit-user-" + suffix;
        AuthSession owner = new AuthSession("auth-" + suffix, userId, "测试用户",
                new AccessScope("org-" + suffix, List.of("project-" + suffix), List.of(), List.of("analyst")),
                Instant.now().plusSeconds(3600));
        var session = sessions.create(owner, "分析 2026 年 1 月项目收缴率", Map.of());
        String executionId = executions.submit(session, "audit", "trace-audit",
                propertyBinding(owner, "ontology-1")).executionId();
        ExecutionJob job = executions.claim("worker-audit", Duration.ofMinutes(1)).orElseThrow();
        String invocationId = invocations.start(session.id(), executionId, userId, "analysis-workflow",
                "cube.semantic-query", "subtool", null, Map.of(), "trace-audit");
        ExecutionEvent event = event(session.id(), executionId, "processing", "trace-audit");
        executions.append(userId, event);

        assertThrows(RuntimeException.class,
                () -> invocationEvents.succeed(invocationId, Map.of("rowCount", 1), userId, job.workerId(), event));

        assertEquals("running", jdbc.queryForObject(
                "select status from platform.agent_invocations where id=?", String.class, invocationId));
        assertEquals(1L, jdbc.queryForObject(
                "select count(*) from platform.analysis_execution_events where execution_id=?",
                Long.class, executionId));
    }

    @Test
    void expiredLeaseTokenCannotRenewOrCommitBeforeOrAfterReclaim() {
        String suffix = UUID.randomUUID().toString();
        AuthSession owner = new AuthSession("auth-" + suffix, "lease-user-" + suffix, "测试用户",
                new AccessScope("org-" + suffix, List.of("project-" + suffix), List.of(), List.of("analyst")),
                Instant.now().plusSeconds(3600));
        var session = sessions.create(owner, "分析 2026 年 1 月项目收缴率", Map.of());
        String executionId = executions.submit(session, "lease", "trace-lease",
                propertyBinding(owner, "ontology-1")).executionId();
        ExecutionJob first = executions.claim("worker:first", Duration.ofMinutes(1)).orElseThrow();
        String invocationId = invocations.start(session.id(), executionId, owner.userId(), "main-agent",
                "main-agent", "agent-run", null, Map.of(), "trace-lease");
        jdbc.update("update platform.jobs set locked_until=now()-interval '1 second' where id=?", executionId);

        BackendException expired = assertThrows(BackendException.class,
                () -> executions.renewLease(executionId, first.workerId(), Duration.ofMinutes(1)));
        assertEquals("JOB_LEASE_LOST", expired.code());
        BackendException expiredComplete = assertThrows(BackendException.class,
                () -> executions.complete(executionId, first.workerId(), Map.of()));
        assertEquals("JOB_STATE_CONFLICT", expiredComplete.code());
        BackendException expiredFail = assertThrows(BackendException.class,
                () -> executions.fail(executionId, first.workerId(), "STALE", "stale", "trace-lease"));
        assertEquals("JOB_STATE_CONFLICT", expiredFail.code());
        BackendException staleAudit = assertThrows(BackendException.class,
                () -> invocationEvents.succeedWhileLeased(invocationId, Map.of(), executionId, first.workerId()));
        assertEquals("JOB_LEASE_LOST", staleAudit.code());
        assertEquals("running", jdbc.queryForObject(
                "select status from platform.agent_invocations where id=?", String.class, invocationId));

        ExecutionJob second = executions.claim("worker:second", Duration.ofMinutes(1)).orElseThrow();
        assertEquals(1, invocationEvents.interruptRunningWhileLeased(executionId, second.workerId()));
        assertEquals("failed", jdbc.queryForObject(
                "select status from platform.agent_invocations where id=?", String.class, invocationId));
        assertEquals("AGENT_EXECUTION_INTERRUPTED", jdbc.queryForObject(
                "select error_code from platform.agent_invocations where id=?", String.class, invocationId));
        BackendException staleCommit = assertThrows(BackendException.class,
                () -> executions.complete(executionId, first.workerId(), Map.of()));
        assertEquals("JOB_STATE_CONFLICT", staleCommit.code());
        executions.fail(executionId, second.workerId(), "TEST_END", "test cleanup", "trace-lease");
    }

    @Test
    void erpEvidenceUsesTheGovernedReceivableCohortAndPaymentDateRules() {
        long base = Math.floorMod(UUID.randomUUID().getMostSignificantBits(), 100_000_000L) * 100;
        String suffix = UUID.randomUUID().toString();
        String projectId = "erp-project-" + suffix;
        String chargeItemId = "erp-item-" + suffix;
        String excludedItemId = "erp-item-excluded-" + suffix;
        String detailId = "erp-detail-" + suffix;
        jdbc.update("""
                insert into erp_staging.dw_datacenter_chargeitem
                (record_id,organization_id,charge_item_id,charge_item_name,charge_item_type)
                values (?,?,?,?,?),(?,?,?,?,?)
                """, base + 1, "child-org", chargeItemId, "物业费", "1",
                base + 2, "child-org", excludedItemId, "非物业费", "2");
        jdbc.update("""
                insert into erp_staging.dw_datacenter_charge
                (record_id,organization_id,charge_detail_id,precinct_id,precinct_name,charge_item_id,
                 should_account_book,actual_charge_sum,arrears,is_check,is_delete)
                values (?,?,?,?,?,?,?,?,?,?,?),(?,?,?,?,?,?,?,?,?,?,?),(?,?,?,?,?,?,?,?,?,?,?),
                       (?,?,?,?,?,?,?,?,?,?,?)
                """,
                base + 10, "child-org", detailId, projectId, "子组织项目", chargeItemId,
                202601, new BigDecimal("100"), new BigDecimal("60"), "审核通过", 0,
                base + 11, "child-org", "deleted-" + suffix, projectId, "子组织项目", chargeItemId,
                202601, new BigDecimal("900"), new BigDecimal("900"), "审核通过", 1,
                base + 12, "child-org", "unchecked-" + suffix, projectId, "子组织项目", chargeItemId,
                202601, new BigDecimal("800"), new BigDecimal("800"), "待审核", 0,
                base + 13, "child-org", "wrong-type-" + suffix, projectId, "子组织项目", excludedItemId,
                202601, new BigDecimal("700"), new BigDecimal("700"), "审核通过", 0);
        jdbc.update("""
                insert into erp_staging.dw_datacenter_bill
                (record_id,organization_id,charge_detail_id,precinct_id,precinct_name,charge_paid,operator_date,
                 is_enter_account,subject_code,is_delete,precinct_collection_type,refund_status)
                 values (?,?,?,?,?,?,?,?,?,?,?,?),(?,?,?,?,?,?,?,?,?,?,?,?),(?,?,?,?,?,?,?,?,?,?,?,?),
                        (?,?,?,?,?,?,?,?,?,?,?,?),(?,?,?,?,?,?,?,?,?,?,?,?),(?,?,?,?,?,?,?,?,?,?,?,?)
                """,
                base + 20, "child-org", detailId, projectId, "子组织项目", new BigDecimal("40"),
                Timestamp.valueOf("2026-01-15 12:00:00"), "1", "已缴款", 0, 0, null,
                base + 21, "child-org", detailId, projectId, "子组织项目", new BigDecimal("500"),
                Timestamp.valueOf("2026-02-01 00:00:00"), "1", "已缴款", 0, 0, null,
                base + 22, "child-org", detailId, projectId, "子组织项目", new BigDecimal("400"),
                Timestamp.valueOf("2026-01-10 00:00:00"), "1", "已缴款", 1, 0, null,
                base + 23, "child-org", detailId, projectId, "子组织项目", new BigDecimal("300"),
                Timestamp.valueOf("2026-01-10 00:00:00"), "1", "已缴款", 0, 0, "待退款",
                 base + 24, "child-org", detailId, projectId, "子组织项目", new BigDecimal("200"),
                 Timestamp.valueOf("2026-01-10 00:00:00"), "1", "无效科目", 0, 0, null,
                 base + 25, "child-org", detailId, projectId, "子组织项目", new BigDecimal("600"),
                 OffsetDateTime.parse("2026-01-31T20:00:00Z"), "1", "已缴款", 0, 0, null);

        var rows = erpEvidence.byProjects(new String[]{projectId},
                LocalDate.parse("2026-01-01"), LocalDate.parse("2026-01-31"));

        assertEquals(1, rows.size());
        assertEquals(0, rows.getFirst().receivableAmount.compareTo(new BigDecimal("100")));
        assertEquals(0, rows.getFirst().paidAmount.compareTo(new BigDecimal("40")));
        assertEquals(0, rows.getFirst().arrearsAmount.compareTo(new BigDecimal("60")));
    }

    @Test
    void followUpJobsUseAnIsolatedContractIdempotencyDomainAndSnapshotRead() {
        String userId = "follow-up-user-" + UUID.randomUUID();
        AuthSession owner = new AuthSession("auth-follow-up", userId, "追问用户",
                new AccessScope("org-1", List.of("project-1"), List.of(), List.of("analyst")),
                Instant.now().plusSeconds(3600));
        var session = sessions.create(owner, "分析 2026 年 1 月项目收缴率", Map.of());
        Map<String, Object> context = Map.of("timeRange",
                Map.of("label", "时间范围", "value", "2026年1月", "state", "confirmed"));
        Map<String, Object> referencedConclusion = Map.of("title", "上一轮结论", "summary", "收缴率下降。");
        var originalAssets = Map.<String, Object>of("skill", Map.of("promptVersionId", "prompt:1"));
        var newlyPublishedAssets = Map.<String, Object>of("skill", Map.of("promptVersionId", "prompt:2"));

        ExecutionSubmission first = executions.submitFollowUp(session, "follow-up-1", "execution-root",
                "为什么下降", referencedConclusion, context, "same-request", "trace-follow-up",
                propertyBinding(owner, "ontology-1"), null, originalAssets);
        ExecutionSubmission replay = executions.submitFollowUp(session, "follow-up-1", "execution-root",
                "为什么下降", referencedConclusion, context, "same-request", "trace-replayed",
                propertyBinding(owner, "ontology-1"), null, newlyPublishedAssets);
        ExecutionSubmission anotherTurn = executions.submitFollowUp(session, "follow-up-2", "execution-root",
                "换个因素", referencedConclusion, context, "same-request", "trace-other",
                propertyBinding(owner, "ontology-1"));
        assertTrue(first.created());
        assertFalse(replay.created());
        assertEquals(first.executionId(), replay.executionId());
        assertNotEquals(first.executionId(), anotherTurn.executionId());
        BackendException identityConflict = assertThrows(BackendException.class,
                () -> executions.submitFollowUp(session, "follow-up-1", "execution-root",
                        "被替换的问题", referencedConclusion, context, "same-request", "trace-conflict",
                        propertyBinding(owner, "ontology-1")));
        assertEquals("IDEMPOTENCY_CONFLICT", identityConflict.code());

        ExecutionJob job = executions.claim("worker-follow-up", Duration.ofMinutes(1)).orElseThrow();
        assertEquals(ExecutionRepository.FOLLOW_UP_EXECUTION_CONTRACT, job.contract());
        assertEquals("follow-up-1", job.followUpId());
        assertEquals("execution-root", job.referencedExecutionId());
        assertEquals(referencedConclusion, job.referencedConclusion());
        var expectedContext = new java.util.LinkedHashMap<>(context);
        expectedContext.put("executionAssets", originalAssets);
        assertEquals(expectedContext, job.effectiveContext());
        Instant now = Instant.now();
        Map<String, Object> plan = Map.of(
                "_executionContract", ExecutionRepository.FOLLOW_UP_EXECUTION_CONTRACT,
                "_followUpId", "follow-up-1", "_referencedExecutionId", "execution-root",
                "_resolvedContext", context);
        ExecutionSnapshot snapshot = new ExecutionSnapshot(job.executionId(), session.id(), userId,
                "follow-up-1", "ontology-1", Map.of("ontologyVersionId", "ontology-1", "source", "inherited"),
                propertyBinding(owner, "ontology-1").snapshot(), "completed", plan, List.of(), Map.of("causes", List.of()), List.of(),
                Map.of("summary", "done", "status", "completed", "updatedAt", now.toString()), null,
                null, "trace-follow-up", now, now);
        executions.completeAtomically(userId, job.workerId(),
                event(session.id(), job.executionId(), "completed", "trace-follow-up"), snapshot, Map.of());

        assertTrue(executions.findSnapshot(session.id(), job.executionId(), userId).isEmpty());
        assertEquals("follow-up-1", executions.findFollowUpSnapshot(session.id(), "follow-up-1",
                job.executionId(), userId).orElseThrow().followUpId());
        ExecutionJob pendingOtherTurn = executions.claim("worker-follow-up-cleanup", Duration.ofMinutes(1))
                .orElseThrow();
        executions.fail(pendingOtherTurn.executionId(), pendingOtherTurn.workerId(), "TEST_END", "test cleanup",
                pendingOtherTurn.traceId());
    }

    @Test
    void springAiJdbcChatMemoryPersistsIsolatesAndClearsConversations() {
        String first = UUID.randomUUID().toString();
        String second = UUID.randomUUID().toString();
        chatMemory.add(first, List.of(new UserMessage("第一轮问题"), new AssistantMessage("第一轮回答")));
        chatMemory.add(second, List.of(new UserMessage("第二个会话问题"), new AssistantMessage("第二个会话回答")));

        assertEquals(List.of(MessageType.USER, MessageType.ASSISTANT),
                chatMemory.get(first).stream().map(message -> message.getMessageType()).toList());
        assertEquals(List.of("第一轮问题", "第一轮回答"),
                chatMemory.get(first).stream().map(message -> message.getText()).toList());
        assertEquals(List.of("第二个会话问题", "第二个会话回答"),
                chatMemory.get(second).stream().map(message -> message.getText()).toList());
        assertEquals(2, jdbc.queryForObject(
                "select count(*) from spring_ai_chat_memory where conversation_id=?", Integer.class, first));

        chatMemory.clear(first);

        assertTrue(chatMemory.get(first).isEmpty());
        assertEquals(List.of("第二个会话问题", "第二个会话回答"),
                chatMemory.get(second).stream().map(message -> message.getText()).toList());
        assertEquals(0, jdbc.queryForObject(
                "select count(*) from spring_ai_chat_memory where conversation_id=?", Integer.class, first));
    }

    @Test
    void concurrentFollowUpIdempotencyReplaysWithoutAbortingTheOuterTransaction() throws Exception {
        String userId = "concurrent-user-" + UUID.randomUUID();
        AuthSession owner = new AuthSession("auth-concurrent", userId, "并发用户",
                new AccessScope("org-1", List.of("project-1"), List.of(), List.of("analyst")),
                Instant.now().plusSeconds(3600));
        var session = sessions.create(owner, "分析 2026 年 1 月项目收缴率", Map.of());
        Map<String, Object> conclusion = Map.of("title", "上一轮结论", "summary", "收缴率下降。");
        Map<String, Object> context = Map.of("from", "2026-01-01", "to", "2026-01-31");
        CountDownLatch start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<ExecutionSubmission> submit = () -> {
                start.await();
                return new TransactionTemplate(transactionManager).execute(status -> executions.submitFollowUp(
                        session, "follow-up-concurrent", "execution-root", "为什么下降", conclusion, context,
                        "same-key", "trace-" + UUID.randomUUID(), propertyBinding(owner, "ontology-1")));
            };
            var first = pool.submit(submit);
            var second = pool.submit(submit);
            start.countDown();
            List<ExecutionSubmission> results = List.of(first.get(), second.get());

            assertEquals(1, results.stream().filter(ExecutionSubmission::created).count());
            assertEquals(1, results.stream().map(ExecutionSubmission::executionId).distinct().count());
            assertEquals(1, jdbc.queryForObject("select count(*) from platform.jobs where id=?", Integer.class,
                    results.getFirst().executionId()));
            jdbc.update("update platform.jobs set status='failed',error='TEST_END',failed_at=now(),updated_at=now() where id=?",
                    results.getFirst().executionId());
        }
    }

    private static ExecutionEvent event(String sessionId, String executionId, String status, String traceId) {
        return new ExecutionEvent(UUID.randomUUID().toString(), sessionId, executionId, 0,
                "execution-status", Instant.now(), status, status, List.of(), Map.of(), null, traceId);
    }
}
