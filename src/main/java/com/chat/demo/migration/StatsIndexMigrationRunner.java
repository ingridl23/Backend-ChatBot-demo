package com.chat.demo.migration;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;

/**
 * Índices para las estadísticas, la exportación y el mantenimiento (/api/platform). ddl-auto=update
 * no crea índices sobre columnas de tablas existentes ni sobre las FKs (Postgres tampoco lo hace
 * solo), así que se crean acá. Un índice se crea solo si ninguno existente empieza por esa
 * columna, aunque tenga otro nombre (p. ej. uno creado a mano). Idempotente; corre al arrancar,
 * después de que Hibernate creó las tablas nuevas (conversations_archive, messages_archive,
 * conversation_metrics).
 */
@Component
@Order(20)
@RequiredArgsConstructor
public class StatsIndexMigrationRunner implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(StatsIndexMigrationRunner.class);

    record IndexSpec(String name, String table, String column) {
    }

    static final List<IndexSpec> INDEXES = List.of(
            new IndexSpec("idx_conversations_created_at", "conversations", "created_at"),
            new IndexSpec("idx_conversations_user_id", "conversations", "user_id"),
            new IndexSpec("idx_messages_conversation_id", "messages", "conversation_id"),
            new IndexSpec("idx_messages_created_at", "messages", "created_at"),
            new IndexSpec("idx_query_logs_created_at", "query_logs", "created_at"),
            new IndexSpec("idx_conversations_archive_created_at", "conversations_archive", "created_at"),
            new IndexSpec("idx_messages_archive_conversation_id", "messages_archive", "conversation_id"),
            new IndexSpec("idx_conversation_metrics_metric_date", "conversation_metrics", "metric_date"));

    // ¿Hay algún índice de la tabla (en el search_path) cuya primera columna sea esta?
    private static final String HAS_INDEX_SQL = """
            SELECT EXISTS (
                SELECT 1
                FROM pg_index i
                JOIN pg_class t ON t.oid = i.indrelid
                JOIN pg_attribute a ON a.attrelid = t.oid AND a.attnum = i.indkey[0]
                WHERE t.relname = ? AND a.attname = ? AND pg_table_is_visible(t.oid)
            )
            """;

    private final JdbcTemplate jdbcTemplate;

    @Override
    public void run(String... args) {
        for (IndexSpec index : INDEXES) {
            Boolean exists = jdbcTemplate.queryForObject(HAS_INDEX_SQL, Boolean.class, index.table(), index.column());
            if (Boolean.TRUE.equals(exists)) {
                continue;
            }
            // Nombres fijos de la lista de arriba, nunca datos del usuario.
            jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS " + index.name()
                    + " ON " + index.table() + " (" + index.column() + ")");
            log.info("Índice creado: {} ON {}({})", index.name(), index.table(), index.column());
        }
    }
}
