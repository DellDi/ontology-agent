package com.dip3.ontologyagent.prompt.internal.adapter.in.http;

import com.dip3.ontologyagent.auth.AuthSession;
import com.dip3.ontologyagent.auth.CookieSessionAuthenticator;
import com.dip3.ontologyagent.config.TraceFilter;
import com.dip3.ontologyagent.prompt.api.PromptCatalog.Version;
import com.dip3.ontologyagent.prompt.internal.application.PromptService;
import com.dip3.ontologyagent.support.BackendException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController
@RequestMapping("/api/admin/prompts/{key}")
class PromptAdminController {
  private static final org.slf4j.Logger log = LoggerFactory.getLogger(PromptAdminController.class);
  private final CookieSessionAuthenticator auth;
  private final PromptService prompts;

  PromptAdminController(CookieSessionAuthenticator auth, PromptService prompts) {
    this.auth = auth;
    this.prompts = prompts;
  }

  @GetMapping("/versions")
  PromptService.History history(@PathVariable String key, HttpServletRequest request) {
    return prompts.history(key, requireAuth(request));
  }

  record Publish(int expectedActiveVersion, String ontologyVersionId, String content) {}

  @PostMapping("/versions")
  Version publish(@PathVariable String key, @RequestBody Publish body, HttpServletRequest request) {
    return prompts.publish(key, body.expectedActiveVersion(), body.ontologyVersionId(), body.content(),
        requireAuth(request), TraceFilter.from(request));
  }

  record Activate(int expectedActiveVersion) {}

  @PostMapping("/versions/{version}/activate")
  Version activate(@PathVariable String key, @PathVariable int version, @RequestBody Activate body,
                   HttpServletRequest request) {
    return prompts.activate(key, version, body.expectedActiveVersion(), requireAuth(request), TraceFilter.from(request));
  }

  @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
  @ResponseStatus(HttpStatus.BAD_REQUEST)
  Map<String, String> invalidRequest(Exception error, HttpServletRequest request) {
    String traceId = TraceFilter.from(request);
    log.warn("request_rejected code=PROMPT_REQUEST_INVALID traceId={} path={} errorType={}",
        traceId, request.getRequestURI(), error.getClass().getSimpleName());
    return Map.of("code", "PROMPT_REQUEST_INVALID", "error", "Prompt 请求的参数或 JSON 格式无效。",
        "traceId", traceId);
  }

  private AuthSession requireAuth(HttpServletRequest request) {
    return auth.authenticate(request).orElseThrow(() -> new BackendException("AUTH_REQUIRED", "未登录。"));
  }
}
