package com.dip3.ontologyagent.prompt.internal.application;

import com.dip3.ontologyagent.auth.AuthSession;
import com.dip3.ontologyagent.prompt.api.PromptCatalog;
import java.util.List;

public interface PromptStore {
  PromptCatalog.Version active(String key, boolean lock);
  List<PromptCatalog.Version> versions(String key);
  PromptCatalog.Version version(String key, int version);
  int nextVersion(String key);
  void insert(PromptCatalog.Version version, String userId);
  void activate(PromptCatalog.Version previous, PromptCatalog.Version version, AuthSession actor, String traceId);
}
