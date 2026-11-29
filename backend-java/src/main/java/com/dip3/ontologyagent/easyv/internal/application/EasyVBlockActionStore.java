package com.dip3.ontologyagent.easyv.internal.application;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
public interface EasyVBlockActionStore {
  record Action(String id,String sessionId,String invocationId,String owner,String status,Map<String,Object> prepared,
                Map<String,Object> result,String error,Instant updatedAt) {
    public boolean reusable() {
      return Set.of("prepared", "applying", "unknown", "context_pending", "verified").contains(status);
    }
  }
  Action create(String session,String invocation,String owner,Map<String,Object> prepared);
  Optional<Action> latest(String session,String invocation,String owner);
  Action require(String id,String session,String owner);
  Optional<Instant> claim(String id);
  void finish(String id,Instant claimedAt,String status,Map<String,Object> result,String error);
}
