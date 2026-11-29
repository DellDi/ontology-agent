package com.dip3.ontologyagent.semantic.internal.adapter.out.postgres;

import com.dip3.ontologyagent.semantic.api.QueryIntent;
import com.dip3.ontologyagent.semantic.api.SemanticQueryPort;
import com.dip3.ontologyagent.semantic.api.SqlTemplate;
import com.dip3.ontologyagent.semantic.api.SqlTemplateQueryPort;
import com.dip3.ontologyagent.support.BackendException;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.annotation.PreDestroy;
import java.sql.Timestamp;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
final class PostgresSqlTemplateAdapter implements SqlTemplateQueryPort {
  private static final int ROW_LIMIT = 50;
  private static final int TIMEOUT_SECONDS = 10;
  private static final int MAX_CONNECTIONS = 4;
  private final PostgresObjectQueryAdapter compiler;
  private final DataSource dataSource;
  private final NamedParameterJdbcTemplate jdbc;
  private final TransactionTemplate transaction;

  @Autowired
  PostgresSqlTemplateAdapter(PostgresObjectQueryAdapter compiler, DataSourceProperties platform,
      @Value("${dip3.semantic.template-reader.username:}") String username,
      @Value("${dip3.semantic.template-reader.password:}") String password) {
    this(compiler, reader(platform, username, password));
  }

  PostgresSqlTemplateAdapter(PostgresObjectQueryAdapter compiler, DataSource dataSource) {
    this.compiler = compiler;
    this.dataSource = dataSource;
    if (dataSource == null) {
      jdbc = null;
      transaction = null;
      return;
    }
    jdbc = new NamedParameterJdbcTemplate(new JdbcTemplate(dataSource));
    var manager = new DataSourceTransactionManager(dataSource);
    manager.setEnforceReadOnly(true);
    transaction = new TransactionTemplate(manager);
    transaction.setReadOnly(true);
    transaction.setTimeout(TIMEOUT_SECONDS);
  }

  private static DataSource reader(DataSourceProperties platform, String username, String password) {
    if (username.isBlank() && password.isBlank()) return null;
    if (username.isBlank() || password.isBlank() || username.equals(platform.determineUsername())) {
      throw new IllegalArgumentException("查询模板需要单独配置专用只读账号");
    }
    var source = new HikariDataSource();
    source.setPoolName("sql-template-reader");
    source.setJdbcUrl(platform.determineUrl());
    source.setUsername(username);
    source.setPassword(password);
    source.setReadOnly(true);
    source.setMaximumPoolSize(MAX_CONNECTIONS);
    source.setMinimumIdle(0);
    source.setConnectionTimeout(5_000);
    source.addDataSourceProperty("connectTimeout", "5");
    return source;
  }

  @PreDestroy
  void close() {
    if (dataSource instanceof HikariDataSource pool) pool.close();
  }

  @Override
  public boolean available() {
    return transaction != null;
  }

  @Override
  public Result execute(SqlTemplate template, SemanticQueryPort.AccessContext access,
                        Map<String, List<QueryIntent.Filter>> sourceFilters) {
    if (!available()) throw new BackendException("SQL_TEMPLATE_UNAVAILABLE", "查询模板的专用只读连接未配置。");
    var compiled = compiler.prepare(template, access, sourceFilters);
    try {
      return transaction.execute(status -> {
        jdbc.getJdbcOperations().execute("SET LOCAL search_path = pg_catalog");
        jdbc.getJdbcOperations().execute("SET LOCAL statement_timeout = " + TIMEOUT_SECONDS * 1000);
        Boolean limited = jdbc.getJdbcOperations().queryForObject("""
            SELECT NOT (rolsuper OR rolcreatedb OR rolcreaterole OR rolreplication OR rolbypassrls)
            FROM pg_roles WHERE rolname = current_user
            """, Boolean.class);
        if (!Boolean.TRUE.equals(limited)) {
          throw new BackendException("SQL_TEMPLATE_READER_INVALID", "模板查询账号权限过高。");
        }
        List<Map<String, Object>> rows = jdbc.query(compiled.sql() + " LIMIT " + (ROW_LIMIT + 1),
            compiled.parameters(), (rs, index) -> {
              Map<String, Object> row = new LinkedHashMap<>();
              for (var column : template.columns()) {
                Object value = rs.getObject(column.key());
                if (value instanceof Timestamp timestamp) value = timestamp.toInstant().toString();
                if (!matches(column, value)) {
                  throw new BackendException("SQL_TEMPLATE_RESULT_INVALID", "查询结果字段类型与定义不符：" + column.key());
                }
                row.put(column.key(), value);
              }
              return Collections.unmodifiableMap(row);
            });
        if (rows.size() > ROW_LIMIT) {
          throw new BackendException("SQL_TEMPLATE_RESULT_LIMIT", "查询结果超过完整展示上限，请缩小所选大屏范围。");
        }
        return new Result(rows, compiled.products());
      });
    } catch (DataAccessException error) {
      throw new BackendException("SQL_TEMPLATE_EXECUTION_FAILED", "已审核查询执行失败：" + template.id(), error);
    }
  }

  private static boolean matches(SqlTemplate.Column column, Object value) {
    if (value == null) return true;
    return switch (column.type()) {
      case STRING, TIME -> value instanceof String;
      case NUMBER -> value instanceof Number number && Double.isFinite(number.doubleValue());
      case BOOLEAN -> value instanceof Boolean;
    };
  }
}
