package com.dip3.ontologyagent.prompt.api;

import com.dip3.ontologyagent.support.BackendException;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public interface PromptCatalog {
  Version active(String key, String ontologyVersionId);
  Version pinned(String key, int version, String ontologyVersionId);

  record Version(String key, int version, String ontologyVersionId, String content,
                 Set<String> requiredVariables, String createdBy, Instant createdAt) {
    private static final Pattern SLOT = Pattern.compile("\\{\\{([A-Za-z][A-Za-z0-9]*)}}");

    public Version {
      requiredVariables = Set.copyOf(requiredVariables);
    }

    public Version(String key, int version, String ontologyVersionId, String content, Set<String> requiredVariables) {
      this(key, version, ontologyVersionId, content, requiredVariables, null, null);
    }

    @JsonProperty("id")
    public String id() {
      return key + ":" + version;
    }

    public void validate() {
      if (content == null || content.isBlank() || content.length() > 4000) {
        throw new BackendException("PROMPT_CONTENT_INVALID", "Prompt 内容长度须为 1–4000 个字符。");
      }
      var matcher = SLOT.matcher(content);
      var variables = new HashSet<String>();
      while (matcher.find()) variables.add(matcher.group(1));
      String remaining = SLOT.matcher(content).replaceAll("");
      if (!requiredVariables.equals(variables) || remaining.contains("{{") || remaining.contains("}}")) {
        throw new BackendException("PROMPT_VARIABLES_INVALID", "Prompt 占位变量须匹配 " + requiredVariables + "。");
      }
    }

    public String render(Map<String, String> variables) {
      validate();
      if (!requiredVariables.equals(variables.keySet()) || variables.values().stream().anyMatch(String::isBlank)) {
        throw new BackendException("PROMPT_BINDINGS_INVALID", "Prompt 缺少正确的运行时变量。");
      }
      return SLOT.matcher(content).replaceAll(match -> Matcher.quoteReplacement(variables.get(match.group(1))));
    }
  }
}
