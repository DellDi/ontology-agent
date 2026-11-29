package com.dip3.ontologyagent.execution;

import com.dip3.ontologyagent.analysis.AnalysisSession;
import com.dip3.ontologyagent.capability.api.CapabilityBinding;
import com.dip3.ontologyagent.capability.api.CapabilityId;
import com.dip3.ontologyagent.capability.api.ResolvedScopeSnapshot;
import com.dip3.ontologyagent.support.BackendException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
public class ExecutionRepository {
    public static final String INITIAL_EXECUTION_CONTRACT = "java-initial-v1";
    public static final String FOLLOW_UP_EXECUTION_CONTRACT = "java-follow-up-v1";
    /** Kept as the initial-analysis alias for existing callers. */
    public static final String EXECUTION_CONTRACT = INITIAL_EXECUTION_CONTRACT;
    public static final Duration EXECUTION_LEASE = Duration.ofMinutes(2);

    private final JobMapper jobs;
    private final ExecutionEventMapper events;
    private final ExecutionSnapshotMapper snapshots;

    public ExecutionRepository(JobMapper jobs, ExecutionEventMapper events, ExecutionSnapshotMapper snapshots) {
        this.jobs = jobs;
        this.events = events;
        this.snapshots = snapshots;
    }

    public ExecutionSubmission submit(AnalysisSession session, String idempotencyKey, String traceId,
                                      CapabilityBinding binding) {
        return submit(session, idempotencyKey, traceId, binding, null);
    }

    public ExecutionSubmission submit(AnalysisSession session, String idempotencyKey, String traceId,
                                      CapabilityBinding binding, String datasetVersionSetId) {
        return submit(session, idempotencyKey, traceId, binding, datasetVersionSetId, Map.of());
    }

    public ExecutionSubmission submit(AnalysisSession session, String idempotencyKey, String traceId,
                                      CapabilityBinding binding, String datasetVersionSetId,
                                      Map<String, Object> executionAssets) {
        requireBinding(binding);
        requireOptionalId(datasetVersionSetId, "datasetVersionSetId");
        String executionId = idempotencyKey == null ? UUID.randomUUID().toString()
                : UUID.nameUUIDFromBytes(("analysis-execution:" + session.id() + ":" + idempotencyKey)
                .getBytes(StandardCharsets.UTF_8)).toString();
        Instant now = Instant.now();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("executionContract", EXECUTION_CONTRACT);
        payload.put("sessionId", session.id());
        payload.put("ownerUserId", session.ownerUserId());
        payload.put("organizationId", session.scope().organizationId());
        payload.put("projectIds", session.scope().projectIds());
        payload.put("areaIds", session.scope().areaIds());
        payload.put("questionText", session.questionText());
        payload.put("traceId", traceId);
        payload.put("ontologyVersionId", binding.ontologyVersionId());
        payload.put("capabilityBinding", binding.snapshot());
        if (session.savedContext().containsKey("initialObjectSelection")) {
            payload.put("effectiveContext", executionContext(session,
                    Map.of("initialObjectSelection", session.savedContext().get("initialObjectSelection"))));
        }
        if (datasetVersionSetId != null) payload.put("datasetVersionSetId", datasetVersionSetId);
        if (!executionAssets.isEmpty()) payload.put("executionAssets", Map.copyOf(executionAssets));
        JobEntity row = new JobEntity();
        row.id = executionId;
        row.type = "analysis-execution";
        row.status = "queued";
        row.payload = payload;
        row.attemptCount = 0;
        row.maxAttempts = 2;
        row.availableAt = now;
        row.dispatchStatus = "pending";
        row.ownerUserId = session.ownerUserId();
        row.organizationId = session.scope().organizationId();
        row.sessionId = session.id();
        row.datasetVersionSetId = datasetVersionSetId;
        row.originCorrelationId = traceId;
        row.createdAt = now;
        row.updatedAt = now;
        boolean created = jobs.insertIfAbsent(row) == 1;
        if (!created) requireSameIdentity(row, jobs.selectById(executionId));
        return new ExecutionSubmission(executionId, created);
    }

