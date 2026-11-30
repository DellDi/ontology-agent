package com.dip3.ontologyagent.easyv.internal.adapter.out.writeback;

import com.dip3.ontologyagent.easyv.internal.application.EasyVApplicationRenamePort;
import com.dip3.ontologyagent.support.BackendException;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

final class EasyVApplicationRenameDatabaseAdapter implements EasyVApplicationRenamePort {
  private static final Logger log = LoggerFactory.getLogger(EasyVApplicationRenameDatabaseAdapter.class);
  private final JdbcTemplate jdbc;
  private final TransactionTemplate transaction;
  private final String apps;

  EasyVApplicationRenameDatabaseAdapter(JdbcTemplate jdbc, String schema) {
    if (!schema.matches("[A-Za-z_][A-Za-z0-9_]*")) throw new IllegalArgumentException("Invalid EasyV schema");
    this.jdbc = jdbc;
    this.transaction = jdbc == null ? null : new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource()));
    this.apps = "\"" + schema + "\".ai_screen_app";
  }

  @Override
  public Preview prepare(Target target, String name) {
    requireConfigured();
    try {
      var live = read(target, false);
      if (live.version() == null) {
        throw new BackendException("EASYV_ACTION_PREPARE_UNAVAILABLE", "源应用缺少更新时间，无法准备改名。");
      }
      if (!Boolean.TRUE.equals(jdbc.queryForObject("""
          select has_column_privilege(?, 'app_name', 'UPDATE') and has_column_privilege(?, 'update_time', 'UPDATE')
          """, Boolean.class, apps, apps))) {
        throw new BackendException("EASYV_ACTION_NOT_CONFIGURED", "当前写回连接未获应用名称更新权限。");
      }
      if (name.equals(live.name())) throw new BackendException("ACTION_NAME_UNCHANGED", "新名称与当前名称相同。");
      return new Preview(live.name(), name, live.version().toString());
    } catch (DataAccessException error) {
      log.warn("easyv_application_rename_prepare_failed appId={}", target.appId(), error);
      throw new BackendException("EASYV_ACTION_PREPARE_UNAVAILABLE", "读取当前应用名称失败，未创建确认记录。", error);
    }
  }

  @Override
  public String apply(Target target, Preview preview, boolean recovery) {
    requireConfigured();
    LocalDateTime expectedVersion = expectedVersion(preview.sourceVersion());
    try {
      return transaction.execute(status -> {
        jdbc.execute("SET LOCAL lock_timeout='3s'");
        jdbc.execute("SET LOCAL statement_timeout='15s'");
        var live = read(target, true);
        if (live.version() == null) throw conflict();
        // On recovery, an already visible target name needs no additional write.
        if (recovery && preview.afterName().equals(live.name())) return live.name();
        if (!Objects.equals(live.name(), preview.beforeName()) || !expectedVersion.equals(live.version())) {
          throw conflict();
        }
        int changed = jdbc.update("UPDATE " + apps + " " + """
             SET app_name=?, update_time=clock_timestamp() AT TIME ZONE 'Asia/Shanghai'
             WHERE app_id=? AND user_id=? AND space_id=? AND team_id=? AND scope_type IN ('USER','TEAM') AND is_delete='0'
               AND app_name IS NOT DISTINCT FROM ? AND update_time=?
            """, preview.afterName(), target.appId(), Long.parseLong(target.userId()), Long.parseLong(target.spaceId()),
            Long.parseLong(target.teamId()), preview.beforeName(), live.version());
        if (changed != 1) throw conflict();
        String observed = read(target, false).name();
        if (!preview.afterName().equals(observed)) {
          throw new BackendException("EASYV_ACTION_RESULT_UNKNOWN", "应用名称读回与确认不一致，请核查。");
        }
        return observed;
      });
    } catch (DataAccessException | TransactionException error) {
      log.warn("easyv_application_rename_outcome_unknown appId={}", target.appId(), error);
      throw new BackendException("EASYV_ACTION_RESULT_UNKNOWN", "保存结果待核查，请核查同一次确认。", error);
    }
  }

  private record Live(String name, LocalDateTime version) {}

  private Live read(Target target, boolean lock) {
    return jdbc.query("select app_name, update_time from " + apps + " " + """
        WHERE app_id=? AND user_id=? AND space_id=? AND team_id=? AND scope_type IN ('USER','TEAM') AND is_delete='0'
        """ + (lock ? " FOR UPDATE" : ""),
        (rs, n) -> new Live(rs.getString("app_name"), rs.getObject("update_time", LocalDateTime.class)),
        target.appId(), Long.parseLong(target.userId()), Long.parseLong(target.spaceId()), Long.parseLong(target.teamId()))
        .stream().findFirst().orElseThrow(() -> new BackendException("EASYV_ACTION_FORBIDDEN", "应用已删除或当前身份无法编辑。"));
  }

  private void requireConfigured() {
    if (jdbc == null) throw new BackendException("EASYV_ACTION_NOT_CONFIGURED", "尚未配置业务源写回连接。");
  }

  private static LocalDateTime expectedVersion(String value) {
    if (value != null) {
      try {
        return LocalDateTime.parse(value);
      } catch (DateTimeParseException error) {
        throw new BackendException("EASYV_ACTION_REJECTED", "改名预览的源更新时间无效，请重新准备。", error);
      }
    }
    throw new BackendException("EASYV_ACTION_REJECTED", "改名预览缺少源更新时间，请重新准备。");
  }

  private static BackendException conflict() {
    return new BackendException("EASYV_ACTION_REJECTED", "应用已被编辑，请重新准备名称变更。");
  }
}
