package com.dip3.ontologyagent.prompt.internal.adapter.out.postgres;

import com.dip3.ontologyagent.auth.AuthSession;
import com.dip3.ontologyagent.prompt.api.PromptCatalog.Version;
import com.dip3.ontologyagent.prompt.internal.application.PromptStore;
import com.dip3.ontologyagent.support.BackendException;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
class PostgresPromptStore implements PromptStore {
  private static final String SELECT = """
      select v.prompt_key, v.version, v.ontology_version_id, v.content, t.required_variables, v.created_by, v.created_at
      from platform.prompt_templates t
      join platform.prompt_template_versions v on v.prompt_key = t.prompt_key
      where t.prompt_key = ?
      """;
  private static final RowMapper<Version> VERSION = (rs, row) -> new Version(
      rs.getString("prompt_key"), rs.getInt("version"), rs.getString("ontology_version_id"),
      rs.getString("content"), Set.of((String[]) rs.getArray("required_variables").getArray()),
      rs.getString("created_by"), rs.getTimestamp("created_at").toInstant());

  private final JdbcTemplate jdbc;

  PostgresPromptStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public Version active(String key, boolean lock) {
    // Lock the pointer before reading its version so a concurrent publish is visible after waiting.
    if (lock && jdbc.queryForList("""
        select prompt_key from platform.prompt_templates where prompt_key = ? for update
        """, String.class, key).isEmpty()) throw missing(key);
    return jdbc.query(SELECT + " and v.version = t.active_version", VERSION, key)
        .stream().findFirst().orElseThrow(() -> missing(key));
  }

  @Override
  public List<Version> versions(String key) {
    return jdbc.query(SELECT + " order by v.version desc", VERSION, key);
  }

  @Override
  public Version version(String key, int version) {
    return jdbc.query(SELECT + " and v.version = ?", VERSION, key, version)
        .stream().findFirst().orElseThrow(() -> missing(key + ":" + version));
  }

  @Override
  public int nextVersion(String key) {
    return jdbc.queryForObject("""
        select max(version) + 1 from platform.prompt_template_versions where prompt_key = ?
        """, Integer.class, key);
  }

  @Override
  public void insert(Version version, String userId) {
    jdbc.update("""
        insert into platform.prompt_template_versions
          (prompt_key, version, ontology_version_id, content, created_by) values (?, ?, ?, ?, ?)
        """, version.key(), version.version(), version.ontologyVersionId(), version.content(), userId);
  }

  @Override
  public void activate(Version previous, Version version, AuthSession actor, String traceId) {
    jdbc.update("update platform.prompt_templates set active_version = ? where prompt_key = ?",
        version.version(), version.key());
    jdbc.update("""
        insert into platform.audit_events
          (id,user_id,organization_id,session_id,event_type,event_result,event_source,
           correlation_id,payload,created_at,retention_until)
        values (?, ?, ?, ?, 'prompt.version.activated', 'succeeded', 'application', ?,
                jsonb_build_object('previousPromptVersionId', cast(? as text),
                                   'promptVersionId', cast(? as text),
                                   'ontologyVersionId', cast(? as text)),
                now(), now() + interval '180 days')
        """, UUID.randomUUID().toString(), actor.userId(), actor.scope().organizationId(), actor.sessionId(),
        traceId, previous.id(), version.id(), version.ontologyVersionId());
  }

  private static BackendException missing(String key) {
    return new BackendException("PROMPT_VERSION_NOT_FOUND", "找不到 Prompt 版本 " + key + "。");
  }
}
