package com.dip3.ontologyagent.action.api;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

public interface ActionRuntime {
    record Proposal(String type, String key, String invocationTool) {}

    record Action(String id, String sessionId, String proposalKey, String owner, String status,
                  Map<String, Object> prepared, Map<String, Object> result, String error, Instant updatedAt) {
        public boolean reusable() {
            return Set.of("prepared", "applying", "unknown", "context_pending", "verified").contains(status);
        }
    }

    record Outcome(String status, Map<String, Object> result, String error) {
        public Outcome {
            if (!Set.of("verified", "context_pending", "conflict", "failed", "unknown").contains(status)) {
                throw new IllegalArgumentException("Invalid action outcome: " + status);
            }
        }
    }

    Optional<Action> latest(Proposal proposal, String session, String owner);

    Optional<Action> latestMatching(String type, String session, String owner, Map<String, Object> preparedIdentity);

    Action prepare(Proposal proposal, String session, String owner, Map<String, Object> prepared);

    Action require(String type, String id, String session, String owner);

    Action confirm(String type, Action action, Function<Boolean, Outcome> execute);
}
