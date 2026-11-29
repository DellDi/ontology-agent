package com.dip3.ontologyagent.prompt.internal.application;

import com.dip3.ontologyagent.auth.AuthSession;
import com.dip3.ontologyagent.auth.IdentityAccountService;
import com.dip3.ontologyagent.ontology.OntologyRepository;
import com.dip3.ontologyagent.prompt.api.PromptCatalog;
import com.dip3.ontologyagent.support.BackendException;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PromptService implements PromptCatalog {
  private final PromptStore store;
  private final OntologyRepository ontologies;

  public PromptService(PromptStore store, OntologyRepository ontologies) {
    this.store = store;
    this.ontologies = ontologies;
  }

  @Override
  public Version active(String key, String ontologyVersionId) {
    return requireOntology(store.active(key, false), ontologyVersionId);
  }

  @Override
  public Version pinned(String key, int version, String ontologyVersionId) {
    return requireOntology(store.version(key, version), ontologyVersionId);
  }

  private static Version requireOntology(Version version, String ontologyVersionId) {
    if (!version.ontologyVersionId().equals(ontologyVersionId)) {
      throw new BackendException("PROMPT_ONTOLOGY_VERSION_MISMATCH", "Prompt 未绑定此执行的本体版本。");
    }
    return version;
  }

  public record History(int activeVersion, List<Version> versions) {}

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public History history(String key, AuthSession actor) {
    requireAdmin(actor);
    return new History(store.active(key, false).version(), store.versions(key));
  }

  @Transactional
  public Version publish(String key, int expectedActive, String ontologyVersionId, String content,
                         AuthSession actor, String traceId) {
    Version previous = lockedActive(key, expectedActive, actor);
    if (ontologyVersionId == null || ontologyVersionId.isBlank()) {
      throw new BackendException("PROMPT_ONTOLOGY_VERSION_REQUIRED", "发布 Prompt 时须指定已发布本体版本。");
    }
    ontologies.published(ontologyVersionId);
    var candidate = new Version(key, store.nextVersion(key), ontologyVersionId, content, previous.requiredVariables());
    candidate.validate();
    store.insert(candidate, actor.userId());
    var published = store.version(key, candidate.version());
    store.activate(previous, published, actor, traceId);
    return published;
  }

  @Transactional
  public Version activate(String key, int version, int expectedActive, AuthSession actor, String traceId) {
    Version previous = lockedActive(key, expectedActive, actor);
    if (version == previous.version()) return previous;
    Version candidate = store.version(key, version);
    ontologies.published(candidate.ontologyVersionId());
    candidate.validate();
    store.activate(previous, candidate, actor, traceId);
    return candidate;
  }

  private Version lockedActive(String key, int expectedActive, AuthSession actor) {
    requireAdmin(actor);
    if (expectedActive <= 0) {
      throw new BackendException("PROMPT_ACTIVE_VERSION_REQUIRED", "须提供操作前读到的活动版本。");
    }
    Version current = store.active(key, true);
    if (current.version() != expectedActive) {
      throw new BackendException("PROMPT_ACTIVE_VERSION_CONFLICT", "活动 Prompt 版本已变化，请重新读取。");
    }
    return current;
  }

  private static void requireAdmin(AuthSession actor) {
    if (!actor.scope().roleCodes().contains(IdentityAccountService.PLATFORM_ADMIN)) {
      throw new BackendException("PROMPT_ADMIN_FORBIDDEN", "无权管理平台 Prompt。");
    }
  }
}
