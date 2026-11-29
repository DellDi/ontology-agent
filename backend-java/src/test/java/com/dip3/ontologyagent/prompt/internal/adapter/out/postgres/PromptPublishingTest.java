package com.dip3.ontologyagent.prompt.internal.adapter.out.postgres;

import com.dip3.ontologyagent.auth.AccessScope;
import com.dip3.ontologyagent.auth.AuthSession;
import com.dip3.ontologyagent.auth.IdentityAccountService;
import com.dip3.ontologyagent.ontology.OntologyRepository;
import com.dip3.ontologyagent.prompt.internal.application.PromptService;
import com.dip3.ontologyagent.support.BackendException;
import com.dip3.ontologyagent.support.MigrationTestSupport;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

@Testcontainers
@SpringJUnitConfig(PromptPublishingTest.Config.class)
class PromptPublishingTest {
  private static final String KEY = "easyv-chart-recommendation-planner";
  private static final String ONTOLOGY = "ontology-java-multidomain-v2";
  private static final AuthSession ADMIN = actor(List.of(IdentityAccountService.PLATFORM_ADMIN));
  @Container
  static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17.8-alpine");

  @Autowired private PromptService service;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private OntologyRepository ontologyRepository;

  @BeforeAll
  static void migrate() {
    MigrationTestSupport.migrate(POSTGRES);
  }

  @Test
  void publicationAndRollbackKeepExactVersionsAndAudit() {
    var first = service.active(KEY, ONTOLOGY);
    assertEquals(KEY + ":1", first.id());
    assertTrue(first.render(Map.of("templateId", "comparison")).contains("comparison"));
    assertEquals("PROMPT_BINDINGS_INVALID", assertThrows(BackendException.class,
        () -> first.render(Map.of())).code());
    assertEquals("PROMPT_ADMIN_FORBIDDEN", assertThrows(BackendException.class,
        () -> service.publish(KEY, 1, ONTOLOGY, "{{templateId}}", actor(List.of()), "unauthorized")).code());
    assertEquals("PROMPT_VARIABLES_INVALID", assertThrows(BackendException.class,
        () -> service.publish(KEY, 1, ONTOLOGY, "使用 {{unapprovedTool}}", ADMIN, "invalid")).code());
    assertEquals("PROMPT_ONTOLOGY_VERSION_MISMATCH", assertThrows(BackendException.class,
        () -> service.active(KEY, "unbound-ontology")).code());
    assertEquals(1, service.history(KEY, ADMIN).versions().size());

    var second = service.publish(KEY, 1, ONTOLOGY, "新版指引 {{templateId}}", ADMIN, "publish");
    verify(ontologyRepository, org.mockito.Mockito.atLeastOnce()).published(ONTOLOGY);
    assertEquals(KEY + ":2", service.active(KEY, ONTOLOGY).id());
    assertEquals(first, service.pinned(KEY, 1, ONTOLOGY));
    assertEquals("新版指引 comparison", second.render(Map.of("templateId", "comparison")));
    assertFalse(first.render(Map.of("templateId", "comparison")).contains("新版指引"));
    assertEquals("PROMPT_ACTIVE_VERSION_CONFLICT", assertThrows(BackendException.class,
        () -> service.activate(KEY, 1, 1, ADMIN, "stale")).code());

    assertEquals(first, service.activate(KEY, 1, 2, ADMIN, "rollback"));
    assertEquals(first, service.active(KEY, ONTOLOGY));
    assertEquals(List.of(second, first), service.history(KEY, ADMIN).versions());
    assertEquals(List.of(KEY + ":2", KEY + ":1"), jdbc.queryForList("""
        select payload ->> 'promptVersionId' from platform.audit_events
        where event_type = 'prompt.version.activated' order by correlation_id
        """, String.class));
    assertEquals(2, jdbc.queryForObject("""
        select count(*) from platform.audit_events where event_type = 'prompt.version.activated' and user_id = '42'
        """, Integer.class));

    jdbc.execute("""
        alter table platform.audit_events add constraint reject_prompt_test_audit
        check (correlation_id <> 'fail-audit')
        """);
    assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
        () -> service.publish(KEY, 1, ONTOLOGY, "事务 {{templateId}}", ADMIN, "fail-audit"));
    assertEquals(first, service.active(KEY, ONTOLOGY));
    assertEquals(List.of(second, first), service.history(KEY, ADMIN).versions());
  }

  private static AuthSession actor(List<String> roles) {
    return new AuthSession("auth", "42", "管理员", new AccessScope("org", List.of(), List.of(), roles), Instant.MAX);
  }

  @Configuration(proxyBeanMethods = false)
  @EnableTransactionManagement(proxyTargetClass = true)
  @Import({PromptService.class, PostgresPromptStore.class})
  static class Config {
    @Bean
    DataSource dataSource() {
      return new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    @Bean
    JdbcTemplate jdbcTemplate(DataSource source) {
      return new JdbcTemplate(source);
    }

    @Bean
    JdbcTransactionManager transactionManager(DataSource source) {
      return new JdbcTransactionManager(source);
    }

    @Bean
    OntologyRepository ontologyRepository() {
      return mock(OntologyRepository.class);
    }
  }
}
