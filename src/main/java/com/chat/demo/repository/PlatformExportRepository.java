package com.chat.demo.repository;

import static com.chat.demo.repository.PlatformStatsRepository.dateTime;
import static com.chat.demo.repository.PlatformStatsRepository.longOrNull;

import java.time.LocalDateTime;
import java.util.function.Consumer;

import javax.sql.DataSource;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.chat.demo.dto.platform.StatsFilter;

/**
 * Lecturas de las exportaciones CSV (PlatformExportService). Las filas se leen con cursor y se pasan
 * de a una a un callback: el servicio escribe el CSV a medida que llegan, sin cargar todo en
 * memoria. El driver de Postgres solo usa el cursor (fetchSize) dentro de una transacción, por eso
 * los métodos son @Transactional(readOnly = true).
 */
@Repository
public class PlatformExportRepository {

    static final int FETCH_SIZE = 500;

    private final NamedParameterJdbcTemplate jdbc;

    public PlatformExportRepository(DataSource dataSource) {
        JdbcTemplate streaming = new JdbcTemplate(dataSource);
        streaming.setFetchSize(FETCH_SIZE);
        this.jdbc = new NamedParameterJdbcTemplate(streaming);
    }

    public record ConversationRow(long id, String title, Boolean open, LocalDateTime createdAt,
                                  LocalDateTime updatedAt, long messages, Long userId, String userName,
                                  Long organizationId, String organizationName, Long areaId, String areaName,
                                  boolean archived) {
    }

    public record MessageRow(long id, long conversationId, LocalDateTime createdAt, String sender, String content,
                             Long userId, String userName, Long organizationId, String organizationName,
                             Long areaId, String areaName, boolean archived) {
    }

    public record FaqRow(long id, Long organizationId, String organizationName, Long areaId, String areaName,
                         String question, String answer, Integer priority, Boolean active, LocalDateTime createdAt,
                         LocalDateTime updatedAt) {
    }

    /** Conversaciones creadas en el período, ordenadas por fecha; includeArchived suma las del archivo. */
    @Transactional(readOnly = true)
    public void streamConversations(StatsFilter filter, boolean includeArchived, Consumer<ConversationRow> rows) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        SqlWhere active = new SqlWhere(p).period("c.created_at", filter.period())
                .scope(filter, "u.organization_id", "u.area_id", "c.user_id");
        StringBuilder sql = new StringBuilder("""
                SELECT c.id, c.title, c.status, c.created_at, c.updated_at, c.user_id, u.user_name,
                       u.organization_id, o.name AS organization_name, u.area_id, a.name AS area_name,
                       (SELECT count(*) FROM messages m WHERE m.conversation_id = c.id) AS messages,
                       false AS archived
                FROM conversations c
                LEFT JOIN users u ON u.id = c.user_id
                LEFT JOIN organizations o ON o.id = u.organization_id
                LEFT JOIN areas a ON a.id = u.area_id
                """).append(active.sql());
        if (includeArchived) {
            SqlWhere archived = new SqlWhere(p).period("ca.created_at", filter.period())
                    .scope(filter, "ca.organization_id", "ca.area_id", "ca.user_id");
            sql.append("""

                    UNION ALL
                    SELECT ca.id, ca.title, ca.status, ca.created_at, ca.updated_at, ca.user_id, u.user_name,
                           ca.organization_id, o.name, ca.area_id, a.name,
                           (SELECT count(*) FROM messages_archive ma WHERE ma.conversation_id = ca.id),
                           true
                    FROM conversations_archive ca
                    LEFT JOIN users u ON u.id = ca.user_id
                    LEFT JOIN organizations o ON o.id = ca.organization_id
                    LEFT JOIN areas a ON a.id = ca.area_id
                    """).append(archived.sql());
        }
        sql.append(" ORDER BY 4, 1");

