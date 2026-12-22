package com.chat.demo.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.chat.demo.dto.platform.StatsFilter;

import lombok.RequiredArgsConstructor;

/**
 * Consultas de agregación de las estadísticas del panel de Sistemas (PlatformStatsService). Van en
 * SQL con NamedParameterJdbcTemplate y no en un JpaRepository porque todos los filtros son
 * opcionales y usan funciones de Postgres (count FILTER, LATERAL, pg_total_relation_size...).
 * Cada método devuelve filas crudas; completar días, unir resultados y armar los DTOs lo hace el
 * servicio. Conversaciones y mensajes se agrupan por el área actual del dueño de la conversación;
 * consultas y tokens por el área guardada en query_logs.
 */
@Repository
@RequiredArgsConstructor
public class PlatformStatsRepository {

    private final NamedParameterJdbcTemplate jdbc;

    // ===================== Filas =====================

    /** Un total y una parte de él (p. ej. conversaciones y cuántas siguen abiertas). */
    public record Totals(long total, long subset) {
    }

    public record DayCount(LocalDate date, long count) {
    }

    public record DayMessages(LocalDate date, long messages, long userMessages, long activeUsers) {
    }

    public record ConversationAverages(Double avgMinutes, Double avgMessages) {
    }

    public record ProviderUsage(String provider, String model, long queries, long queriesWithUsage,
                                long promptTokens, long completionTokens, Double avgResponseMs) {
    }

    public record DailyProviderUsage(LocalDate date, String provider, long queries, long promptTokens,
                                     long completionTokens) {
    }

    public record QuestionGroup(String question, long times, long users, String outcomes,
                                LocalDateTime lastAskedAt) {
    }

    public record TableSize(String name, long liveRows, Long deadRows, long totalBytes, long tableBytes,
                            long indexBytes, String totalSize) {
    }

    public record DatabaseSize(String name, long bytes, String size) {
    }

    /** Usuarios de una organización y área (areaId null = sin área). */
    public record AreaUsers(Long organizationId, Long areaId, long users, long enabled) {
    }

    public record AreaConversations(Long organizationId, Long areaId, long conversations, Double avgMinutes) {
    }

    public record AreaMessages(Long organizationId, Long areaId, long messages, long userMessages,
                               long activeUsers) {
    }

    /** Consultas de query_logs agrupadas por área (userId null) o por usuario (areaId null). */
    public record QueryAggregate(Long organizationId, Long areaId, Long userId, long queries, long unanswered,
                                 long promptTokens, long completionTokens, Double avgResponseMs,
                                 LocalDateTime lastAt) {
    }

    public record UserRow(long id, String userName, String lastName, String email, Boolean enabled,
                          Long organizationId, String organizationName, Long areaId, String areaName) {
    }

    /** Cantidad de algo por usuario y su último momento (conversaciones, preguntas). */
    public record UserActivity(long userId, long count, LocalDateTime lastAt) {
    }

    // ===================== Resumen (sin período) =====================

