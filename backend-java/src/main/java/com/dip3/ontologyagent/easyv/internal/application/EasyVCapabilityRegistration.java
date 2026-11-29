package com.dip3.ontologyagent.easyv.internal.application;

import com.dip3.ontologyagent.auth.AuthSession;
import com.dip3.ontologyagent.capability.api.CapabilityDescriptor;
import com.dip3.ontologyagent.capability.api.CapabilityExecutionContext;
import com.dip3.ontologyagent.capability.api.CapabilityId;
import com.dip3.ontologyagent.capability.api.CapabilityRegistration;
import com.dip3.ontologyagent.capability.api.FollowUpPolicy;
import com.dip3.ontologyagent.capability.api.InitialCapabilityCandidate;
import com.dip3.ontologyagent.capability.api.ResolvedScopeSnapshot;
import com.dip3.ontologyagent.easyv.internal.domain.EasyVCapabilityPolicy;
import com.dip3.ontologyagent.easyv.internal.domain.EasyVGenerationOntology;
import com.dip3.ontologyagent.easyv.internal.domain.EasyVInvocationContract;
import com.dip3.ontologyagent.ontology.OntologyCatalog;
import com.dip3.ontologyagent.semantic.api.SemanticModel;
import com.dip3.ontologyagent.semantic.api.SemanticQueryCompiler;
import com.dip3.ontologyagent.support.BackendException;
import com.dip3.ontologyagent.tooling.WorkflowResult;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** EasyV 生成质量分析能力：语义层查询 + 冻结数据集版本 + 提交时冻结的数据范围。 */
@Component
@ConditionalOnProperty(prefix = "dip3.easyv", name = "enabled", havingValue = "true")
public final class EasyVCapabilityRegistration implements CapabilityRegistration {
  public static final CapabilityId ID =
      new CapabilityId(EasyVGenerationOntology.DOMAIN_KEY, EasyVGenerationOntology.CAPABILITY_KEY);
  private static final CapabilityDescriptor DESCRIPTOR =
      new CapabilityDescriptor(
          ID,
          "AI 大屏生成质量分析",
          Set.of(
              EasyVGenerationOntology.ENTITY_KEY,
              EasyVGenerationOntology.METRIC_KEY,
              EasyVGenerationOntology.TIME_KEY),
          EasyVGenerationOntology.REQUIRED_DATA_PRODUCT_KEYS,
          Set.of(EasyVSemanticAgent.DATA_SCOPE_EVIDENCE),
          Set.of(EasyVSemanticAgent.CLAIM_KIND),
          EasyVInvocationContract.CONTRACT);
  private final EasyVMainAgent mainAgent;
  private final EasyVScopeResolver scopes;
  private final FollowUpPolicy followUpPolicy;

  public EasyVCapabilityRegistration(EasyVMainAgent mainAgent, EasyVScopeResolver scopes,
                                     SemanticModel semantic, SemanticQueryCompiler compiler, EasyVObjectSelectionService selections) {
    this.mainAgent = mainAgent;
    this.scopes = scopes;
    this.followUpPolicy = new EasyVFollowUpPolicy(semantic, compiler, selections);
  }

  @Override
  public CapabilityDescriptor descriptor() {
    return DESCRIPTOR;
  }

  @Override
  public String exampleQuestion() {
    return "分析本月 EasyV 大屏生成质量与各阶段耗时";
  }

  @Override
  public InitialCapabilityCandidate initialQuestionCandidate(String question) {
    return EasyVCapabilityPolicy.supportsInitial(question)
        ? InitialCapabilityCandidate.matched(ID)
        : InitialCapabilityCandidate.notMatched(ID);
  }

  @Override
  public void validateInitialQuestion(String question) {
    if (!EasyVCapabilityPolicy.supportsInitial(question)) {
      throw new BackendException("ANALYSIS_CAPABILITY_UNSUPPORTED", "当前问题不是可执行的 EasyV 大屏生成质量分析问题。");
    }
  }

  @Override
  public FollowUpPolicy followUpPolicy() {
    return followUpPolicy;
  }

  @Override
  public void validateCatalog(OntologyCatalog ontology) {
    EasyVGenerationOntology.validate(
        EasyVGenerationOntology.ENTITY_KEY,
        EasyVGenerationOntology.METRIC_KEY,
        EasyVGenerationOntology.TIME_KEY,
        ontology);
  }

  @Override
  public ResolvedScopeSnapshot resolveScope(AuthSession principal) {
    return scopes.resolveScope(principal);
  }

  @Override
  public void validateScope(ResolvedScopeSnapshot scope, AuthSession principal) {
    scopes.validateScope(scope, principal);
  }

  @Override
  public Map<String, Object> pinExecutionAssets(String selectedObjectKey, Map<String, String> productVersions,
                                                String ontologyVersionId, boolean readOnlySelection) {
    if (!readOnlySelection) return Map.of();
    return mainAgent.pinExecutionAssets(selectedObjectKey, productVersions, ontologyVersionId);
  }

  @Override
  public WorkflowResult execute(CapabilityExecutionContext context, ResolvedScopeSnapshot scope) {
    return mainAgent.execute(
        context.principal(),
        context.turn(),
        context.executionId(),
        context.ontology(),
        context.datasetVersionSetId(),
        scope,
        context.traceId(),
        context.leaseOwner(),
        context.progress());
  }
}
