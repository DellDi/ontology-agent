package com.dip3.ontologyagent.easyv.internal.adapter.out.writeback;

import com.dip3.ontologyagent.action.api.ActionRuntime.Proposal;
import com.dip3.ontologyagent.action.internal.adapter.out.postgres.PostgresActionStore;
import com.dip3.ontologyagent.action.internal.application.ActionRuntimeService;
import com.dip3.ontologyagent.analysis.AnalysisSessionRepository;
import com.dip3.ontologyagent.auth.AccessScope;
import com.dip3.ontologyagent.auth.AuthSession;
import com.dip3.ontologyagent.auth.CookieSessionAuthenticator;
import com.dip3.ontologyagent.config.ApiExceptionHandler;
import com.dip3.ontologyagent.easyv.internal.adapter.in.EasyVApplicationRenameController;
import com.dip3.ontologyagent.easyv.internal.application.EasyVApplicationRenamePort;
import com.dip3.ontologyagent.easyv.internal.application.EasyVApplicationRenamePort.Target;
import com.dip3.ontologyagent.easyv.internal.application.EasyVApplicationRenameService;
import com.dip3.ontologyagent.easyv.internal.application.EasyVObjectReadService;
import com.dip3.ontologyagent.easyv.internal.application.EasyVScopeResolver;
import com.dip3.ontologyagent.semantic.api.ObjectQueryPort;
import com.dip3.ontologyagent.support.BackendException;
import com.dip3.ontologyagent.support.JsonCodec;
import com.dip3.ontologyagent.support.MigrationTestSupport;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers
class EasyVApplicationRenameIntegrationTest {
  @Container static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17.8-alpine");
  static final JsonCodec JSON = new JsonCodec();
  static JdbcTemplate jdbc;
  static EasyVApplicationRenameDatabaseAdapter source;
  static ActionRuntimeService actions;

