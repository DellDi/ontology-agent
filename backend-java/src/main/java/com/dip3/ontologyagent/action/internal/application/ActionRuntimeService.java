package com.dip3.ontologyagent.action.internal.application;

import com.dip3.ontologyagent.action.api.ActionRuntime;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class ActionRuntimeService implements ActionRuntime {
    private static final Logger log = LoggerFactory.getLogger(ActionRuntimeService.class);
    private final ActionStore store;

    public ActionRuntimeService(ActionStore store) {
        this.store = store;
    }

    @Override
    public Optional<Action> latest(Proposal proposal, String session, String owner) {
        return store.latest(proposal, session, owner);
    }

    @Override
    public Optional<Action> latestMatching(String type, String session, String owner, Map<String, Object> preparedIdentity) {
        return store.latestMatching(type, session, owner, preparedIdentity);
    }

    @Override
    public Action prepare(Proposal proposal, String session, String owner, Map<String, Object> prepared) {
        return store.create(proposal, session, owner, prepared);
    }

    @Override
    public Action require(String type, String id, String session, String owner) {
        return store.require(type, id, session, owner);
    }

    @Override
    public Action confirm(String type, Action action, Function<Boolean, Outcome> execute) {
        if (action.status().equals("verified")) return action;
        var claim = store.claim(action.id());
        if (claim.isPresent()) {
            var attempt = claim.get();
            Outcome outcome;
            try {
                outcome = execute.apply(attempt.recovery());
            } catch (RuntimeException error) {
                log.error("action_execution_outcome_unknown type={} actionId={}", type, action.id(), error);
                outcome = new Outcome("unknown", Map.of(), "动作结果待核查，请核查同一次确认。");
            }
            store.finish(action.id(), attempt.at(), outcome);
        }
        return require(type, action.id(), action.sessionId(), action.owner());
    }
}
