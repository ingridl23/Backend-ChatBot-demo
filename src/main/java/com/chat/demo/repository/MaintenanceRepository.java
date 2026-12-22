package com.chat.demo.repository;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * SQL del mantenimiento de la base (lo usa MaintenanceTasks, que decide el orden y las
 * transacciones). Copiar y borrar en bloque se hace con SQL: con JPA habría que cargar cada
 * conversación y cada mensaje en memoria.
 */
@Repository
public class MaintenanceRepository {

    /** Tablas a las que se les hace VACUUM ANALYZE (las que el mantenimiento modifica). */
    public static final List<String> VACUUM_TABLES = List.of("conversations", "messages", "conversations_archive",
            "messages_archive", "query_logs", "conversation_metrics");

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate namedJdbc;

    public MaintenanceRepository(JdbcTemplate jdbc, NamedParameterJdbcTemplate namedJdbc) {
        this.jdbc = jdbc;
        this.namedJdbc = namedJdbc;
    }

    // ===================== Archivo =====================

    /** Hasta limit ids de conversaciones creadas antes de cutoff, en orden. */
    public List<Long> findConversationIdsCreatedBefore(LocalDateTime cutoff, int limit) {
        return jdbc.queryForList("SELECT id FROM conversations WHERE created_at < ? ORDER BY id LIMIT ?",
                Long.class, cutoff, limit);
    }

    /**
     * Copia las conversaciones al archivo, con la organización y el área del usuario a ese momento
     * (el archivo se puede filtrar aunque el usuario se borre después). Ignora las ya copiadas.
     */
    public int copyConversationsToArchive(List<Long> ids, LocalDateTime archivedAt) {
        return namedJdbc.update("""
                INSERT INTO conversations_archive
                    (id, title, status, created_at, updated_at, user_id, organization_id, area_id, archived_at)
                SELECT c.id, c.title, c.status, c.created_at, c.updated_at, c.user_id, u.organization_id, u.area_id,
                       :archivedAt
                FROM conversations c
                LEFT JOIN users u ON u.id = c.user_id
                WHERE c.id IN (:ids)
                ON CONFLICT (id) DO NOTHING
                """, new MapSqlParameterSource("ids", ids).addValue("archivedAt", archivedAt));
    }

    /** Copia al archivo los mensajes de esas conversaciones, con el nombre del tipo de emisor. */
    public int copyMessagesToArchive(List<Long> conversationIds, LocalDateTime archivedAt) {
        return namedJdbc.update("""
                INSERT INTO messages_archive
                    (id, conversation_id, user_id, title, status, content, metadata, sender_type_id, sender_type,
                     created_at, updated_at, archived_at)
                SELECT m.id, m.conversation_id, m.user_id, m.title, m.status, m.content, m.metadata,
                       m.sender_type_id, st.name, m.created_at, m.updated_at, :archivedAt
                FROM messages m
                LEFT JOIN sender_types st ON st.id = m.sender_type_id
                WHERE m.conversation_id IN (:ids)
                ON CONFLICT (id) DO NOTHING
                """, new MapSqlParameterSource("ids", conversationIds).addValue("archivedAt", archivedAt));
    }

    public int deleteMessagesOfConversations(List<Long> conversationIds) {
        return namedJdbc.update("DELETE FROM messages WHERE conversation_id IN (:ids)",
                new MapSqlParameterSource("ids", conversationIds));
    }

    public int deleteConversations(List<Long> ids) {
        return namedJdbc.update("DELETE FROM conversations WHERE id IN (:ids)", new MapSqlParameterSource("ids", ids));
    }

    // ===================== Limpieza =====================

    /** Borra del archivo los mensajes de las conversaciones archivadas creadas antes de cutoff. */
    public int deleteArchivedMessagesOfConversationsCreatedBefore(LocalDateTime cutoff) {
        return jdbc.update("""
                DELETE FROM messages_archive
                WHERE conversation_id IN (SELECT id FROM conversations_archive WHERE created_at < ?)
                """, cutoff);
    }

    public int deleteArchivedConversationsCreatedBefore(LocalDateTime cutoff) {
        return jdbc.update("DELETE FROM conversations_archive WHERE created_at < ?", cutoff);
    }

    public int deleteQueryLogsCreatedBefore(LocalDateTime cutoff) {
        return jdbc.update("DELETE FROM query_logs WHERE created_at < ?", cutoff);
    }

    // ===================== VACUUM =====================

    /**
     * VACUUM ANALYZE de una tabla de VACUUM_TABLES. VACUUM no puede correr dentro de una
     * transacción: llamarlo sin una activa (la conexión queda en autocommit).
     */
    public void vacuumAnalyze(String table) {
        if (!VACUUM_TABLES.contains(table)) {
            throw new IllegalArgumentException("Table not allowed for VACUUM: " + table);
        }
        jdbc.execute("VACUUM (ANALYZE) " + table);
    }
}
