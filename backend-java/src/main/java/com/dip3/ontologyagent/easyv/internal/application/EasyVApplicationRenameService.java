package com.dip3.ontologyagent.easyv.internal.application;

import com.dip3.ontologyagent.action.api.ActionRuntime;
import com.dip3.ontologyagent.action.api.ActionRuntime.Action;
import com.dip3.ontologyagent.action.api.ActionRuntime.Outcome;
import com.dip3.ontologyagent.analysis.AnalysisSessionRepository;
import com.dip3.ontologyagent.auth.AuthSession;
import com.dip3.ontologyagent.easyv.internal.application.EasyVApplicationRenamePort.Preview;
import com.dip3.ontologyagent.easyv.internal.application.EasyVApplicationRenamePort.Target;
import com.dip3.ontologyagent.easyv.internal.domain.EasyVOntologyModel;
import com.dip3.ontologyagent.support.BackendException;
import com.dip3.ontologyagent.support.JsonCodec;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(prefix = "dip3.easyv", name = "enabled", havingValue = "true")
public class EasyVApplicationRenameService {
  private static final String TYPE = "easyv-application-rename";
  private final AnalysisSessionRepository sessions;
  private final EasyVObjectReadService objects;
  private final EasyVScopeResolver scopes;
  private final ActionRuntime actions;
  private final EasyVApplicationRenamePort source;
  private final JsonCodec json;
  private final ObjectMapper mapper = new ObjectMapper();

  public EasyVApplicationRenameService(AnalysisSessionRepository sessions, EasyVObjectReadService objects,
      EasyVScopeResolver scopes, ActionRuntime actions,
      EasyVApplicationRenamePort source, JsonCodec json) {
    this.sessions = sessions;
    this.objects = objects;
    this.scopes = scopes;
    this.actions = actions;
    this.source = source;
    this.json = json;
  }

  public record Request(String executionId, String datasetVersionSetId, String appId, String name, String requestId) {
    @JsonAnySetter
    public void rejectUnknown(String key, Object value) {
      throw new BackendException("ACTION_REQUEST_INVALID", "改名请求含未定义字段。");
    }
  }

  public record View(String actionId, String appId, String beforeName, String afterName, String status, String error) {}
  private record Prepared(String executionId, String datasetVersionSetId, Target target, Preview preview) {}

  public Optional<View> latest(String session, AuthSession viewer, String execution, String dataset, String appId) {
    validateTarget(execution, dataset, appId);
    var target = authorize(session, viewer, execution, dataset, appId);
    return actions.latestMatching(TYPE, session, viewer.userId(), Map.of(
        "executionId", execution, "target", target))
        .map(action -> view(action, payload(action)));
  }

  public View prepare(String session, AuthSession viewer, Request request) {
    if (request == null) throw new BackendException("ACTION_REQUEST_INVALID", "缺少改名请求。");
    validateTarget(request.executionId(), request.datasetVersionSetId(), request.appId());
    String name = request.name() == null ? "" : request.name().strip();
    if (name.isEmpty() || name.codePointCount(0, name.length()) > 255 || name.codePoints().anyMatch(Character::isISOControl)) {
      throw new BackendException("ACTION_NAME_INVALID", "请输入 1 至 255 个字符的应用名称。");
    }
    if (request.requestId() == null || !request.requestId().matches("[A-Za-z0-9_-]{21}")) {
      throw new BackendException("ACTION_REQUEST_INVALID", "改名请求 ID 无效。");
    }

    var target = authorize(session, viewer, request.executionId(), request.datasetVersionSetId(), request.appId());
    var proposal = new ActionRuntime.Proposal(TYPE, request.requestId(), null);
    var action = actions.latest(proposal, session, viewer.userId()).orElseGet(() -> {
      var preview = source.prepare(target, name);
      var prepared = new Prepared(request.executionId(), request.datasetVersionSetId(), target, preview);
      return actions.prepare(proposal, session, viewer.userId(), json.map(json.write(prepared)));
    });
    var saved = payload(action);
    if (!target.equals(saved.target()) || !name.equals(saved.preview().afterName())
        || !request.executionId().equals(saved.executionId()) || !request.datasetVersionSetId().equals(saved.datasetVersionSetId())) {
      throw new BackendException("ACTION_REQUEST_CONFLICT", "该请求 ID 已用于另一项改名，请重新准备。");
    }
    return view(action, saved);
  }

  public View confirm(String session, AuthSession viewer, String actionId) {
    sessions.requireOwned(session, viewer);
    var action = actions.require(TYPE, actionId, session, viewer.userId());
    var saved = payload(action);
    var current = scopes.executionPrincipal(viewer);
    String appId = saved.target().appId();
    var target = owner(current, appId, objects.readApplicationForAction(session, current, saved.executionId(), appId));
    if (!target.equals(saved.target())) throw new BackendException("ACTION_TARGET_FORBIDDEN", "应用归属已变化，请重新准备。");
    var confirmed = actions.confirm(TYPE, action, recovery -> EasyVActionOutcome.evaluate(() -> {
      String observed = source.apply(target, saved.preview(), recovery);
      if (!saved.preview().afterName().equals(observed)) {
        throw new BackendException("EASYV_ACTION_RESULT_UNKNOWN", "应用名称读回与确认不一致，请核查。");
      }
      return new Outcome("verified", Map.of("appName", observed), null);
    }));
    return view(confirmed, saved);
  }

  private static void validateTarget(String execution, String dataset, String appId) {
    if (execution == null || execution.isBlank() || dataset == null || dataset.isBlank()
        || appId == null || appId.isBlank() || appId.length() > 128) {
      throw new BackendException("ACTION_REQUEST_INVALID", "改名请求缺少来源执行、数据版本或应用 ID。");
    }
  }

  private Target authorize(String session, AuthSession viewer, String execution, String dataset, String appId) {
    var current = scopes.executionPrincipal(viewer);
    var query = new EasyVObjectReadService.Request(execution, dataset, EasyVOntologyModel.APPLICATION.key(),
        appId, null, List.of(), List.of(), 1, 0);
    return owner(current, appId, objects.read(session, current, query));
  }

  private Target owner(AuthSession current, String appId, EasyVObjectReadService.Result result) {
    var rows = result.page().rows();
    String user = scopes.editingUser(current)
        .orElseThrow(() -> new BackendException("EASYV_USER_BINDING_REQUIRED", "请先绑定实际 EasyV 编辑用户。"));
    if (rows.size() != 1) throw forbidden();
    var app = rows.getFirst().properties();
    String space = String.valueOf(app.get("spaceId"));
    String team = String.valueOf(app.get("teamId"));
    if (!appId.equals(app.get("appId")) || !user.equals(String.valueOf(app.get("userId")))
        || !space.matches("[0-9]+") || !team.matches("[0-9]+")) throw forbidden();
    return new Target(appId, user, space, team);
  }

  private Prepared payload(Action action) {
    return mapper.convertValue(action.prepared(), Prepared.class);
  }

  private static View view(Action action, Prepared prepared) {
    return new View(action.id(), prepared.target().appId(), prepared.preview().beforeName(), prepared.preview().afterName(),
        action.status(), action.error());
  }

  private static BackendException forbidden() {
    return new BackendException("ACTION_TARGET_FORBIDDEN", "当前 EasyV 身份无法编辑此应用。");
  }
}