    public ExecutionSubmission submitFollowUp(AnalysisSession session, String followUpId,
                                               String referencedExecutionId, String questionText,
                                               Map<String, Object> referencedConclusion,
                                               Map<String, Object> effectiveContext, String idempotencyKey,
                                               String traceId, CapabilityBinding binding) {
        return submitFollowUp(session, followUpId, referencedExecutionId, questionText,
                referencedConclusion, effectiveContext, idempotencyKey, traceId, binding, null);
    }

    public ExecutionSubmission submitFollowUp(AnalysisSession session, String followUpId,
                                               String referencedExecutionId, String questionText,
                                               Map<String, Object> referencedConclusion,
                                               Map<String, Object> effectiveContext, String idempotencyKey,
                                               String traceId, CapabilityBinding binding,
                                               String datasetVersionSetId) {
        return submitFollowUp(session, followUpId, referencedExecutionId, questionText, referencedConclusion,
                effectiveContext, idempotencyKey, traceId, binding, datasetVersionSetId, Map.of());
    }

    public ExecutionSubmission submitFollowUp(AnalysisSession session, String followUpId,
                                               String referencedExecutionId, String questionText,
                                               Map<String, Object> referencedConclusion,
                                               Map<String, Object> effectiveContext, String idempotencyKey,
                                               String traceId, CapabilityBinding binding,
                                               String datasetVersionSetId, Map<String, Object> executionAssets) {
        requireText(followUpId, "followUpId");
        requireText(referencedExecutionId, "referencedExecutionId");
        requireText(questionText, "questionText");
        requireText(traceId, "traceId");
        requireBinding(binding);
        requireOptionalId(datasetVersionSetId, "datasetVersionSetId");
        Map<String, Object> context = executionContext(session, effectiveContext);
        Map<String, Object> conclusion = validatedReferencedConclusion(referencedConclusion);
        String executionId = idempotencyKey == null ? UUID.randomUUID().toString()
                : UUID.nameUUIDFromBytes(("analysis-follow-up-execution:" + session.id() + ":" + followUpId
                + ":" + idempotencyKey).getBytes(StandardCharsets.UTF_8)).toString();
        Map<String, Object> payload = basePayload(session, FOLLOW_UP_EXECUTION_CONTRACT, questionText, traceId,
                binding);
        if (datasetVersionSetId != null) payload.put("datasetVersionSetId", datasetVersionSetId);
        payload.put("followUpId", followUpId);
        payload.put("referencedExecutionId", referencedExecutionId);
        payload.put("referencedConclusion", conclusion);
        payload.put("effectiveContext", context);
        if (!executionAssets.isEmpty()) payload.put("executionAssets", Map.copyOf(executionAssets));
        JobEntity row = job(executionId, session, payload, traceId);
        row.datasetVersionSetId = datasetVersionSetId;
        boolean created = jobs.insertIfAbsent(row) == 1;
        if (!created) requireSameIdentity(row, jobs.selectById(executionId));
        return new ExecutionSubmission(executionId, created);
    }

    private static Map<String, Object> executionContext(AnalysisSession session, Map<String, Object> prepared) {
        var context = new LinkedHashMap<>(prepared == null ? Map.of() : prepared);
        context.remove(AnalysisSession.READ_ONLY_SELECTION);
        if (Boolean.TRUE.equals(session.savedContext().get(AnalysisSession.READ_ONLY_SELECTION))) {
            context.put(AnalysisSession.READ_ONLY_SELECTION, true);
        }
        return Map.copyOf(context);
    }

