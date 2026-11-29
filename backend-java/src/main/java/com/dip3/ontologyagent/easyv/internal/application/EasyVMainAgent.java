package com.dip3.ontologyagent.easyv.internal.application;

import com.dip3.ontologyagent.agent.AgentTurn;
import com.dip3.ontologyagent.auth.AuthSession;
import com.dip3.ontologyagent.capability.api.ExecutionProgress;
import com.dip3.ontologyagent.capability.api.ResolvedScopeSnapshot;
import com.dip3.ontologyagent.ontology.OntologyCatalog;
import com.dip3.ontologyagent.tooling.WorkflowResult;
import java.util.Map;

public interface EasyVMainAgent {
  Map<String, Object> pinExecutionAssets(String selectedObjectKey, Map<String, String> productVersions,
                                         String ontologyVersionId);

  WorkflowResult execute(
      AuthSession principal,
      AgentTurn turn,
      String executionId,
      OntologyCatalog ontology,
      String datasetVersionSetId,
      ResolvedScopeSnapshot scope,
      String traceId,
      String leaseOwner,
      ExecutionProgress progress);
}
