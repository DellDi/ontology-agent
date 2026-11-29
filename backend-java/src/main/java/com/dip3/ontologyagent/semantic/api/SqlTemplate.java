package com.dip3.ontologyagent.semantic.api;

import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Git 发布的可信查询定义。SQL 只由应用代码装载，模型与用户只能提供绑定值。 */
public record SqlTemplate(String id, int version, List<Source> sources, List<Column> columns, String select) {
  // Templates come from Git. Keep their supported SQL form simple enough to check source boundaries.
  private static final Pattern QUOTED_TOKEN = Pattern.compile("'(?:[^']|'')*'|\"(?:[^\"]|\"\")*\"");
  private static final String RESERVED_SCHEMAS = "facts|platform|identity|ingestion|public|pg_catalog|information_schema|pg_temp";
  private static final Pattern PHYSICAL_SCHEMA = Pattern.compile(
      "(?i)(?:\"(?:" + RESERVED_SCHEMAS + ")\"|\\b(?:" + RESERVED_SCHEMAS + "))\\s*\\.");

  public SqlTemplate {
    if (id == null || !id.matches("[a-z][a-z0-9-]*") || version < 1) {
      throw new IllegalArgumentException("查询模板必须声明合法 ID 与正版本号");
    }
    sources = List.copyOf(sources);
    columns = List.copyOf(columns);
    if (sources.isEmpty() || columns.isEmpty()
        || sources.stream().map(Source::alias).distinct().count() != sources.size()
        || columns.stream().map(Column::key).distinct().count() != columns.size()) {
      throw new IllegalArgumentException("查询模板需要唯一的来源与结果列");
    }
    select = Objects.requireNonNull(select).strip();
    if (select.indexOf(';') >= 0 || !(select.startsWith("SELECT ") || select.startsWith("WITH "))) {
      throw new IllegalArgumentException("查询模板正文必须是单条只读查询");
    }
    String unquoted = QUOTED_TOKEN.matcher(select).replaceAll("");
    if (unquoted.indexOf('\'') >= 0 || unquoted.indexOf('"') >= 0) {
      throw new IllegalArgumentException("查询模板正文包含不完整的字符串或标识符");
    }
    String statement = QUOTED_TOKEN.matcher(select).replaceAll(token -> token.group().startsWith("'")
        ? "''" : Matcher.quoteReplacement(token.group()));
    if (select.contains("\\") || statement.contains("$") || statement.contains("--") || statement.contains("/*")
        || statement.contains("*/") || PHYSICAL_SCHEMA.matcher(statement).find()) {
      throw new IllegalArgumentException("查询模板只允许引用已声明的逻辑来源，禁止物理 schema、SQL 注释和转义语法");
    }
    for (Source source : sources) {
      Pattern shadows = Pattern.compile("(?i)(?:\\b|\")" + source.alias() + "(?:\\b|\")"
          + "\\s*(?:\\([^()]*\\)\\s*)?AS\\s+(?:NOT\\s+MATERIALIZED\\s+|MATERIALIZED\\s+)?\\(");
      if (shadows.matcher(statement).find()) {
        throw new IllegalArgumentException("查询模板禁止重新声明逻辑来源：" + source.alias());
      }
    }
  }

  /** 只声明逻辑对象和公开属性。编译器负责展开冻结版本、成员资格和权限过滤。 */
  public record Source(String alias, String objectKey, List<String> properties) {
    public Source {
      if (alias == null || !alias.matches("[a-z][a-z0-9_]*") || objectKey == null || objectKey.isBlank()) {
        throw new IllegalArgumentException("查询模板来源需要逻辑对象和合法别名");
      }
      properties = List.copyOf(properties);
      if (properties.isEmpty() || properties.stream().distinct().count() != properties.size()) {
        throw new IllegalArgumentException("查询模板来源需要唯一的公开属性");
      }
    }
  }

  public record Column(String key, String label, OntologyProperty.Type type, String unit) {
    public Column {
      if (key == null || !key.matches("[a-z][A-Za-z0-9_]*") || label == null || label.isBlank() || type == null) {
        throw new IllegalArgumentException("查询模板结果列需要合法的键、标题和类型");
      }
    }
  }
}