    public Optional<ExecutionJob> claim(String workerId, Duration lease) {
        JobEntity row = jobs.claim(workerId, Instant.now().plus(lease));
        if (row == null) return Optional.empty();
        try {
            String contract = requiredText(row.payload, "executionContract");
            if (!isJavaContract(contract)) {
                throw new BackendException("JOB_PAYLOAD_INVALID", "任务执行契约不受支持。");
            }
            boolean followUp = FOLLOW_UP_EXECUTION_CONTRACT.equals(contract);
            String ontologyVersionId = requiredText(row.payload, "ontologyVersionId");
            CapabilityBinding binding = capabilityBinding(
                    objectMap(row.payload.get("capabilityBinding"), "capabilityBinding"));
            if (!ontologyVersionId.equals(binding.ontologyVersionId())) {
                throw new BackendException("JOB_PAYLOAD_INVALID",
                        "任务 capability binding 与本体版本不一致。");
            }
            String payloadVersionSetId = nullableText(row.payload.get("datasetVersionSetId"));
            if (!java.util.Objects.equals(row.datasetVersionSetId, payloadVersionSetId)) {
                throw new BackendException("JOB_PAYLOAD_INVALID",
                        "任务的数据版本集合字段与载荷不一致。");
            }
            var context = new LinkedHashMap<>((followUp || row.payload.containsKey("effectiveContext"))
                    ? objectMap(row.payload.get("effectiveContext"), "effectiveContext") : Map.of());
            context.remove("executionAssets");
            if (row.payload.containsKey("executionAssets")) {
                context.put("executionAssets", objectMap(row.payload.get("executionAssets"), "executionAssets"));
            }
            return Optional.of(new ExecutionJob(row.id, contract, required(row.sessionId, "sessionId"),
                    required(row.ownerUserId, "ownerUserId"), required(row.organizationId, "organizationId"),
                    stringList(row.payload.get("projectIds")), stringList(row.payload.get("areaIds")),
                    requiredText(row.payload, "questionText"), requiredText(row.payload, "traceId"),
                    ontologyVersionId, binding,
                    row.datasetVersionSetId,
                    followUp ? requiredText(row.payload, "followUpId") : null,
                    followUp ? requiredText(row.payload, "referencedExecutionId") : null,
                    followUp ? validatedReferencedConclusion(objectMap(
                            row.payload.get("referencedConclusion"), "referencedConclusion")) : Map.of(),
                    Map.copyOf(context), workerId,
                    row.attemptCount, row.maxAttempts));
        } catch (BackendException error) {
            String traceId = nullableText(row.payload.get("traceId"));
            if (traceId == null) traceId = row.originCorrelationId == null ? "unknown" : row.originCorrelationId;
            jobs.fail(row.id, workerId, error.code() + ": " + error.getMessage(),
                    Map.of("code", error.code(), "message", error.getMessage(), "traceId", traceId));
            throw error;
        }
    }

    public void renewLease(String executionId, String workerId, Duration lease) {
        if (jobs.renewLease(executionId, workerId, Instant.now().plus(lease)) != 1) {
            throw new BackendException("JOB_LEASE_LOST", "执行任务租约已被其他 Worker 接管。");
        }
    }

    public void markDispatchPublished(String executionId) {
        requireDispatchUpdate(jobs.updateDispatchStatus(executionId, "published"));
    }

    public void markDispatchFailed(String executionId) {
        requireDispatchUpdate(jobs.updateDispatchStatus(executionId, "failed"));
    }

    public void complete(String executionId, String workerId, Map<String, Object> result) {
        if (jobs.complete(executionId, workerId, result) != 1) {
            throw new BackendException("JOB_STATE_CONFLICT", "执行任务无法从 processing 转为 completed。");
        }
    }

    public void fail(String executionId, String workerId, String code, String message, String traceId) {
        Map<String, Object> detail = Map.of("code", code, "message", message, "traceId", traceId);
        if (jobs.fail(executionId, workerId, code + ": " + message, detail) != 1) {
            throw new BackendException("JOB_STATE_CONFLICT", "执行任务无法转为 failed。");
        }
    }

    @Transactional
    public void completeAtomically(String ownerUserId, String workerId, ExecutionEvent terminal, ExecutionSnapshot snapshot,
                                   Map<String, Object> result) {
        append(ownerUserId, terminal);
        saveSnapshot(withEvents(snapshot, listAfter(snapshot.sessionId(), snapshot.executionId(), ownerUserId, 0)));
        complete(snapshot.executionId(), workerId, result);
    }

    @Transactional
    public void failAtomically(String ownerUserId, String workerId, ExecutionEvent terminal, ExecutionSnapshot snapshot,
                               String code, String message, String traceId) {
        append(ownerUserId, terminal);
        saveSnapshot(withEvents(snapshot, listAfter(snapshot.sessionId(), snapshot.executionId(), ownerUserId, 0)));
        fail(snapshot.executionId(), workerId, code, message, traceId);
    }

