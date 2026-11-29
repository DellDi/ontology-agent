package com.dip3.ontologyagent.easyv.internal.application;

import com.dip3.ontologyagent.analysis.AnalysisSessionRepository;
import com.dip3.ontologyagent.ontology.OntologyRepository;
import com.dip3.ontologyagent.easyv.internal.domain.EasyVGenerationOntology;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.dip3.ontologyagent.auth.AuthSession;
import com.dip3.ontologyagent.capability.api.CapabilityBinding;
import com.dip3.ontologyagent.capability.api.CapabilityExecutionContext;
import com.dip3.ontologyagent.capability.api.ResolvedScopeSnapshot;
import com.dip3.ontologyagent.easyv.internal.domain.EasyVOntologyModel;
import com.dip3.ontologyagent.easyv.internal.domain.GenerationQualityEvidenceParser;
import com.dip3.ontologyagent.easyv.internal.domain.EasyVUserInputPresentation;
import com.dip3.ontologyagent.execution.ExecutionRepository;
import com.dip3.ontologyagent.ingestion.api.DatasetVersionSetRegistry;
import com.dip3.ontologyagent.semantic.api.*;
import com.dip3.ontologyagent.support.BackendException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.annotation.Transactional;

/** 读请求继承本轮事实和授权快照；当前账号权限只能收窄，不能扩展历史执行的数据范围。 */
@Service
@ConditionalOnProperty(prefix = "dip3.easyv", name = "enabled", havingValue = "true")
public class EasyVObjectReadService {
  private static final Logger log = LoggerFactory.getLogger(EasyVObjectReadService.class);
  private static final Set<String> OBJECTS = EasyVOntologyModel.READABLE_OBJECT_KEYS;
  private static final Set<String> SUMMARY_OBJECTS = Set.of(EasyVOntologyModel.PROTOTYPE_LAYOUT.key(),
      EasyVOntologyModel.PROTOTYPE_BLOCK.key());
  private final AnalysisSessionRepository sessions;
  private final OntologyRepository ontologies;
  private final ExecutionRepository executions;
  private final DatasetVersionSetRegistry datasets;
  private final EasyVScopeResolver scopes;
  private final ObjectQueryPort objects;
  private final SemanticModel model;
  private final PrototypeStructureReadPort structures;
  private final SemanticQueryPort queries;
  private final SemanticQueryCompiler compiler;
  @org.springframework.beans.factory.annotation.Value("${EASYV_WORKSPACE_URL:}")
  private String workspaceUrl = "";
  @org.springframework.beans.factory.annotation.Value("${dip3.easyv.action.enabled:false}")
  private boolean sourceActionsEnabled;

  public EasyVObjectReadService(AnalysisSessionRepository sessions, OntologyRepository ontologies, ExecutionRepository executions,
      DatasetVersionSetRegistry datasets, EasyVScopeResolver scopes, ObjectQueryPort objects,
      SemanticModel model, PrototypeStructureReadPort structures, SemanticQueryPort queries) {
    this.sessions = sessions;
    this.ontologies = ontologies;
    this.executions = executions;
    this.datasets = datasets;
    this.scopes = scopes;
    this.objects = objects;
    this.model = model;
    this.structures = structures;
    this.queries = queries;
    this.compiler = new SemanticQueryCompiler(model);
  }