        jdbc.query(sql.toString(), p, rs -> {
            Object open = rs.getObject("status");
            rows.accept(new ConversationRow(rs.getLong("id"), rs.getString("title"),
                    open instanceof Boolean b ? b : null, dateTime(rs, "created_at"), dateTime(rs, "updated_at"),
                    rs.getLong("messages"), longOrNull(rs, "user_id"), rs.getString("user_name"),
                    longOrNull(rs, "organization_id"), rs.getString("organization_name"),
                    longOrNull(rs, "area_id"), rs.getString("area_name"), rs.getBoolean("archived")));
        });
    }

    /** Mensajes creados en el período (de las conversaciones del filtro), por conversación y fecha. */
    @Transactional(readOnly = true)
    public void streamMessages(StatsFilter filter, boolean includeArchived, Consumer<MessageRow> rows) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        SqlWhere active = new SqlWhere(p).period("m.created_at", filter.period())
                .scope(filter, "u.organization_id", "u.area_id", "c.user_id");
        StringBuilder sql = new StringBuilder("""
                SELECT m.id, m.conversation_id, m.created_at, st.name AS sender, m.content, c.user_id,
                       u.user_name, u.organization_id, o.name AS organization_name, u.area_id, a.name AS area_name,
                       false AS archived
                FROM messages m
                JOIN conversations c ON c.id = m.conversation_id
                LEFT JOIN users u ON u.id = c.user_id
                LEFT JOIN organizations o ON o.id = u.organization_id
                LEFT JOIN areas a ON a.id = u.area_id
                LEFT JOIN sender_types st ON st.id = m.sender_type_id
                """).append(active.sql());
        if (includeArchived) {
            SqlWhere archived = new SqlWhere(p).period("ma.created_at", filter.period())
                    .scope(filter, "ca.organization_id", "ca.area_id", "ca.user_id");
            sql.append("""

                    UNION ALL
                    SELECT ma.id, ma.conversation_id, ma.created_at, ma.sender_type, ma.content, ca.user_id,
                           u.user_name, ca.organization_id, o.name, ca.area_id, a.name, true
                    FROM messages_archive ma
                    JOIN conversations_archive ca ON ca.id = ma.conversation_id
                    LEFT JOIN users u ON u.id = ca.user_id
                    LEFT JOIN organizations o ON o.id = ca.organization_id
                    LEFT JOIN areas a ON a.id = ca.area_id
                    """).append(archived.sql());
        }
        sql.append(" ORDER BY 2, 3, 1");

        jdbc.query(sql.toString(), p, rs -> {
            rows.accept(new MessageRow(rs.getLong("id"), rs.getLong("conversation_id"), dateTime(rs, "created_at"),
                    rs.getString("sender"), rs.getString("content"), longOrNull(rs, "user_id"),
                    rs.getString("user_name"), longOrNull(rs, "organization_id"), rs.getString("organization_name"),
                    longOrNull(rs, "area_id"), rs.getString("area_name"), rs.getBoolean("archived")));
        });
    }

    /** FAQs actuales (sin período); activeOnly deja solo las activas. */
    @Transactional(readOnly = true)
    public void streamFaqs(Long organizationId, Long areaId, boolean activeOnly, Consumer<FaqRow> rows) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        SqlWhere where = new SqlWhere(p).eq("f.organization_id", "organizationId", organizationId)
                .eq("f.area_id", "areaId", areaId);
        if (activeOnly) {
            where.raw("f.is_active");
        }
        jdbc.query("""
                SELECT f.id, f.organization_id, o.name AS organization_name, f.area_id, a.name AS area_name,
                       f.question, f.answer, f.priority, f.is_active, f.created_at, f.uploaded_at
                FROM faqs f
                LEFT JOIN organizations o ON o.id = f.organization_id
                LEFT JOIN areas a ON a.id = f.area_id
                """ + where.sql() + " ORDER BY f.organization_id, f.area_id NULLS FIRST, f.priority DESC NULLS LAST, f.id",
                p, rs -> {
                    Object priority = rs.getObject("priority");
                    Object active = rs.getObject("is_active");
                    rows.accept(new FaqRow(rs.getLong("id"), longOrNull(rs, "organization_id"),
                            rs.getString("organization_name"), longOrNull(rs, "area_id"), rs.getString("area_name"),
                            rs.getString("question"), rs.getString("answer"),
                            priority instanceof Number n ? n.intValue() : null,
                            active instanceof Boolean b ? b : null, dateTime(rs, "created_at"),
                            dateTime(rs, "uploaded_at")));
                });
    }
}
