package com.dip3.ontologyagent.action.internal.application;

import com.dip3.ontologyagent.action.api.ActionRuntime.Action;
import com.dip3.ontologyagent.action.api.ActionRuntime.Outcome;
import com.dip3.ontologyagent.action.api.ActionRuntime.Proposal;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

public interface ActionStore {
    record Claim(Instant at, boolean recovery) {}

    Optional<Action> latest(Proposal proposal, String session, String owner);
    Optional<Action> latestMatching(String type, String session, String owner, Map<String, Object> preparedIdentity);
    Action create(Proposal proposal, String session, String owner, Map<String, Object> prepared);
    Action require(String type, String id, String session, String owner);
    Optional<Claim> claim(String id);
    void finish(String id, Instant claimedAt, Outcome outcome);
}