  @BeforeAll static void database() {
    jdbc = new JdbcTemplate(new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
    Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
        .locations("classpath:db/migration").target("36").load().migrate();
    session("history-session");
    jdbc.update("""
        insert into platform.agent_invocations(id,session_id,execution_id,owner_user_id,agent_name,tool_name,kind,input,status,trace_id,started_at,created_at,updated_at)
        values ('history-invocation','history-session','execution','7','easyv','preview_block_improvement','subtool','{}','completed','trace',now(),now(),now())
        """);
    jdbc.update("""
        insert into platform.easyv_block_actions(id,session_id,invocation_id,owner_user_id,status,prepared,result,history)
        values ('history-action','history-session','history-invocation','7','verified','{"old":true}','{"readback":true}',
          '[{"status":"verified"}]')
        """);
    MigrationTestSupport.migrate(POSTGRES);
    actions = new ActionRuntimeService(new PostgresActionStore(jdbc, JSON));
    jdbc.execute("create schema easyv_saas");
    jdbc.execute("""
        create table easyv_saas.ai_screen_app (
          app_id varchar(128) primary key, app_name varchar(255), update_time timestamp not null,
          user_id bigint not null, space_id bigint not null, team_id bigint not null, scope_type varchar(16) not null,
          is_delete varchar(2), generation_task_id varchar(128), app_layout jsonb
        )
        """);
    jdbc.execute("create role rename_fixture login password 'rename_fixture'");
    jdbc.execute("grant usage on schema easyv_saas to rename_fixture");
    jdbc.execute("""
        grant select (app_id, app_name, update_time, user_id, space_id, team_id, scope_type, is_delete),
              update (app_name, update_time) on easyv_saas.ai_screen_app to rename_fixture
        """);
    var scoped = new JdbcTemplate(new DriverManagerDataSource(POSTGRES.getJdbcUrl(), "rename_fixture", "rename_fixture"));
    source = new EasyVApplicationRenameDatabaseAdapter(scoped, "easyv_saas");
  }

  @Test void migrationPreservesPreparedResultsAndPreventsCrossActionLookup() {
    var prior = actions.latest(new Proposal("easyv-block-improvement", "history-invocation", "preview_block_improvement"),
        "history-session", "7").orElseThrow();
    assertEquals("history-action", prior.id());
    assertEquals("verified", prior.status());
    assertEquals(Map.of("old", true), prior.prepared());
    assertEquals(Map.of("readback", true), prior.result());
    assertEquals("verified", jdbc.queryForObject("select history->0->>'status' from platform.easyv_block_actions where id=?", String.class, prior.id()));
    assertEquals("ACTION_NOT_FOUND", assertThrows(BackendException.class,
        () -> actions.require("easyv-application-rename", prior.id(), "history-session", "7")).code());
  }

  @Test void renameUsesAuthorizedPreviewAndRecoversCommittedWriteWithoutRepeatingIt() throws Exception {
    String session = "rename-session-" + UUID.randomUUID();
    session(session);
    String app = "recovery-app";
    application(app);
    var realSource = spy(source);
    doAnswer(call -> {
      call.callRealMethod();
      throw new BackendException("EASYV_ACTION_RESULT_UNKNOWN", "连接在提交后断开。");
    }).when(realSource).apply(any(), any(), eq(false));
    var viewer = new AuthSession("cookie", "7", "所有者", new AccessScope("org", List.of(), List.of(), List.of("EASYV_ANALYST")), Instant.MAX);
    var auth = mock(CookieSessionAuthenticator.class);
    when(auth.authenticate(any())).thenReturn(Optional.of(viewer));
    var scopes = mock(EasyVScopeResolver.class);
    when(scopes.executionPrincipal(viewer)).thenReturn(viewer);
    when(scopes.editingUser(viewer)).thenReturn(Optional.of("3"));
    var objects = mock(EasyVObjectReadService.class);
    var allowed = new EasyVObjectReadService.Request("execution", "set", "easyv-ai-application", app, null, List.of(), List.of(), 1, 0);
    var row = new ObjectQueryPort.Row(new ObjectQueryPort.Reference("easyv-ai-application", app, "version"),
        Map.of("appId", app, "userId", "3", "spaceId", "37", "teamId", "4"));
    when(objects.read(session, viewer, allowed)).thenReturn(new EasyVObjectReadService.Result("execution", "set", "ontology",
        new ObjectQueryPort.Page("easyv-ai-application", List.of(row), 1, 0, false), null, null, Map.of(), null, null, Map.of()));
    var service = new EasyVApplicationRenameService(mock(AnalysisSessionRepository.class), objects, scopes, actions, realSource, JSON);
    var mvc = MockMvcBuilders.standaloneSetup(new EasyVApplicationRenameController(auth, service))
        .setControllerAdvice(new ApiExceptionHandler()).build();
    String base = "/api/analysis/sessions/" + session + "/application-renames/";
    var latest = get(base + "latest").param("executionId", "execution").param("datasetVersionSetId", "set").param("appId", app);
    mvc.perform(latest).andExpect(status().isNoContent()).andExpect(header().string("Cache-Control", "no-store"));
    String request = """
        {"executionId":"execution","datasetVersionSetId":"set","appId":"recovery-app","name":"新应用名","requestId":"abcdefghijklmnopqrstu"}
        """;
    var prepared = mvc.perform(post(base + "prepare").contentType("application/json").content(request))
        .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("prepared"))
        .andExpect(jsonPath("$.beforeName").value("旧应用名")).andReturn();
    String id = (String) JSON.map(prepared.getResponse().getContentAsString()).get("actionId");
    assertEquals("旧应用名", live(app).get("app_name"));
    mvc.perform(post(base + "prepare").contentType("application/json").content(request))
        .andExpect(status().isOk()).andExpect(jsonPath("$.actionId").value(id));
    mvc.perform(post(base + "prepare").contentType("application/json").content(request.replace("新应用名", "其他名称")))
        .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ACTION_REQUEST_CONFLICT"));
    when(scopes.editingUser(viewer)).thenReturn(Optional.of("4"));
    mvc.perform(post(base + id + "/confirm")).andExpect(status().isForbidden());
    mvc.perform(latest).andExpect(status().isForbidden());
    when(scopes.editingUser(viewer)).thenReturn(Optional.of("3"));
    mvc.perform(post(base + id + "/confirm")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("unknown"));
    var committed = live(app);
    assertEquals("新应用名", committed.get("app_name"));
    assertEquals("preserve-task", committed.get("generation_task_id"));
    assertEquals("{\"keep\": true}", committed.get("layout"));
    mvc.perform(latest).andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(jsonPath("$.actionId").value(id)).andExpect(jsonPath("$.status").value("unknown"));
    assertEquals(committed, live(app));
    for (int i = 0; i < 2; i++) {
      mvc.perform(post(base + id + "/confirm")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("verified"));
      assertEquals(committed, live(app));
    }
    verify(realSource, times(2)).apply(any(), any(), anyBoolean());
  }

  @Test void renameRejectsStaleVersionsAndChangedOwnershipEvenWhenTheNameMatches() {
    String app = "conflict-app";
    application(app);
    var target = new Target(app, "3", "37", "4");
    var prepared = source.prepare(target, "预览名称");
    jdbc.update("update easyv_saas.ai_screen_app set app_name=?, update_time=update_time+interval '1 second' where app_id=?", "预览名称", app);
    assertEquals("EASYV_ACTION_REJECTED", assertThrows(BackendException.class, () -> source.apply(target, prepared, false)).code());
    jdbc.update("update easyv_saas.ai_screen_app set user_id=4 where app_id=?", app);
    assertEquals("EASYV_ACTION_FORBIDDEN", assertThrows(BackendException.class, () -> source.apply(target, prepared, true)).code());
  }

  private static void session(String id) {
    jdbc.update("""
        insert into platform.analysis_sessions(id,owner_user_id,organization_id,question_text,saved_context,status,created_at,updated_at)
        values (?, '7', 'org', '核对应用名称', '{}', 'completed', now(), now())
        """, id);
  }

  private static void application(String id) {
    jdbc.update("""
        insert into easyv_saas.ai_screen_app values (?, '旧应用名', timestamp '2026-11-29 00:00:00',
          3,37,4,'USER','0','preserve-task','{"keep":true}')
        """, id);
  }

  private static Map<String, Object> live(String app) {
    return jdbc.queryForMap("select app_name, update_time, generation_task_id, app_layout::text as layout from easyv_saas.ai_screen_app where app_id=?", app);
  }
}