    @Transactional
    public ExecutionEvent append(String ownerUserId, ExecutionEvent event) {
        ExecutionEventEntity row = new ExecutionEventEntity();
        row.id = event.id();
        row.sessionId = event.sessionId();
        row.executionId = event.executionId();
        row.ownerUserId = ownerUserId;
        row.kind = event.kind();
        row.eventTimestamp = event.timestamp();
        row.status = event.status();
        row.message = event.message();
        row.renderBlocks = event.renderBlocks();
        row.metadata = event.metadata();
        row.errorCode = event.errorCode();
        row.traceId = event.traceId();
        row.step = event.step();
        row.tool = event.tool();
        row.createdAt = Instant.now();
        Long sequence = events.append(row);
        if (sequence == null) throw new BackendException("EVENT_APPEND_FAILED", "执行事件写入失败。");
        return new ExecutionEvent(event.id(), event.sessionId(), event.executionId(), sequence, event.kind(),
                event.timestamp(), event.status(), event.message(), event.renderBlocks(), event.metadata(),
                event.errorCode(), event.traceId(), event.step(), event.tool());
    }

    @Transactional
    public ExecutionEvent appendWhileLeased(String ownerUserId, String leaseOwner, ExecutionEvent event) {
        renewLease(event.executionId(), leaseOwner, EXECUTION_LEASE);
        return append(ownerUserId, event);
    }

    public List<ExecutionEvent> listAfter(String sessionId, String executionId, String ownerUserId, long afterSequence) {
        return events.listAfter(sessionId, executionId, ownerUserId, afterSequence).stream()
                .map(ExecutionRepository::event).toList();
    }

    public Optional<String> findOwnedJob(String sessionId, String executionId, String ownerUserId) {
        JobEntity row = jobs.selectById(executionId);
        return row != null && sessionId.equals(row.sessionId) && ownerUserId.equals(row.ownerUserId)
                && row.payload != null && EXECUTION_CONTRACT.equals(row.payload.get("executionContract"))
                ? Optional.of(row.id) : Optional.empty();
    }

    public Optional<String> findOwnedJavaJob(String sessionId, String executionId, String ownerUserId) {
        JobEntity row = jobs.selectById(executionId);
        return row != null && sessionId.equals(row.sessionId) && ownerUserId.equals(row.ownerUserId)
                && row.payload != null && isJavaContract(nullableText(row.payload.get("executionContract")))
                ? Optional.of(row.id) : Optional.empty();
    }

    public Optional<String> findOwnedFollowUpJob(String sessionId, String followUpId, String executionId,
                                                 String ownerUserId) {
        JobEntity row = jobs.selectById(executionId);
        return row != null && sessionId.equals(row.sessionId) && ownerUserId.equals(row.ownerUserId)
                && row.payload != null
                && FOLLOW_UP_EXECUTION_CONTRACT.equals(row.payload.get("executionContract"))
                && followUpId.equals(row.payload.get("followUpId")) ? Optional.of(row.id) : Optional.empty();
    }

    @Transactional
    public void saveSnapshot(ExecutionSnapshot snapshot) {
        ExecutionSnapshotEntity row = new ExecutionSnapshotEntity();
        row.executionId = snapshot.executionId();
        row.sessionId = snapshot.sessionId();
        row.ownerUserId = snapshot.ownerUserId();
        row.followUpId = snapshot.followUpId();
        row.ontologyVersionId = snapshot.ontologyVersionId();
        row.ontologyVersionBindingSource = snapshot.ontologyVersionBinding().get("source").toString();
        row.capabilityBinding = snapshot.capabilityBinding();
        row.datasetVersionSetId = snapshot.datasetVersionSetId();
        row.status = snapshot.status();
        row.planSnapshot = snapshot.planSnapshot();
        row.stepResults = snapshot.stepResults().stream().map(ExecutionRepository::eventMap).toList();
        row.conclusionState = snapshot.conclusionState();
        row.resultBlocks = snapshot.resultBlocks();
        row.mobileProjection = snapshot.mobileProjection();
        row.failurePoint = snapshot.failurePoint();
        row.errorCode = snapshot.errorCode();
        row.traceId = snapshot.traceId();
        row.createdAt = snapshot.createdAt();
        row.updatedAt = snapshot.updatedAt();
        if (snapshots.selectById(snapshot.executionId()) == null) snapshots.insert(row);
        else snapshots.updateById(row);
    }

