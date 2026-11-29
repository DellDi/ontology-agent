package com.dip3.ontologyagent.action.internal.adapter.out.postgres;

import com.dip3.ontologyagent.action.api.ActionRuntime.Action;
import com.dip3.ontologyagent.action.api.ActionRuntime.Outcome;
import com.dip3.ontologyagent.action.api.ActionRuntime.Proposal;
import com.dip3.ontologyagent.action.internal.application.ActionStore;
import com.dip3.ontologyagent.support.BackendException;
import com.dip3.ontologyagent.support.JsonCodec;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class PostgresActionStore implements ActionStore {
    private final JdbcTemplate jdbc;
    private final JsonCodec json;

    public PostgresActionStore(JdbcTemplate jdbc, JsonCodec json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Action create(Proposal proposal, String session, String owner, Map<String, Object> prepared) {
        boolean invocation = proposal.invocationTool() != null;
        // The session is the contention point for user-submitted proposals, which have no invocation row.
        var locked = invocation ? jdbc.queryForList("""
            select id from platform.agent_invocations
            where id=? and session_id=? and owner_user_id=? and kind='subtool' and status='completed' and tool_name=?
            for update
            """, String.class, proposal.key(), session, owner, proposal.invocationTool()) : jdbc.queryForList("""
            select id from platform.analysis_sessions where id=? and owner_user_id=? for update
            """, String.class, session, owner);
        if (locked.isEmpty()) throw new BackendException("ACTION_PROPOSAL_NOT_FOUND", "没有可应用的提案，或无权访问。");

        // User-submitted keys identify one request, including its terminal result. A block proposal can be re-prepared.
        var existing = latest(proposal, session, owner).filter(action -> !invocation || action.reusable());
        if (existing.isPresent()) return existing.get();

        String id = UUID.randomUUID().toString();
        jdbc.update("""
            insert into platform.easyv_block_actions(id, session_id, invocation_id, proposal_key, action_type,
                owner_user_id, status, prepared, created_at, updated_at)
            values (?,?,?,?,?,?,'prepared',?::jsonb,statement_timestamp(),statement_timestamp())
            """, id, session, invocation ? proposal.key() : null, invocation ? null : proposal.key(), proposal.type(),
            owner, json.write(prepared));
        return require(proposal.type(), id, session, owner);
    }

    @Override
    public Optional<Action> latest(Proposal proposal, String session, String owner) {
        return jdbc.query("""
            select * from platform.easyv_block_actions
            where session_id=? and owner_user_id=? and action_type=? and coalesce(invocation_id, proposal_key)=?
            order by created_at desc, id desc limit 1
            """, this::row, session, owner, proposal.type(), proposal.key()).stream().findFirst();
    }

    @Override
    public Optional<Action> latestMatching(String type, String session, String owner, Map<String, Object> preparedIdentity) {
        return jdbc.query("""
            select * from platform.easyv_block_actions
            where session_id=? and owner_user_id=? and action_type=? and prepared @> ?::jsonb
            order by created_at desc, id desc limit 1
            """, this::row, session, owner, type, json.write(preparedIdentity)).stream().findFirst();
    }

    @Override
    public Action require(String type, String id, String session, String owner) {
        return jdbc.query("""
            select * from platform.easyv_block_actions where id=? and session_id=? and owner_user_id=? and action_type=?
            """, this::row, id, session, owner, type).stream().findFirst()
            .orElseThrow(() -> new BackendException("ACTION_NOT_FOUND", "动作记录不存在或无权访问。"));
    }

    @Override
    public Optional<Claim> claim(String id) {
        return jdbc.query("""
            with candidate as (
                select id, status from platform.easyv_block_actions
                where id=? and (status in ('prepared','unknown','context_pending')
                    or (status='applying' and updated_at < now()-interval '60 seconds'))
                for update
            )
            update platform.easyv_block_actions a set status='applying', confirmed_at=coalesce(a.confirmed_at,now()),
                updated_at=now(), error_message=null, history=a.history || jsonb_build_object('status','applying','at',now())
            from candidate where a.id=candidate.id
            returning a.updated_at, candidate.status <> 'prepared' as recovery
            """, (rs, n) -> new Claim(rs.getTimestamp("updated_at").toInstant(), rs.getBoolean("recovery")), id).stream().findFirst();
    }

    @Override
    public void finish(String id, Instant claimedAt, Outcome outcome) {
        if (jdbc.update("""
            update platform.easyv_block_actions set status=?, result=?::jsonb, error_message=?, updated_at=now(),
                history=history || jsonb_build_object('status',?::text,'at',now(),'error',?::text)
            where id=? and status='applying' and updated_at=?
            """, outcome.status(), json.write(outcome.result()), outcome.error(), outcome.status(), outcome.error(), id,
            Timestamp.from(claimedAt)) != 1) {
            throw new BackendException("ACTION_STATE_CONFLICT", "动作状态已变化，请核查当前结果。");
        }
    }

    private Action row(ResultSet rs, int n) throws SQLException {
        String invocation = rs.getString("invocation_id");
        return new Action(rs.getString("id"), rs.getString("session_id"),
            invocation == null ? rs.getString("proposal_key") : invocation, rs.getString("owner_user_id"),
            rs.getString("status"), json.map(rs.getString("prepared")), json.map(rs.getString("result")),
            rs.getString("error_message"), rs.getTimestamp("updated_at").toInstant());
    }
}