    /** Conversaciones activas y cuántas siguen abiertas. */
    public Totals conversationTotals(StatsFilter scope) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        SqlWhere where = new SqlWhere(p).scope(scope, "u.organization_id", "u.area_id", "c.user_id");
        return jdbc.queryForObject("""
                SELECT count(*) AS total, count(*) FILTER (WHERE c.status) AS subset
                FROM conversations c LEFT JOIN users u ON u.id = c.user_id
                """ + where.sql(), p, PlatformStatsRepository::totals);
    }

    /** Mensajes activos y cuántos son preguntas de usuarios. */
    public Totals messageTotals(StatsFilter scope) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        SqlWhere where = new SqlWhere(p).scope(scope, "u.organization_id", "u.area_id", "c.user_id");
        return jdbc.queryForObject("""
                SELECT count(*) AS total, count(*) FILTER (WHERE lower(st.name) = 'user') AS subset
                FROM messages m
                JOIN conversations c ON c.id = m.conversation_id
                LEFT JOIN users u ON u.id = c.user_id
                LEFT JOIN sender_types st ON st.id = m.sender_type_id
                """ + where.sql(), p, PlatformStatsRepository::totals);
    }

    /** Conversaciones archivadas (total) y sus mensajes (subset). */
    public Totals archiveTotals(StatsFilter scope) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        SqlWhere where = new SqlWhere(p).scope(scope, "ca.organization_id", "ca.area_id", "ca.user_id");
        return jdbc.queryForObject("""
                SELECT count(DISTINCT ca.id) AS total, count(ma.id) AS subset
                FROM conversations_archive ca
                LEFT JOIN messages_archive ma ON ma.conversation_id = ca.id
                """ + where.sql(), p, PlatformStatsRepository::totals);
    }

    /** Usuarios y cuántos están habilitados. */
    public Totals userTotals(StatsFilter scope) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        SqlWhere where = new SqlWhere(p).scope(scope, "u.organization_id", "u.area_id", "u.id");
        return jdbc.queryForObject("""
                SELECT count(*) AS total, count(*) FILTER (WHERE u.enabled) AS subset
                FROM users u
                """ + where.sql(), p, PlatformStatsRepository::totals);
    }

    /** Usuarios distintos con alguna conversación usada desde since. */
    public long countActiveUsers(StatsFilter scope, LocalDateTime since) {
        MapSqlParameterSource p = new MapSqlParameterSource().addValue("activeSince", since);
        SqlWhere where = new SqlWhere(p).scope(scope, "u.organization_id", "u.area_id", "c.user_id")
                .raw("c.updated_at >= :activeSince");
        Long count = jdbc.queryForObject("""
                SELECT count(DISTINCT c.user_id)
                FROM conversations c LEFT JOIN users u ON u.id = c.user_id
                """ + where.sql(), p, Long.class);
        return count != null ? count : 0;
    }

    /** FAQs y cuántas están activas (las FAQs no son de un usuario). */
    public Totals faqTotals(Long organizationId, Long areaId) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        SqlWhere where = new SqlWhere(p).eq("f.organization_id", "organizationId", organizationId)
                .eq("f.area_id", "areaId", areaId);
        return jdbc.queryForObject("""
                SELECT count(*) AS total, count(*) FILTER (WHERE f.is_active) AS subset
                FROM faqs f
                """ + where.sql(), p, PlatformStatsRepository::totals);
    }

    /** Consultas registradas y cuántas no terminaron en ANSWERED. */
    public Totals queryTotals(StatsFilter scope) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        SqlWhere where = new SqlWhere(p).scope(scope, "q.organization_id", "q.area_id", "q.user_id")
                .raw("q.outcome IS NOT NULL");
        return jdbc.queryForObject("""
                SELECT count(*) AS total, count(*) FILTER (WHERE q.outcome <> 'ANSWERED') AS subset
                FROM query_logs q
                """ + where.sql(), p, PlatformStatsRepository::totals);
    }

    // ===================== Conversaciones por día =====================

    /** Conversaciones creadas por día (solo los días con alguna). */
    public List<DayCount> countConversationsPerDay(StatsFilter filter) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        SqlWhere where = new SqlWhere(p).period("c.created_at", filter.period())
                .scope(filter, "u.organization_id", "u.area_id", "c.user_id");
        return jdbc.query("""
                SELECT CAST(c.created_at AS date) AS day, count(*) AS total
                FROM conversations c LEFT JOIN users u ON u.id = c.user_id
                """ + where.sql() + " GROUP BY 1", p,
                (rs, i) -> new DayCount(rs.getDate("day").toLocalDate(), rs.getLong("total")));
    }

    /** Mensajes por día, preguntas de usuarios y usuarios distintos que preguntaron. */
    public List<DayMessages> countMessagesPerDay(StatsFilter filter) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        SqlWhere where = new SqlWhere(p).period("m.created_at", filter.period())
                .scope(filter, "u.organization_id", "u.area_id", "c.user_id");
        return jdbc.query("""
                SELECT CAST(m.created_at AS date) AS day, count(*) AS messages,
                       count(*) FILTER (WHERE lower(st.name) = 'user') AS user_messages,
                       count(DISTINCT m.user_id) AS active_users
                FROM messages m
                JOIN conversations c ON c.id = m.conversation_id
                LEFT JOIN users u ON u.id = c.user_id
                LEFT JOIN sender_types st ON st.id = m.sender_type_id
                """ + where.sql() + " GROUP BY 1", p,
                (rs, i) -> new DayMessages(rs.getDate("day").toLocalDate(), rs.getLong("messages"),
                        rs.getLong("user_messages"), rs.getLong("active_users")));
    }

    /** Duración (updated_at - created_at) y mensajes promedio de las conversaciones creadas en el período. */
    public ConversationAverages conversationAverages(StatsFilter filter) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        SqlWhere where = new SqlWhere(p).period("c.created_at", filter.period())
                .scope(filter, "u.organization_id", "u.area_id", "c.user_id");
        return jdbc.queryForObject("""
                SELECT avg(extract(epoch FROM (c.updated_at - c.created_at))) / 60.0 AS avg_minutes,
                       avg(mc.messages) AS avg_messages
                FROM conversations c
                LEFT JOIN users u ON u.id = c.user_id
                LEFT JOIN LATERAL (SELECT count(*) AS messages FROM messages m WHERE m.conversation_id = c.id) mc
                       ON true
                """ + where.sql(), p,
                (rs, i) -> new ConversationAverages(doubleOrNull(rs, "avg_minutes"), doubleOrNull(rs, "avg_messages")));
    }

    // ===================== Tokens =====================

    /** Consultas y tokens por proveedor y modelo, los que más tokens usaron primero. */
    public List<ProviderUsage> sumTokensByProvider(StatsFilter filter) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        SqlWhere where = tokenWhere(p, filter);
        return jdbc.query("""
                SELECT q.provider, q.model, count(*) AS queries,
                       count(*) FILTER (WHERE q.prompt_tokens IS NOT NULL OR q.completion_tokens IS NOT NULL)
                           AS queries_with_usage,
                       coalesce(sum(q.prompt_tokens), 0) AS prompt_tokens,
                       coalesce(sum(q.completion_tokens), 0) AS completion_tokens,
                       avg(q.response_time_ms) AS avg_response_ms
                FROM query_logs q
                """ + where.sql() + """
                 GROUP BY q.provider, q.model
                 ORDER BY coalesce(sum(q.prompt_tokens), 0) + coalesce(sum(q.completion_tokens), 0) DESC,
                          count(*) DESC
                """, p, (rs, i) -> new ProviderUsage(rs.getString("provider"), rs.getString("model"),
                rs.getLong("queries"), rs.getLong("queries_with_usage"), rs.getLong("prompt_tokens"),
                rs.getLong("completion_tokens"), doubleOrNull(rs, "avg_response_ms")));
    }

    /** Tokens por día y proveedor. */
    public List<DailyProviderUsage> sumTokensByDay(StatsFilter filter) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        SqlWhere where = tokenWhere(p, filter);
        return jdbc.query("""
                SELECT CAST(q.created_at AS date) AS day, q.provider, count(*) AS queries,
                       coalesce(sum(q.prompt_tokens), 0) AS prompt_tokens,
                       coalesce(sum(q.completion_tokens), 0) AS completion_tokens
                FROM query_logs q
                """ + where.sql() + " GROUP BY 1, 2 ORDER BY 1, 2", p,
                (rs, i) -> new DailyProviderUsage(rs.getDate("day").toLocalDate(), rs.getString("provider"),
                        rs.getLong("queries"), rs.getLong("prompt_tokens"), rs.getLong("completion_tokens")));
    }

    // Solo las consultas que llegaron a un proveedor (las bloqueadas no tienen).
    private static SqlWhere tokenWhere(MapSqlParameterSource p, StatsFilter filter) {
        return new SqlWhere(p).period("q.created_at", filter.period())
                .scope(filter, "q.organization_id", "q.area_id", "q.user_id")
                .raw("q.provider IS NOT NULL");
    }

    /** Primera consulta registrada por el chat (desde cuándo hay datos de tokens); null si no hay. */
    public LocalDateTime findQueryTrackingStart() {
        Timestamp since = jdbc.getJdbcTemplate().queryForObject(
                "SELECT min(created_at) FROM query_logs WHERE outcome IS NOT NULL", Timestamp.class);
        return since != null ? since.toLocalDateTime() : null;
    }

    // ===================== Preguntas sin respuesta =====================

    /** Cantidad de consultas por resultado (solo los resultados que aparecen). */
    public Map<String, Long> countQueriesByOutcome(StatsFilter filter) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        SqlWhere where = queryWhere(p, filter);
        Map<String, Long> counts = new LinkedHashMap<>();
        jdbc.query("SELECT q.outcome, count(*) AS total FROM query_logs q" + where.sql() + " GROUP BY 1", p,
                rs -> {
                    counts.put(rs.getString("outcome"), rs.getLong("total"));
                });
        return counts;
    }

    /**
     * Preguntas no respondidas agrupadas por texto normalizado (minúsculas, sin espacios
     * extremos), las más repetidas primero. outcome null = todas las que no son ANSWERED.
     */
    public List<QuestionGroup> findUnansweredQuestions(StatsFilter filter, String outcome, int limit) {
        MapSqlParameterSource p = new MapSqlParameterSource().addValue("limit", limit);
        SqlWhere where = queryWhere(p, filter);
        if (outcome != null) {
            where.eq("q.outcome", "outcome", outcome);
        } else {
            where.raw("q.outcome <> 'ANSWERED'");
        }
        return jdbc.query("""
                SELECT min(btrim(q.question)) AS question, count(*) AS times, count(DISTINCT q.user_id) AS users,
                       string_agg(DISTINCT q.outcome, ',') AS outcomes, max(q.created_at) AS last_asked_at
                FROM query_logs q
                """ + where.sql() + """
                 GROUP BY lower(btrim(q.question))
                 ORDER BY count(*) DESC, max(q.created_at) DESC
                 LIMIT :limit
                """, p, (rs, i) -> new QuestionGroup(rs.getString("question"), rs.getLong("times"),
                rs.getLong("users"), rs.getString("outcomes"), dateTime(rs, "last_asked_at")));
    }

    private static SqlWhere queryWhere(MapSqlParameterSource p, StatsFilter filter) {
        return new SqlWhere(p).period("q.created_at", filter.period())
                .scope(filter, "q.organization_id", "q.area_id", "q.user_id")
                .raw("q.outcome IS NOT NULL");
    }

    // ===================== Base de datos =====================

    /** Tablas del esquema de la aplicación con su tamaño y filas estimadas (n_live_tup), las más grandes primero. */
    public List<TableSize> findTableSizes() {
        return jdbc.getJdbcTemplate().query("""
                SELECT c.relname AS name,
                       coalesce(s.n_live_tup, 0) AS live_rows,
                       s.n_dead_tup AS dead_rows,
                       pg_total_relation_size(c.oid) AS total_bytes,
                       pg_relation_size(c.oid) AS table_bytes,
                       pg_indexes_size(c.oid) AS index_bytes,
                       pg_size_pretty(pg_total_relation_size(c.oid)) AS total_size
                FROM pg_class c
                JOIN pg_namespace n ON n.oid = c.relnamespace
                LEFT JOIN pg_stat_user_tables s ON s.relid = c.oid
                WHERE c.relkind IN ('r', 'p') AND n.nspname = current_schema()
                ORDER BY pg_total_relation_size(c.oid) DESC, c.relname
                """, (rs, i) -> new TableSize(rs.getString("name"), rs.getLong("live_rows"),
                longOrNull(rs, "dead_rows"), rs.getLong("total_bytes"), rs.getLong("table_bytes"),
                rs.getLong("index_bytes"), rs.getString("total_size")));
    }

    /** count(*) exacto de una tabla. Llamar solo con nombres de findTableSizes(), nunca del request. */
    public long countRows(String table) {
        Long rows = jdbc.getJdbcTemplate().queryForObject(
                "SELECT count(*) FROM \"" + table.replace("\"", "\"\"") + "\"", Long.class);
        return rows != null ? rows : 0;
    }

    public DatabaseSize findDatabaseSize() {
        return jdbc.getJdbcTemplate().queryForObject("""
                SELECT current_database() AS name, pg_database_size(current_database()) AS bytes,
                       pg_size_pretty(pg_database_size(current_database())) AS size
                """, (rs, i) -> new DatabaseSize(rs.getString("name"), rs.getLong("bytes"), rs.getString("size")));
    }

    // ===================== Por área =====================

    /** Usuarios por organización y área (sin período: los actuales). */
    public List<AreaUsers> countUsersByArea(Long organizationId, Long areaId) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        SqlWhere where = new SqlWhere(p).eq("u.organization_id", "organizationId", organizationId)
                .eq("u.area_id", "areaId", areaId);
        return jdbc.query("""
                SELECT u.organization_id, u.area_id, count(*) AS users, count(*) FILTER (WHERE u.enabled) AS enabled
                FROM users u
                """ + where.sql() + " GROUP BY 1, 2", p,
                (rs, i) -> new AreaUsers(longOrNull(rs, "organization_id"), longOrNull(rs, "area_id"),
                        rs.getLong("users"), rs.getLong("enabled")));
    }

    /** Conversaciones creadas en el período y su duración promedio, por área (el filtro de usuario no aplica). */
    public List<AreaConversations> countConversationsByArea(StatsFilter filter) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        SqlWhere where = new SqlWhere(p).period("c.created_at", filter.period())
                .eq("u.organization_id", "organizationId", filter.organizationId())
                .eq("u.area_id", "areaId", filter.areaId());
        return jdbc.query("""
                SELECT u.organization_id, u.area_id, count(*) AS conversations,
                       avg(extract(epoch FROM (c.updated_at - c.created_at))) / 60.0 AS avg_minutes
                FROM conversations c LEFT JOIN users u ON u.id = c.user_id
                """ + where.sql() + " GROUP BY 1, 2", p,
                (rs, i) -> new AreaConversations(longOrNull(rs, "organization_id"), longOrNull(rs, "area_id"),
                        rs.getLong("conversations"), doubleOrNull(rs, "avg_minutes")));
    }

    /** Mensajes del período por área (el filtro de usuario no aplica). */
    public List<AreaMessages> countMessagesByArea(StatsFilter filter) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        SqlWhere where = new SqlWhere(p).period("m.created_at", filter.period())
                .eq("u.organization_id", "organizationId", filter.organizationId())
                .eq("u.area_id", "areaId", filter.areaId());
        return jdbc.query("""
                SELECT u.organization_id, u.area_id, count(*) AS messages,
                       count(*) FILTER (WHERE lower(st.name) = 'user') AS user_messages,
                       count(DISTINCT m.user_id) AS active_users
                FROM messages m
                JOIN conversations c ON c.id = m.conversation_id
                LEFT JOIN users u ON u.id = c.user_id
                LEFT JOIN sender_types st ON st.id = m.sender_type_id
                """ + where.sql() + " GROUP BY 1, 2", p,
                (rs, i) -> new AreaMessages(longOrNull(rs, "organization_id"), longOrNull(rs, "area_id"),
                        rs.getLong("messages"), rs.getLong("user_messages"), rs.getLong("active_users")));
    }

    /** Consultas del período por el área que tenía el usuario al preguntar. */
    public List<QueryAggregate> aggregateQueriesByArea(StatsFilter filter) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        SqlWhere where = new SqlWhere(p).period("q.created_at", filter.period())
                .eq("q.organization_id", "organizationId", filter.organizationId())
                .eq("q.area_id", "areaId", filter.areaId())
                .raw("q.outcome IS NOT NULL");
        return jdbc.query("""
                SELECT q.organization_id, q.area_id, NULL AS user_id, count(*) AS queries,
                       count(*) FILTER (WHERE q.outcome <> 'ANSWERED') AS unanswered,
                       coalesce(sum(q.prompt_tokens), 0) AS prompt_tokens,
                       coalesce(sum(q.completion_tokens), 0) AS completion_tokens,
                       avg(q.response_time_ms) AS avg_response_ms,
                       max(q.created_at) AS last_at
                FROM query_logs q
                """ + where.sql() + " GROUP BY 1, 2", p, PlatformStatsRepository::queryAggregate);
    }

    // ===================== Por usuario =====================

    /** Usuarios del filtro con su organización y área actuales. */
    public List<UserRow> findUsers(StatsFilter filter) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        SqlWhere where = new SqlWhere(p).scope(filter, "u.organization_id", "u.area_id", "u.id");
        return jdbc.query("""
                SELECT u.id, u.user_name, u.last_name, u.email, u.enabled, u.organization_id,
                       o.name AS organization_name, u.area_id, a.name AS area_name
                FROM users u
                LEFT JOIN organizations o ON o.id = u.organization_id
                LEFT JOIN areas a ON a.id = u.area_id
                """ + where.sql() + " ORDER BY u.organization_id, u.area_id, u.user_name", p, (rs, i) -> {
            Object enabled = rs.getObject("enabled");
            return new UserRow(rs.getLong("id"), rs.getString("user_name"), rs.getString("last_name"),
                    rs.getString("email"), enabled instanceof Boolean b ? b : null,
                    longOrNull(rs, "organization_id"), rs.getString("organization_name"),
                    longOrNull(rs, "area_id"), rs.getString("area_name"));
        });
    }

    /** Conversaciones creadas en el período por usuario y su último uso. */
    public List<UserActivity> countConversationsByUser(StatsFilter filter) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        SqlWhere where = new SqlWhere(p).period("c.created_at", filter.period())
                .scope(filter, "u.organization_id", "u.area_id", "c.user_id");
        return jdbc.query("""
                SELECT c.user_id, count(*) AS total, max(c.updated_at) AS last_at
                FROM conversations c JOIN users u ON u.id = c.user_id
                """ + where.sql() + " GROUP BY 1", p,
                (rs, i) -> new UserActivity(rs.getLong("user_id"), rs.getLong("total"), dateTime(rs, "last_at")));
    }

    /** Preguntas (mensajes de tipo user) del período por usuario. */
    public List<UserActivity> countQuestionsByUser(StatsFilter filter) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        SqlWhere where = new SqlWhere(p).period("m.created_at", filter.period())
                .scope(filter, "u.organization_id", "u.area_id", "m.user_id")
                .raw("lower(st.name) = 'user'");
        return jdbc.query("""
                SELECT m.user_id, count(*) AS total, max(m.created_at) AS last_at
                FROM messages m
                JOIN users u ON u.id = m.user_id
                JOIN sender_types st ON st.id = m.sender_type_id
                """ + where.sql() + " GROUP BY 1", p,
                (rs, i) -> new UserActivity(rs.getLong("user_id"), rs.getLong("total"), dateTime(rs, "last_at")));
    }

    /** Consultas del período por usuario (cualquiera sea el área que tenía al preguntar). */
    public List<QueryAggregate> aggregateQueriesByUser(StatsFilter filter) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        SqlWhere where = new SqlWhere(p).period("q.created_at", filter.period())
                .scope(filter, "u.organization_id", "u.area_id", "q.user_id")
                .raw("q.outcome IS NOT NULL");
        return jdbc.query("""
                SELECT u.organization_id, NULL AS area_id, q.user_id, count(*) AS queries,
                       count(*) FILTER (WHERE q.outcome <> 'ANSWERED') AS unanswered,
                       coalesce(sum(q.prompt_tokens), 0) AS prompt_tokens,
                       coalesce(sum(q.completion_tokens), 0) AS completion_tokens,
                       avg(q.response_time_ms) AS avg_response_ms,
                       max(q.created_at) AS last_at
                FROM query_logs q JOIN users u ON u.id = q.user_id
                """ + where.sql() + " GROUP BY 1, 3", p, PlatformStatsRepository::queryAggregate);
    }

    // ===================== Mapeo =====================

    private static Totals totals(ResultSet rs, int row) throws SQLException {
        return new Totals(rs.getLong("total"), rs.getLong("subset"));
    }

    private static QueryAggregate queryAggregate(ResultSet rs, int row) throws SQLException {
        return new QueryAggregate(longOrNull(rs, "organization_id"), longOrNull(rs, "area_id"),
                longOrNull(rs, "user_id"), rs.getLong("queries"), rs.getLong("unanswered"),
                rs.getLong("prompt_tokens"), rs.getLong("completion_tokens"), doubleOrNull(rs, "avg_response_ms"),
                dateTime(rs, "last_at"));
    }

    static Long longOrNull(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    static Double doubleOrNull(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }

    static LocalDateTime dateTime(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value != null ? value.toLocalDateTime() : null;
    }
}