    public Optional<ExecutionSnapshot> findSnapshot(String sessionId, String executionId, String ownerUserId) {
        ExecutionSnapshotEntity row = snapshots.selectById(executionId);
        if (row == null || !sessionId.equals(row.sessionId) || !ownerUserId.equals(row.ownerUserId)
                || row.followUpId != null || row.planSnapshot == null
                || !EXECUTION_CONTRACT.equals(row.planSnapshot.get("_executionContract"))) {
            return Optional.empty();
        }
        return Optional.of(snapshot(row));
    }

    public Optional<ExecutionSnapshot> findFollowUpSnapshot(String sessionId, String followUpId,
                                                            String executionId, String ownerUserId) {
        ExecutionSnapshotEntity row = snapshots.selectById(executionId);
        if (row == null || !sessionId.equals(row.sessionId) || !ownerUserId.equals(row.ownerUserId)
                || !followUpId.equals(row.followUpId) || row.planSnapshot == null
                || !FOLLOW_UP_EXECUTION_CONTRACT.equals(row.planSnapshot.get("_executionContract"))) {
            return Optional.empty();
        }
        return Optional.of(snapshot(row));
    }

    public Optional<ExecutionSnapshot> findJavaSnapshot(String sessionId, String executionId, String ownerUserId) {
        ExecutionSnapshotEntity row = snapshots.selectById(executionId);
        if (row == null || !sessionId.equals(row.sessionId) || !ownerUserId.equals(row.ownerUserId)
                || row.planSnapshot == null
                || !isJavaContract(nullableText(row.planSnapshot.get("_executionContract")))) {
            return Optional.empty();
        }
        return Optional.of(snapshot(row));
    }

    private static ExecutionSnapshot snapshot(ExecutionSnapshotEntity row) {
        return new ExecutionSnapshot(row.executionId, row.sessionId, row.ownerUserId, row.followUpId,
                row.ontologyVersionId, ontologyBinding(row.ontologyVersionId, row.ontologyVersionBindingSource),
                row.capabilityBinding,
                row.datasetVersionSetId,
                row.status, row.planSnapshot,
                row.stepResults == null ? List.of() : row.stepResults.stream().map(ExecutionRepository::event).toList(),
                row.conclusionState, row.resultBlocks, row.mobileProjection, row.failurePoint, row.errorCode, row.traceId,
                row.createdAt, row.updatedAt);
    }

    public static boolean isJavaContract(String contract) {
        return INITIAL_EXECUTION_CONTRACT.equals(contract) || FOLLOW_UP_EXECUTION_CONTRACT.equals(contract);
    }

    private static Map<String, Object> ontologyBinding(String ontologyVersionId, String source) {
        Map<String, Object> binding = new LinkedHashMap<>();
        binding.put("ontologyVersionId", ontologyVersionId);
        binding.put("source", source);
        return binding;
    }

    private static ExecutionEvent event(ExecutionEventEntity row) {
        return new ExecutionEvent(row.id, row.sessionId, row.executionId, row.sequence, row.kind,
                row.eventTimestamp, row.status, row.message, row.renderBlocks, row.metadata, row.errorCode,
                row.traceId, row.step, row.tool);
    }

    private static ExecutionEvent event(Map<String, Object> row) {
        return new ExecutionEvent(text(row, "id"), text(row, "sessionId"), text(row, "executionId"),
                ((Number) row.get("sequence")).longValue(), text(row, "kind"), Instant.parse(text(row, "timestamp")),
                nullableText(row.get("status")), nullableText(row.get("message")), castMapList(row.get("renderBlocks")),
                castMap(row.get("metadata")), nullableText(row.get("errorCode")), nullableText(row.get("traceId")),
                castMap(row.get("step")), castMap(row.get("tool")));
    }

