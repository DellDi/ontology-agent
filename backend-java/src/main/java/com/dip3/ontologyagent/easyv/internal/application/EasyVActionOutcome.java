package com.dip3.ontologyagent.easyv.internal.application;

import com.dip3.ontologyagent.action.api.ActionRuntime.Outcome;
import com.dip3.ontologyagent.support.BackendException;
import java.util.Map;
import java.util.function.Supplier;

final class EasyVActionOutcome {
  private EasyVActionOutcome() {}

  static Outcome evaluate(Supplier<Outcome> apply) {
    try {
      return apply.get();
    } catch (BackendException error) {
      String status = switch (error.code()) {
        case "EASYV_ACTION_FORBIDDEN", "EASYV_ACTION_NOT_CONFIGURED" -> "failed";
        case "EASYV_ACTION_REJECTED" -> "conflict";
        default -> "unknown";
      };
      return new Outcome(status, Map.of(), error.getMessage());
    }
  }
}
