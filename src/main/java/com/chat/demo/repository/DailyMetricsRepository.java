package com.chat.demo.repository;

import static com.chat.demo.repository.PlatformStatsRepository.doubleOrNull;
import static com.chat.demo.repository.PlatformStatsRepository.longOrNull;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.chat.demo.dto.platform.StatsPeriod;

import lombok.RequiredArgsConstructor;

/**
 * Agregaciones por día, organización y área con las que DailyMetricsCalculator arma las métricas
 * diarias (conversation_metrics). Conversaciones y mensajes se leen de las tablas activas más el
 * archivo: una conversación vieja que se sigue usando se archiva con mensajes de días que quizá
 * todavía no tienen métricas, y así esos días se cuentan igual. Postgres aplica el WHERE dentro
 * de cada rama del UNION ALL (usa los índices por created_at). Lo guardado se lee con
 * ConversationMetricRepository.
 */
@Repository
@RequiredArgsConstructor
public class DailyMetricsRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public record ConversationsByDay(LocalDate date, Long organizationId, Long areaId, long conversations,
                                     Double avgSeconds) {
    }

    public record MessagesByDay(LocalDate date, Long organizationId, Long areaId, long messages,
                                long userMessages, long activeUsers) {
    }

    public record QueriesByDay(LocalDate date, Long organizationId, Long areaId, long queries, long answered,
                               long noContext, long blocked, long moderated, long errors, long promptTokens,
                               long completionTokens, Double avgResponseMs) {
    }

    /** Conversaciones creadas por día (área actual del dueño, o la guardada al archivar). */
    public List<ConversationsByDay> countConversations(StatsPeriod period, Long organizationId, Long areaId) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        SqlWhere where = new SqlWhere(p).period("x.created_at", period)
                .eq("x.organization_id", "organizationId", organizationId)
                .eq("x.area_id", "areaId", areaId);
        return jdbc.query("""
                SELECT CAST(x.created_at AS date) AS day, x.organization_id, x.area_id,
                       count(*) AS conversations,
                       avg(extract(epoch FROM (x.updated_at - x.created_at))) AS avg_seconds
                FROM (
                    SELECT c.created_at, c.updated_at, u.organization_id, u.area_id
                    FROM conversations c LEFT JOIN users u ON u.id = c.user_id
                    UNION ALL
                    SELECT ca.created_at, ca.updated_at, ca.organization_id, ca.area_id
                    FROM conversations_archive ca
                ) x
                """ + where.sql() + " GROUP BY 1, 2, 3", p,
                (rs, i) -> new ConversationsByDay(rs.getDate("day").toLocalDate(), longOrNull(rs, "organization_id"),
                        longOrNull(rs, "area_id"), rs.getLong("conversations"), doubleOrNull(rs, "avg_seconds")));
    }

    /** Mensajes por día, preguntas de usuarios y usuarios distintos que preguntaron. */
    public List<MessagesByDay> countMessages(StatsPeriod period, Long organizationId, Long areaId) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        SqlWhere where = new SqlWhere(p).period("x.created_at", period)
                .eq("x.organization_id", "organizationId", organizationId)
                .eq("x.area_id", "areaId", areaId);
        return jdbc.query("""
                SELECT CAST(x.created_at AS date) AS day, x.organization_id, x.area_id,
                       count(*) AS messages,
                       count(*) FILTER (WHERE lower(x.sender) = 'user') AS user_messages,
                       count(DISTINCT x.user_id) AS active_users
                FROM (
                    SELECT m.created_at, m.user_id, st.name AS sender, u.organization_id, u.area_id
                    FROM messages m
                    JOIN conversations c ON c.id = m.conversation_id
                    LEFT JOIN users u ON u.id = c.user_id
                    LEFT JOIN sender_types st ON st.id = m.sender_type_id
                    UNION ALL
                    SELECT ma.created_at, ma.user_id, ma.sender_type, ca.organization_id, ca.area_id
                    FROM messages_archive ma
                    JOIN conversations_archive ca ON ca.id = ma.conversation_id
                ) x
                """ + where.sql() + " GROUP BY 1, 2, 3", p,
                (rs, i) -> new MessagesByDay(rs.getDate("day").toLocalDate(), longOrNull(rs, "organization_id"),
                        longOrNull(rs, "area_id"), rs.getLong("messages"), rs.getLong("user_messages"),
                        rs.getLong("active_users")));
    }

    /** Consultas por día y resultado, con tokens (área que tenía el usuario al preguntar). */
    public List<QueriesByDay> countQueries(StatsPeriod period, Long organizationId, Long areaId) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        SqlWhere where = new SqlWhere(p).period("q.created_at", period)
                .raw("q.outcome IS NOT NULL")
                .eq("q.organization_id", "organizationId", organizationId)
                .eq("q.area_id", "areaId", areaId);
        return jdbc.query("""
                SELECT CAST(q.created_at AS date) AS day, q.organization_id, q.area_id,
                       count(*) AS queries,
                       count(*) FILTER (WHERE q.outcome = 'ANSWERED') AS answered,
                       count(*) FILTER (WHERE q.outcome = 'NO_CONTEXT') AS no_context,
                       count(*) FILTER (WHERE q.outcome = 'BLOCKED') AS blocked,
                       count(*) FILTER (WHERE q.outcome = 'MODERATED') AS moderated,
                       count(*) FILTER (WHERE q.outcome = 'ERROR') AS errors,
                       coalesce(sum(q.prompt_tokens), 0) AS prompt_tokens,
                       coalesce(sum(q.completion_tokens), 0) AS completion_tokens,
                       avg(q.response_time_ms) AS avg_response_ms
                FROM query_logs q
                """ + where.sql() + " GROUP BY 1, 2, 3", p,
                (rs, i) -> new QueriesByDay(rs.getDate("day").toLocalDate(), longOrNull(rs, "organization_id"),
                        longOrNull(rs, "area_id"), rs.getLong("queries"), rs.getLong("answered"),
                        rs.getLong("no_context"), rs.getLong("blocked"), rs.getLong("moderated"),
                        rs.getLong("errors"), rs.getLong("prompt_tokens"), rs.getLong("completion_tokens"),
                        doubleOrNull(rs, "avg_response_ms")));
    }

    /** Primer día con actividad en las tablas activas o en query_logs; null si no hay nada. */
    public LocalDate findFirstActivityDate() {
        Date first = jdbc.getJdbcTemplate().queryForObject("""
                SELECT CAST(min(d) AS date) FROM (
                    SELECT min(created_at) AS d FROM conversations
                    UNION ALL SELECT min(created_at) FROM messages
                    UNION ALL SELECT min(created_at) FROM query_logs WHERE outcome IS NOT NULL
                ) t
                """, Date.class);
        return first != null ? first.toLocalDate() : null;
    }
}