    private static Map<String, Object> eventMap(ExecutionEvent event) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", event.id());
        row.put("sessionId", event.sessionId());
        row.put("executionId", event.executionId());
        row.put("sequence", event.sequence());
        row.put("kind", event.kind());
        row.put("timestamp", event.timestamp().toString());
        row.put("status", event.status());
        row.put("message", event.message());
        row.put("renderBlocks", event.renderBlocks());
        row.put("metadata", event.metadata());
        row.put("errorCode", event.errorCode());
        row.put("traceId", event.traceId());
        row.put("step", event.step());
        row.put("tool", event.tool());
        return row;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> castMapList(Object value) {
        return value == null ? List.of() : (List<Map<String, Object>>) value;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Object value) {
        return value == null ? Map.of() : (Map<String, Object>) value;
    }

    private static String text(Map<String, Object> source, String key) {
        String value = nullableText(source.get(key));
        if (value == null) throw new BackendException("DATABASE_JSON_INVALID", "执行事件缺少字段 " + key + "。");
        return value;
    }

    private static String nullableText(Object value) {
        return value == null ? null : value.toString();
    }

    private static String requiredText(Map<String, Object> source, String key) {
        String value = nullableText(source.get(key));
        if (value == null || value.isBlank()) throw new BackendException("JOB_PAYLOAD_INVALID", "任务缺少字段 " + key + "。");
        return value;
    }

    private static List<String> stringList(Object value) {
        if (!(value instanceof List<?> list)) throw new BackendException("JOB_PAYLOAD_INVALID", "任务 scope 数组无效。");
        if (list.stream().anyMatch(item -> !(item instanceof String text) || text.isBlank())) {
            throw new BackendException("JOB_PAYLOAD_INVALID", "任务 scope 数组无效。");
        }
        return list.stream().map(String.class::cast).toList();
    }

    private static String required(String value, String key) {
        if (value == null || value.isBlank()) {
            throw new BackendException("JOB_PAYLOAD_INVALID", "任务缺少字段 " + key + "。");
        }
        return value;
    }

    private static void requireText(String value, String key) {
        if (value == null || value.isBlank()) {
            throw new BackendException("FOLLOW_UP_EXECUTION_INVALID", "追问执行缺少字段 " + key + "。");
        }
    }

