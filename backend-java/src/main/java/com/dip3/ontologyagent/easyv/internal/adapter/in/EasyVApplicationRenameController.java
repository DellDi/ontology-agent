package com.dip3.ontologyagent.easyv.internal.adapter.in;

import com.dip3.ontologyagent.auth.AuthSession;
import com.dip3.ontologyagent.auth.CookieSessionAuthenticator;
import com.dip3.ontologyagent.config.TraceFilter;
import com.dip3.ontologyagent.easyv.internal.application.EasyVApplicationRenameService;
import com.dip3.ontologyagent.support.BackendException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;

@RestController
@ConditionalOnProperty(prefix = "dip3.easyv", name = "enabled", havingValue = "true")
@RequestMapping("/api/analysis/sessions/{sessionId}/application-renames")
public class EasyVApplicationRenameController {
  private static final Logger log = LoggerFactory.getLogger(EasyVApplicationRenameController.class);
  private final CookieSessionAuthenticator auth;
  private final EasyVApplicationRenameService renames;

  public EasyVApplicationRenameController(CookieSessionAuthenticator auth, EasyVApplicationRenameService renames) {
    this.auth = auth;
    this.renames = renames;
  }

  @GetMapping("/latest")
  public ResponseEntity<EasyVApplicationRenameService.View> latest(@PathVariable String sessionId,
      @RequestParam(required = false) String executionId, @RequestParam(required = false) String datasetVersionSetId,
      @RequestParam(required = false) String appId, HttpServletRequest request) {
    return renames.latest(sessionId, viewer(request), executionId, datasetVersionSetId, appId)
        .map(view -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(view))
        .orElseGet(() -> ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build());
  }

  @PostMapping(path = "/prepare", consumes = "application/json")
  public EasyVApplicationRenameService.View prepare(@PathVariable String sessionId,
      @RequestBody EasyVApplicationRenameService.Request body, HttpServletRequest request) {
    return renames.prepare(sessionId, viewer(request), body);
  }

  @PostMapping("/{actionId}/confirm")
  public EasyVApplicationRenameService.View confirm(@PathVariable String sessionId, @PathVariable String actionId,
      HttpServletRequest request) {
    return renames.confirm(sessionId, viewer(request), actionId);
  }

  @ExceptionHandler(HttpMessageNotReadableException.class)
  public ResponseEntity<Map<String, String>> invalidBody(HttpServletRequest request) {
    String traceId = TraceFilter.from(request);
    log.warn("easyv_application_rename_invalid_body traceId={}", traceId);
    return ResponseEntity.badRequest().body(Map.of("code", "ACTION_REQUEST_INVALID", "error", "改名请求的 JSON 无效。",
        "traceId", traceId));
  }

  private AuthSession viewer(HttpServletRequest request) {
    return auth.authenticate(request).orElseThrow(() -> new BackendException("AUTH_REQUIRED", "未登录。"));
  }
}
