package com.dip3.ontologyagent.toolregistry.api;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Versioned declarations for tools that a domain explicitly makes available to its planner. */
public final class ToolRegistry {
  public enum Access { SEMANTIC, OBJECT, SELECTED_SCOPE, REVIEW }

  public record Input(Set<String> required, Set<String> optional) {
    public Input {
      required = Set.copyOf(required);
      optional = Set.copyOf(optional);
      if (required.stream().anyMatch(optional::contains)) {
        throw new IllegalArgumentException("Tool input fields must be either required or optional");
      }
    }

    boolean accepts(Set<String> keys) {
      return keys.containsAll(required)
          && keys.stream().allMatch(key -> required.contains(key) || optional.contains(key));
    }
  }

  public record Tool(String id, int version, String label, String input, String output, Access access,
                     boolean countsAsQuery, List<Input> inputs) {
    public Tool {
      if (!id.matches("[a-z][a-z0-9_]*") || version < 1 || label.isBlank() || input.isBlank() || output.isBlank()) {
        throw new IllegalArgumentException("Invalid declaration for tool " + id);
      }
      Objects.requireNonNull(access);
      inputs = List.copyOf(inputs);
      if (inputs.isEmpty()) throw new IllegalArgumentException("Tool input is missing for " + id);
    }

    public boolean accepts(Map<String, Object> value) {
      return inputs.stream().anyMatch(shape -> shape.accepts(value.keySet()));
    }

    public Map<String, Object> describe(String inputDescription) {
      return Map.of("name", id, "input", inputDescription, "output", output);
    }
  }

  private final Map<String, Tool> byId;
  private final List<Tool> tools;

  public ToolRegistry(List<Tool> tools) {
    this.tools = List.copyOf(tools);
    var indexed = new LinkedHashMap<String, Tool>();
    for (Tool tool : this.tools) {
      if (indexed.putIfAbsent(tool.id(), tool) != null) {
        throw new IllegalArgumentException("Duplicate tool: " + tool.id());
      }
    }
    byId = Map.copyOf(indexed);
  }

  public List<Tool> tools() {
    return tools;
  }

  public Optional<Tool> find(String id) {
    return Optional.ofNullable(byId.get(id));
  }
}