    private static void requireOptionalId(String value, String key) {
        if (value != null && !value.matches("[A-Za-z0-9][A-Za-z0-9._-]*")) {
            throw new BackendException("JOB_PAYLOAD_INVALID", "任务字段 " + key + " 无效。");
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> objectMap(Object value, String key) {
        if (!(value instanceof Map<?, ?> map)
                || map.keySet().stream().anyMatch(item -> !(item instanceof String))) {
            throw new BackendException("JOB_PAYLOAD_INVALID", "任务字段 " + key + " 必须是对象。");
        }
        return Map.copyOf((Map<String, Object>) map);
    }

    private static Map<String, Object> validatedReferencedConclusion(Map<String, Object> value) {
        if (value == null || !value.keySet().equals(java.util.Set.of("title", "summary"))
                || !(value.get("title") instanceof String title)
                || !(value.get("summary") instanceof String summary)
                || title.isBlank() && summary.isBlank()) {
            throw new BackendException("FOLLOW_UP_EXECUTION_INVALID", "追问执行缺少受控的来源结论。");
        }
        return Map.of("title", title, "summary", summary);
    }

    private static Map<String, Object> basePayload(AnalysisSession session, String contract, String questionText,
                                                   String traceId, CapabilityBinding binding) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("executionContract", contract);
        payload.put("sessionId", session.id());
        payload.put("ownerUserId", session.ownerUserId());
        payload.put("organizationId", session.scope().organizationId());
        payload.put("projectIds", session.scope().projectIds());
        payload.put("areaIds", session.scope().areaIds());
        payload.put("questionText", questionText);
        payload.put("traceId", traceId);
        payload.put("ontologyVersionId", binding.ontologyVersionId());
        payload.put("capabilityBinding", binding.snapshot());
        return payload;
    }

    private static void requireBinding(CapabilityBinding binding) {
        if (binding == null) {
            throw new BackendException("CAPABILITY_BINDING_INVALID", "执行任务缺少能力绑定。");
        }
    }

    private static CapabilityBinding capabilityBinding(Map<String, Object> raw) {
        Map<String, Object> scope = objectMap(raw.get("resolvedScope"), "capabilityBinding.resolvedScope");
        Object schemaVersion = scope.get("schemaVersion");
        if (!(schemaVersion instanceof Number version) || version.intValue() < 1) {
            throw new BackendException("JOB_PAYLOAD_INVALID",
                    "任务 capability binding 的 scope schemaVersion 无效。");
        }
        try {
            return new CapabilityBinding(
                    new CapabilityId(requiredText(raw, "domainKey"), requiredText(raw, "capabilityKey")),
                    requiredText(raw, "ontologyVersionId"),
                    new ResolvedScopeSnapshot(requiredText(scope, "domainKey"), version.intValue(),
                            objectMap(scope.get("values"), "capabilityBinding.resolvedScope.values")));
        } catch (IllegalArgumentException error) {
            throw new BackendException("JOB_PAYLOAD_INVALID", "任务 capability binding 无效。", error);
        }
    }

    private static JobEntity job(String executionId, AnalysisSession session, Map<String, Object> payload,
                                 String traceId) {
        Instant now = Instant.now();
        JobEntity row = new JobEntity();
        row.id = executionId;
        row.type = "analysis-execution";
        row.status = "queued";
        row.payload = payload;
        row.attemptCount = 0;
        row.maxAttempts = 2;
        row.availableAt = now;
        row.dispatchStatus = "pending";
        row.ownerUserId = session.ownerUserId();
        row.organizationId = session.scope().organizationId();
        row.sessionId = session.id();
        row.originCorrelationId = traceId;
        row.createdAt = now;
        row.updatedAt = now;
        return row;
    }

    private static void requireSameIdentity(JobEntity expected, JobEntity actual) {
        if (actual == null || !expected.sessionId.equals(actual.sessionId)
                || !expected.ownerUserId.equals(actual.ownerUserId)
                || !expected.organizationId.equals(actual.organizationId)
                || !expected.type.equals(actual.type)
                || !java.util.Objects.equals(expected.datasetVersionSetId, actual.datasetVersionSetId)
                || actual.payload == null
                || !java.util.Objects.equals(expected.payload.get("executionContract"),
                actual.payload.get("executionContract"))
                || !java.util.Objects.equals(expected.payload.get("effectiveContext"), actual.payload.get("effectiveContext"))
                || FOLLOW_UP_EXECUTION_CONTRACT.equals(expected.payload.get("executionContract"))
                && !sameFollowUpIdentity(expected.payload, actual.payload)) {
            throw new BackendException("IDEMPOTENCY_CONFLICT", "幂等执行标识已绑定到不同的请求身份或载荷。");
        }
    }

    private static boolean sameFollowUpIdentity(Map<String, Object> expected, Map<String, Object> actual) {
        return java.util.Objects.equals(expected.get("followUpId"), actual.get("followUpId"))
                && java.util.Objects.equals(expected.get("referencedExecutionId"), actual.get("referencedExecutionId"))
                && java.util.Objects.equals(expected.get("questionText"), actual.get("questionText"))
                && java.util.Objects.equals(expected.get("effectiveContext"), actual.get("effectiveContext"))
                && java.util.Objects.equals(expected.get("referencedConclusion"), actual.get("referencedConclusion"))
                && java.util.Objects.equals(expected.get("ontologyVersionId"), actual.get("ontologyVersionId"))
                && java.util.Objects.equals(expected.get("capabilityBinding"), actual.get("capabilityBinding"));
    }

    private static ExecutionSnapshot withEvents(ExecutionSnapshot snapshot, List<ExecutionEvent> events) {
        return new ExecutionSnapshot(snapshot.executionId(), snapshot.sessionId(), snapshot.ownerUserId(),
                snapshot.followUpId(), snapshot.ontologyVersionId(), snapshot.ontologyVersionBinding(),
                snapshot.capabilityBinding(), snapshot.datasetVersionSetId(),
                snapshot.status(), snapshot.planSnapshot(), events, snapshot.conclusionState(),
                snapshot.resultBlocks(), snapshot.mobileProjection(), snapshot.failurePoint(), snapshot.errorCode(),
                snapshot.traceId(), snapshot.createdAt(), snapshot.updatedAt());
    }

    private static void requireDispatchUpdate(int changed) {
        if (changed != 1) throw new BackendException("JOB_DISPATCH_STATE_CONFLICT", "任务分发状态更新冲突。");
    }
}