  /** objectId 为空为列表；指定 ID 为详情；再指定 relation 为声明中的关系查询。 */
  public record Request(String executionId, String datasetVersionSetId, String objectKey, String objectId,
                        String relation, List<QueryIntent.Filter> filters, List<QueryIntent.Order> order,
                        Integer limit, Integer offset, String drilldownId, Boolean includeComponentSummary, Boolean includeRelatedMetrics) {
    public Request(String executionId, String datasetVersionSetId, String objectKey, String objectId,
                   String relation, List<QueryIntent.Filter> filters, List<QueryIntent.Order> order,
                   Integer limit, Integer offset) {
      this(executionId, datasetVersionSetId, objectKey, objectId, relation, filters, order, limit, offset, null, null);
    }
    public Request(String executionId, String datasetVersionSetId, String objectKey, String objectId,
                   String relation, List<QueryIntent.Filter> filters, List<QueryIntent.Order> order,
                   Integer limit, Integer offset, String drilldownId) {
      this(executionId, datasetVersionSetId, objectKey, objectId, relation, filters, order, limit, offset, drilldownId, null);
    }
    public Request(String executionId, String datasetVersionSetId, String objectKey, String objectId,
                   String relation, List<QueryIntent.Filter> filters, List<QueryIntent.Order> order,
                   Integer limit, Integer offset, String drilldownId, Boolean includeComponentSummary) {
      this(executionId, datasetVersionSetId, objectKey, objectId, relation, filters, order, limit, offset,
          drilldownId, includeComponentSummary, null);
    }
    @JsonAnySetter
    public void rejectUnknown(String key, Object value) {
      throw new BackendException("OBJECT_QUERY_INVALID", "对象读取不接受字段：" + key);
    }
  }
  public record Structure(String status, Map<String, Object> layout) {}
  public record PropertyView(String key, String label, OntologyProperty.Type type, boolean identifier,
                             boolean title, boolean prominent, Map<String, String> valueLabels) {}
  public record LinkView(String key, String targetObjectKey, String targetLabel, boolean prominent,
                         OntologyLink.Timeline timeline, OntologyLink.Cardinality cardinality) {}
  public record ObjectTypeView(String key, String label, List<PropertyView> properties, List<LinkView> links) {}
  public record FamilyCount(String chartFamily, long count, QueryIntent.Filter filter) {}
  public record ComponentSummary(long total, List<FamilyCount> groups) {}
  public record DataContext(Instant capturedAt, String scopeDescription) {}
  public record PropertyPresentation(List<GenerationQualityEvidenceParser.DisplayItem> items, String notice) {}
  public record Result(String executionId, String datasetVersionSetId, String ontologyVersionId,
                       ObjectQueryPort.Page page, Structure structure, ObjectTypeView objectType,
                       Map<String, Map<String, Object>> componentGeometry,
                       ComponentSummary componentSummary, DataContext dataContext,
                       Map<String, PropertyPresentation> propertyPresentations, List<RelatedMetric> relatedMetrics, String sourceUrl,
                       @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_DEFAULT)
                       boolean renameAvailable) {
    public Result(String executionId, String datasetVersionSetId, String ontologyVersionId, ObjectQueryPort.Page page,
                  Structure structure, ObjectTypeView objectType, Map<String, Map<String, Object>> componentGeometry,
                  ComponentSummary componentSummary, DataContext dataContext, Map<String, PropertyPresentation> propertyPresentations,
                  List<RelatedMetric> relatedMetrics) {
      this(executionId, datasetVersionSetId, ontologyVersionId, page, structure, objectType, componentGeometry,
          componentSummary, dataContext, propertyPresentations, relatedMetrics, null, false);
    }
    public Result(String executionId, String datasetVersionSetId, String ontologyVersionId, ObjectQueryPort.Page page,
                  Structure structure, ObjectTypeView objectType, Map<String, Map<String, Object>> componentGeometry,
                  ComponentSummary componentSummary, DataContext dataContext, Map<String, PropertyPresentation> propertyPresentations) {
      this(executionId, datasetVersionSetId, ontologyVersionId, page, structure, objectType, componentGeometry,
          componentSummary, dataContext, propertyPresentations, null);
    }
  }
  public record RelatedMetric(String relation, String label, String description, long count) {}

  private ObjectTypeView describe(String key, boolean detail) {
    var object = model.require(key);
    return new ObjectTypeView(key, object.label(), object.properties().stream().filter(property -> detail || !property.detailOnly())
        .map(property -> new PropertyView(property.key(), property.label(), property.type(), property.identifier(),
            property.title(), property.prominent(), property.valueLabels())).toList(),
        object.links().stream().filter(link -> OBJECTS.contains(link.targetObjectKey()))
            .map(link -> new LinkView(link.key(), link.targetObjectKey(), model.require(link.targetObjectKey()).label(), link.prominent(), link.timeline(), link.cardinality())).toList());
  }

  @Transactional(readOnly = true)
  public Result read(String sessionId, AuthSession viewer, Request request) {
    validateRequest(request);
    return readInExecution(sessionId, viewer, request);
  }

  /** The saved action supplies the execution and app ID. Authorization uses the current published facts. */
  @Transactional(readOnly = true)
  public Result readApplicationForAction(String sessionId, AuthSession viewer, String executionId, String appId) {
    return readInExecution(sessionId, viewer, new Request(executionId, null, EasyVOntologyModel.APPLICATION.key(),
        appId, null, List.of(), List.of(), 1, 0));
  }

  private Result readInExecution(String sessionId, AuthSession viewer, Request request) {
    sessions.requireOwned(sessionId, viewer);
    var snapshot = executions.findJavaSnapshot(sessionId, request.executionId(), viewer.userId())
        .orElseThrow(() -> new BackendException("EXECUTION_NOT_FOUND", "执行快照不存在或无权访问。"));
    CapabilityBinding binding;
    try { binding = CapabilityBinding.fromSnapshot(snapshot.capabilityBinding()); }
    catch (IllegalArgumentException error) {
      throw new BackendException("CAPABILITY_BINDING_INVALID", "来源执行能力绑定不可读取。", error);
    }
    if (!EasyVCapabilityRegistration.ID.equals(binding.id())) {
      throw new BackendException("OBJECT_SCOPE_FORBIDDEN", "来源执行不属于 EasyV 分析。");
    }
    EasyVGenerationOntology.validate(EasyVGenerationOntology.ENTITY_KEY, EasyVGenerationOntology.METRIC_KEY,
        EasyVGenerationOntology.TIME_KEY, ontologies.published(binding.ontologyVersionId()));
    var latest = datasets.latestFrozen(EasyVGenerationOntology.REQUIRED_DATA_PRODUCT_KEYS)
        .orElseThrow(() -> new BackendException("DATASET_VERSION_SET_NOT_PUBLISHED", "当前尚无完整发布的 EasyV 数据。"));
    if (request.datasetVersionSetId() != null && !request.datasetVersionSetId().equals(snapshot.datasetVersionSetId())
        && !request.datasetVersionSetId().equals(latest.publicationId())) {
      throw new BackendException("OBJECT_VERSION_MISMATCH", "对象请求既不属于来源分析，也不属于当前数据版本。请重新打开对象。");
    }
    // resolveScope 检查当前角色和账号绑定；冻结快照仍决定这次历史读取的上限。
    var current = scopes.resolveScope(viewer);
    scopes.validateScope(binding.resolvedScope(), viewer);
    var resolved = resolveDrilldown(inVersion(request, snapshot.datasetVersionSetId()), snapshot.resultBlocks());
    return readAuthorized(inVersion(resolved.request(), latest.publicationId()), binding.ontologyVersionId(),
        EasyVScopeResolver.narrowScope(binding.resolvedScope(), current), viewer, resolved.contributionMetric());
  }

  /** 当前工作台目录独立于分析执行；只使用当前账号权限和正式已发布数据。 */
  public record CatalogRequest(String datasetVersionSetId, String objectKey, String objectId, String relation,
                               String search, Integer limit, Integer offset) {
    @JsonAnySetter
    public void rejectUnknown(String key, Object value) {
      throw new BackendException("OBJECT_QUERY_INVALID", "大屏目录不接受字段：" + key);
    }
  }

  @Transactional(readOnly = true)
  public Result browseCatalog(AuthSession viewer, CatalogRequest request) {
    var scope = scopes.resolveScope(viewer);
    if (request == null || (request.objectKey() != null && !Set.of("easyv-prototype-layout", "easyv-prototype-block", "easyv-prototype-component").contains(request.objectKey()))
        || (request.objectKey() != null && !request.objectKey().equals("easyv-prototype-layout") && (request.objectId() == null || request.relation() != null))
        || (request.objectId() != null && (request.objectId().isBlank() || request.objectId().length() > 500))
        || (request.search() != null && request.search().length() > 200)
        || (request.datasetVersionSetId() != null && request.datasetVersionSetId().isBlank())
        || (request.relation() != null && (!Set.of("blocks", "components").contains(request.relation()) || request.objectId() == null))
        || (request.objectId() != null && request.search() != null && !request.search().isBlank())) {
      throw new BackendException("OBJECT_QUERY_INVALID", "大屏目录查询条件无效。");
    }
    var ontology = ontologies.currentPublished();
    EasyVGenerationOntology.validate(EasyVGenerationOntology.ENTITY_KEY, EasyVGenerationOntology.METRIC_KEY,
        EasyVGenerationOntology.TIME_KEY, ontology);
    String version = request.datasetVersionSetId() != null ? request.datasetVersionSetId()
        : datasets.latestFrozen(EasyVGenerationOntology.REQUIRED_DATA_PRODUCT_KEYS)
            .orElseThrow(() -> new BackendException("DATASET_VERSION_SET_NOT_PUBLISHED", "当前尚无完整发布的 EasyV 数据。"))
            .publicationId();
    List<QueryIntent.Filter> filters = request.search() == null || request.search().isBlank() ? null
        : List.of(new QueryIntent.Filter("pageTitle", QueryIntent.Operator.CONTAINS, List.of(request.search().trim())));
    List<QueryIntent.Order> order = request.objectId() == null
        ? List.of(new QueryIntent.Order("createdAt", QueryIntent.Direction.DESC)) : null;
    var query = new Request(null, version, request.objectKey() == null ? EasyVOntologyModel.PROTOTYPE_LAYOUT.key() : request.objectKey(), request.objectId(), request.relation(),
        filters, order, request.limit() == null ? 20 : request.limit(), request.offset());
    validateQuery(query);
    // 目录不制造分析会话或执行 ID；readAuthorized 仍核验对象、关系和版本，并应用数据行权限。
    return readAuthorized(query, ontology.versionId(), scope, viewer);
  }

  private static Request inVersion(Request request, String version) {
    return new Request(request.executionId(), version, request.objectKey(), request.objectId(), request.relation(),
        request.filters(), request.order(), request.limit(), request.offset(), request.drilldownId(), request.includeComponentSummary(), request.includeRelatedMetrics());
  }

  private record ResolvedRead(Request request, String contributionMetric) {}
  private ResolvedRead resolveDrilldown(Request request, List<Map<String, Object>> blocks) {
    if (request.drilldownId() == null) return new ResolvedRead(request, null);
    for (var block : blocks) {
      if (!(block.get("drilldowns") instanceof List<?> bindings)) continue;
      for (Object raw : bindings) {
        EasyVResultDrilldown.Binding saved;
        try { saved = EasyVResultDrilldown.saved(raw); }
        catch (IllegalArgumentException error) {
          throw new BackendException("DATABASE_JSON_INVALID", "执行的下钻绑定不可读取：" + request.executionId(), error);
        }
        if (!request.drilldownId().equals(saved.id())) continue;
        if (!request.datasetVersionSetId().equals(block.get("datasetVersionSetId")) || !request.objectKey().equals(saved.objectKey())) {
          throw new BackendException("OBJECT_DRILLDOWN_MISMATCH", "下钻对象类型或冻结集合与统计项不一致。");
        }
        if (saved.filters() == null || saved.filters().size() > 10) {
          throw new BackendException("DATABASE_JSON_INVALID", "执行的下钻过滤条件无效：" + request.executionId());
        }
        // 已保存的统计项过滤永远排在前面且不可替换；用户筛选只能在其上追加（AND），排序不改变集合。
        List<QueryIntent.Filter> filters = new ArrayList<>(saved.filters());
        if (request.filters() != null) filters.addAll(request.filters());
        if (filters.size() > 10) {
          throw new BackendException("OBJECT_QUERY_INVALID", "统计项过滤与追加筛选合计不能超过 10 项。");
        }
        return new ResolvedRead(new Request(request.executionId(), request.datasetVersionSetId(), saved.objectKey(), null, null,
            List.copyOf(filters), request.order(), request.limit(), request.offset()), saved.metricKey());
      }
    }
    throw new BackendException("OBJECT_DRILLDOWN_NOT_FOUND", "此执行未保存该统计项的下钻绑定：" + request.drilldownId());
  }

  /** 已运行的 Worker 以可信执行上下文和租约读取，不依赖尚未产生的完成快照。 */
  @Transactional(timeout = 30)
  public Result readDuringExecution(CapabilityExecutionContext context, ResolvedScopeSnapshot frozenScope, Request request) {
    validateRequest(request);
    if (request.drilldownId() != null) throw new BackendException("OBJECT_QUERY_INVALID", "统计项下钻只能读取已经保存的执行结果。");
    if (!context.executionId().equals(request.executionId()) || !context.datasetVersionSetId().equals(request.datasetVersionSetId())) {
      throw new BackendException("OBJECT_VERSION_MISMATCH", "运行时对象读取与当前执行或冻结集合不一致。");
    }
    executions.renewLease(context.executionId(), context.leaseOwner(), ExecutionRepository.EXECUTION_LEASE);
    AuthSession viewer = scopes.executionPrincipal(context.principal());
    sessions.requireOwned(context.turn().sessionId(), viewer);
    scopes.validateScope(frozenScope, viewer);
    return readAuthorized(request, context.ontology().versionId(),
        EasyVScopeResolver.narrowScope(frozenScope, scopes.resolveScope(viewer)), viewer);
  }

  private static void validateRequest(Request request) {
    if (request == null || request.executionId() == null || request.executionId().isBlank()
        || request.datasetVersionSetId() == null || request.datasetVersionSetId().isBlank()) {
      throw new BackendException("OBJECT_CONTEXT_REQUIRED", "对象读取必须指定分析执行与冻结集合。");
    }
    validateQuery(request);
  }

  private static void validateQuery(Request request) {
    requireObject(request.objectKey());
    if (Boolean.TRUE.equals(request.includeComponentSummary()) && (request.objectId() == null
        || request.relation() != null || request.drilldownId() != null
        || !SUMMARY_OBJECTS.contains(request.objectKey()))) {
      throw new BackendException("OBJECT_QUERY_INVALID", "组件构成统计仅支持原型版式或区域详情。");
    }
    if ((request.limit() != null && (request.limit() < 1 || request.limit() > 200))
        || (request.offset() != null && (request.offset() < 0 || request.offset() > 10000))
        || (request.filters() != null && request.filters().size() > 10)
        || (request.order() != null && request.order().size() > 4)) {
      throw new BackendException("OBJECT_QUERY_INVALID", "对象读取的分页、过滤或排序数量超过限制。");
    }
    if (request.relation() != null && (request.relation().isBlank() || request.objectId() == null)) {
      throw new BackendException("OBJECT_QUERY_INVALID", "关系查询需要源对象 ID 与关系 key。");
    }
    if (Boolean.TRUE.equals(request.includeRelatedMetrics())
        && (request.objectId() == null || request.relation() != null || request.drilldownId() != null))
      throw new BackendException("OBJECT_QUERY_INVALID", "关联统计只能读取单个对象详情。");
    if (request.drilldownId() != null && (request.drilldownId().isBlank() || request.drilldownId().length() > 500
        || request.objectId() != null || request.relation() != null)) {
      throw new BackendException("OBJECT_QUERY_INVALID", "统计项下钻只接受已保存的绑定 ID、分页与进一步缩小范围的筛选和排序，不接受替换对象或关系。");
    }
  }

  private Result readAuthorized(Request request, String ontologyVersionId, ResolvedScopeSnapshot scope, AuthSession viewer) {
    return readAuthorized(request, ontologyVersionId, scope, viewer, null);
  }
  private Result readAuthorized(Request request, String ontologyVersionId, ResolvedScopeSnapshot scope, AuthSession viewer,
                                String contributionMetric) {
    var products = new HashSet<>(Set.of("easyv-ai-application", "easyv-prototype-layout",
        "easyv-prototype-block", "easyv-prototype-component"));
    var requestedType = model.require(request.objectKey());
    products.add(requestedType.productKey());
    if (request.relation() != null) {
      String target = requestedType.requireLink(request.relation()).targetObjectKey();
      requireObject(target);
      products.add(model.require(target).productKey());
    }
    var queryType = request.relation() == null ? requestedType
        : model.require(requestedType.requireLink(request.relation()).targetObjectKey());
    if (request.filters() != null) request.filters().forEach(filter -> {
      if (filter.member() != null && filter.member().contains(".")) {
        String relation = filter.member().substring(0, filter.member().indexOf('.'));
        products.add(model.require(queryType.requireLink(relation).targetObjectKey()).productKey());
      }
    });
    if (Boolean.TRUE.equals(request.includeRelatedMetrics())) {
      requestedType.links().stream().filter(link -> OBJECTS.contains(link.targetObjectKey())
          && link.cardinality() == OntologyLink.Cardinality.ONE_TO_MANY
          && !model.require(link.targetObjectKey()).referenceData())
          .forEach(link -> products.add(model.require(link.targetObjectKey()).productKey()));
    }
    var manifest = datasets.requireFrozen(request.datasetVersionSetId(), products);
    var access = new SemanticQueryPort.AccessContext(manifest.productVersionIds(), EasyVScopeResolver.dataScope(scope));
    int limit = request.limit() == null ? 50 : request.limit();
    int offset = request.offset() == null ? 0 : request.offset();
    ObjectQueryPort.Page page;
    Structure structure = null;
    if (request.relation() != null) {
      String target = model.require(request.objectKey()).requireLink(request.relation()).targetObjectKey();
      requireObject(target);
      page = objects.related(request.objectKey(), request.objectId(), request.relation(),
          new ObjectQueryPort.Query(target, request.filters(), request.order(), limit, offset), access);
    } else if (request.objectId() != null) {
      if ((request.filters() != null && !request.filters().isEmpty())
          || (request.order() != null && !request.order().isEmpty()) || offset != 0) {
        throw new BackendException("OBJECT_QUERY_INVALID", "对象详情不接受过滤、排序或偏移。");
      }
      var object = objects.require(request.objectKey(), request.objectId(), access);
      page = new ObjectQueryPort.Page(request.objectKey(), List.of(object), 1, 0, false);
      if (EasyVOntologyModel.PROTOTYPE_LAYOUT.key().equals(request.objectKey())) {
        if (!"ok".equals(object.properties().get("parseStatus"))) structure = new Structure("parse_failed", null);
        else {
          Map<String, Object> layout = structures.structure(object.reference().productVersionId(), request.objectId());
          structure = new Structure(layout == null ? "not_retained" : "available", layout);
        }
      }
    } else {
      page = objects.query(new ObjectQueryPort.Query(request.objectKey(), request.filters(), request.order(), limit, offset, contributionMetric), access);
    }
    log.info("easyv_object_read executionId={} datasetVersionSetId={} userId={} objectKey={} objectId={} relation={} rows={} hasMore={}",
        request.executionId(), request.datasetVersionSetId(), viewer.userId(), request.objectKey(),
        request.objectId(), request.relation(), page.rows().size(), page.hasMore());
    var geometry = EasyVOntologyModel.PROTOTYPE_COMPONENT.key().equals(page.objectKey()) && !page.rows().isEmpty()
        ? structures.componentGeometry(access.productVersions().get(page.objectKey()),
            page.rows().stream().map(row -> row.reference().objectId()).toList()) : Map.<String, Map<String, Object>>of();
    var summary = Boolean.TRUE.equals(request.includeComponentSummary())
        ? componentSummary(page.rows().getFirst(), access, manifest.capturedAt()) : null;
    boolean renameAvailable = sourceActionsEnabled && request.executionId() != null && request.objectId() != null
        && request.relation() == null && !Boolean.TRUE.equals(request.includeRelatedMetrics())
        && EasyVOntologyModel.APPLICATION.key().equals(page.objectKey()) && page.rows().size() == 1
        && scopes.editingUser(viewer).filter(String.valueOf(page.rows().getFirst().properties().get("userId"))::equals).isPresent();
    return new Result(request.executionId(), request.datasetVersionSetId(), ontologyVersionId, page, structure,
        describe(page.objectKey(), request.objectId() != null && request.relation() == null), geometry, summary,
        new DataContext(manifest.capturedAt(), model.require(page.objectKey()).referenceData() ? "全局参考配置（冻结采集版本）" : EasyVScopeResolver.dataScopeLabel(scope)),
        request.objectId() != null && request.relation() == null ? presentProperties(page.rows().getFirst()) : Map.of(),
        Boolean.TRUE.equals(request.includeRelatedMetrics()) ? relatedMetrics(page.rows().getFirst(), access, manifest.capturedAt()) : null,
        request.objectId() != null && request.relation() == null ? sourceUrl(page, access) : null, renameAvailable);
  }

  private String sourceUrl(ObjectQueryPort.Page page, SemanticQueryPort.AccessContext access) {
    if (workspaceUrl.isBlank() || page.rows().size() != 1 || !Set.of("easyv-prototype-layout", "easyv-prototype-block", "easyv-prototype-component").contains(page.objectKey())) return null;
    var base = java.net.URI.create(workspaceUrl);
    if (!Set.of("http", "https").contains(base.getScheme()) || base.getHost() == null || base.getUserInfo() != null
        || base.getQuery() != null || base.getFragment() != null) throw new BackendException("EASYV_WORKSPACE_URL_INVALID", "EasyV 查看入口配置无效。");
    var appId = String.valueOf(page.rows().getFirst().properties().get("appId"));
    var apps = objects.query(new ObjectQueryPort.Query("easyv-ai-application",
        List.of(new QueryIntent.Filter("appId", QueryIntent.Operator.EQUALS, List.of(appId))), List.of(), 1, 0), access);
    if (apps.rows().size() != 1 || apps.rows().getFirst().properties().get("spaceId") == null) return null;
    return org.springframework.web.util.UriComponentsBuilder.fromUri(base).path("/aiGenerateScreen")
        .queryParam("appId", appId).queryParam("sid", apps.rows().getFirst().properties().get("spaceId"))
        .queryParam("step", "prototype").build().encode().toUriString();
  }

  /** 只整理已经通过权限与冻结版本校验的详情；原始属性仍是查询、引用和核对的来源。 */
  private static Map<String, PropertyPresentation> presentProperties(ObjectQueryPort.Row row) {
    var values = row.properties();
    Map<String, PropertyPresentation> presentations = new LinkedHashMap<>();
    if (EasyVOntologyModel.PROTOTYPE_LAYOUT.key().equals(row.reference().objectKey())
        && values.get("pageSemantics") instanceof String original && !original.isBlank()) {
      try {
        presentations.put("pageSemantics", new PropertyPresentation(
            com.dip3.ontologyagent.easyv.internal.domain.PrototypeStructureParser.presentPages(original),
            "这是源原型的设计文案，不代表实际数据、最终渲染或业务适用性已核实。"));
      } catch (IllegalArgumentException error) {
        log.warn("easyv_property_presentation_invalid objectKey={} objectId={} field=pageSemantics",
            row.reference().objectKey(), row.reference().objectId());
        presentations.put("pageSemantics", new PropertyPresentation(List.of(),
            "页面文案格式无法识别，未生成业务解释；请展开源记录核对。"));
      }
    }
    if (EasyVOntologyModel.QUALITY_NODE.key().equals(row.reference().objectKey())) {
      for (String field : GenerationQualityEvidenceParser.STRUCTURED_FIELDS) {
        if (!(values.get(field) instanceof String original) || original.isBlank()) continue;
        try {
          var items = GenerationQualityEvidenceParser.present(field, original);
          String completeness = values.get("truncatedFields") instanceof String truncated
              ? GenerationQualityEvidenceParser.isTruncated(field, truncated)
                  ? "这部分内容已被截断，不能按完整记录判断。"
                  : "这份记录未标记截断，但仍不包含完整的模型输入。"
              : "记录未说明是否截断，内容完整性待核实。";
          presentations.put(field, new PropertyPresentation(items,
              "这是系统当时的理解，是否理解正确、是否落实还需核对。" + completeness));
        } catch (IllegalArgumentException error) {
          log.warn("easyv_property_presentation_invalid objectKey={} objectId={} field={}",
              row.reference().objectKey(), row.reference().objectId(), field);
          presentations.put(field, new PropertyPresentation(List.of(),
              "理解记录或截断信息的格式无法识别，未生成业务解释；请展开源记录核对。"));
        }
      }
    } else if (EasyVOntologyModel.FEEDBACK.key().equals(row.reference().objectKey())
        && values.get("userInput") instanceof String original && !original.isBlank()) {
      var display = EasyVUserInputPresentation.present(original);
      if (display.unresolvedReference() || !display.text().equals(original) || Boolean.TRUE.equals(values.get("userInputTruncated"))) {
        String notice = display.unresolvedReference()
            ? "引用标记缺少名称或格式无法识别，未猜测选中对象；请展开源记录核对。"
            : display.text().equals(original) ? "原话按源记录显示。"
            : "选中对象以源记录中的名称显示，完整原话可展开核对。";
        if (Boolean.TRUE.equals(values.get("userInputTruncated"))) notice += "原话已被截断，不能按完整需求判断。";
        presentations.put("userInput", new PropertyPresentation(display.unresolvedReference() ? List.of()
            : List.of(new GenerationQualityEvidenceParser.DisplayItem("用户原话", display.text())), notice));
      }
    }
    return Collections.unmodifiableMap(presentations);
  }

  /** 所选对象的关联数量来自目标对象声明的 count，不能用预览页长度代替。 */
  private List<RelatedMetric> relatedMetrics(ObjectQueryPort.Row selected, SemanticQueryPort.AccessContext access, Instant capturedAt) {
    List<RelatedMetric> result = new ArrayList<>();
    for (var link : model.require(selected.reference().objectKey()).links()) {
      if (!OBJECTS.contains(link.targetObjectKey()) || link.cardinality() != OntologyLink.Cardinality.ONE_TO_MANY
          || model.require(link.targetObjectKey()).referenceData()) continue;
      var target = model.require(link.targetObjectKey());
      var metric = target.findMetric("count").orElseThrow(() -> new BackendException("OBJECT_MODEL_INVALID", "关联对象未声明数量指标：" + target.key()));
      Object value = selected.properties().get(link.sourceProperty());
      long count = 0;
      if (value != null) {
        var intent = new QueryIntent(target.key(), List.of(metric.key()), List.of(),
            List.of(new QueryIntent.Filter(link.targetProperty(), QueryIntent.Operator.EQUALS, List.of(value.toString()))),
            new QueryIntent.TimeSpec(null, new TimeExpression("所选对象的全部关联记录", TimeExpression.Kind.ALL,
                null, null, null, null, null, null), null), null, List.of(), 1);
        var rows = queries.execute(compiler.compile(intent, capturedAt).require(), access).rows();
        if (rows.size() != 1) throw new BackendException("SEMANTIC_RESULT_INVALID", "关联统计没有返回唯一数量：" + link.key());
        try { count = new BigDecimal(String.valueOf(rows.getFirst().get(metric.key()))).longValueExact(); }
        catch (NumberFormatException | ArithmeticException error) {
          throw new BackendException("SEMANTIC_RESULT_INVALID", "关联统计的数量不是整数：" + link.key(), error);
        }
        if (count < 0) throw new BackendException("SEMANTIC_RESULT_INVALID", "关联统计的数量不能为负：" + link.key());
      }
      result.add(new RelatedMetric(link.key(), metric.label(), metric.description(), count));
    }
    return List.copyOf(result);
  }

  /** 全量按家族计数，关系约束与对象读取共用本体声明；不能按已加载的预览页数统计。 */
  private ComponentSummary componentSummary(ObjectQueryPort.Row selected, SemanticQueryPort.AccessContext access, Instant capturedAt) {
    var type = model.require(selected.reference().objectKey());
    var link = type.requireLink("components");
    var value = selected.properties().get(link.sourceProperty());
    if (!(value instanceof String id) || id.isBlank()) {
      throw new BackendException("OBJECT_QUERY_INVALID", "所选对象缺少组件关系定位属性：" + link.sourceProperty());
    }
    if (type.key().equals(EasyVOntologyModel.PROTOTYPE_LAYOUT.key()) && !"ok".equals(selected.properties().get("parseStatus"))) {
      throw new BackendException("OBJECT_SUMMARY_UNAVAILABLE", "原型结构未成功解析，无法统计组件构成。");
    }
    var intent = new QueryIntent(link.targetObjectKey(), List.of("count"), List.of("chartFamily"),
        List.of(new QueryIntent.Filter(link.targetProperty(), QueryIntent.Operator.EQUALS, List.of(id))),
        new QueryIntent.TimeSpec(null, new TimeExpression("所选对象的全部组件", TimeExpression.Kind.ALL,
            null, null, null, null, null, null), null), null,
        List.of(new QueryIntent.Order("count", QueryIntent.Direction.DESC), new QueryIntent.Order("chartFamily", QueryIntent.Direction.ASC)), null);
    var compiled = compiler.compile(intent, capturedAt).require();
    var rows = queries.execute(compiled, access).rows();
    List<FamilyCount> groups = new ArrayList<>();
    for (var row : rows) {
      Object family = row.get("chartFamily");
      if (!row.containsKey("chartFamily") || (family != null && !(family instanceof String))) {
        throw new BackendException("SEMANTIC_RESULT_INVALID", "组件构成缺少有效图表家族。");
      }
      long count;
      try { count = new BigDecimal(String.valueOf(row.get("count"))).longValueExact(); }
      catch (NumberFormatException | ArithmeticException error) {
        throw new BackendException("SEMANTIC_RESULT_INVALID", "组件构成的数量不是整数。", error);
      }
      if (count <= 0) throw new BackendException("SEMANTIC_RESULT_INVALID", "组件构成的分组数量必须大于零。");
      var filter = new QueryIntent.Filter("chartFamily", family == null ? QueryIntent.Operator.NOT_SET : QueryIntent.Operator.EQUALS,
          family == null ? List.of() : List.of((String) family));
      groups.add(new FamilyCount((String) family, count, filter));
    }
    return new ComponentSummary(groups.stream().mapToLong(FamilyCount::count).sum(), List.copyOf(groups));
  }

  private static void requireObject(String key) {
    if (key == null || !OBJECTS.contains(key)) throw new BackendException("OBJECT_QUERY_INVALID", "对象类型不在正式读取目录中。");
  }
}
