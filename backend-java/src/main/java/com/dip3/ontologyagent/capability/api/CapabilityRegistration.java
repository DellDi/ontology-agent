package com.dip3.ontologyagent.capability.api;

import com.dip3.ontologyagent.auth.AuthSession;
import com.dip3.ontologyagent.ontology.OntologyCatalog;
import com.dip3.ontologyagent.tooling.WorkflowResult;
import java.util.Map;

public interface CapabilityRegistration {
  CapabilityDescriptor descriptor();

  String exampleQuestion();

  InitialCapabilityCandidate initialQuestionCandidate(String question);

  void validateInitialQuestion(String question);

  /**
   * Domain-owned follow-up behavior. Every registered capability declares its support explicitly.
   */
  FollowUpPolicy followUpPolicy();

  void validateCatalog(OntologyCatalog ontology);

  ResolvedScopeSnapshot resolveScope(AuthSession principal);

  void validateScope(ResolvedScopeSnapshot scope, AuthSession principal);

  /** Versions of optional domain assets that the accepted job may later run. */
  default Map<String, Object> pinExecutionAssets(String selectedObjectKey, Map<String, String> productVersions,
                                                String ontologyVersionId, boolean readOnlySelection) {
    return Map.of();
  }

  /** scope 为提交时冻结并已由 validateScope 校验的授权快照。 */
  WorkflowResult execute(CapabilityExecutionContext context, ResolvedScopeSnapshot scope);
}
