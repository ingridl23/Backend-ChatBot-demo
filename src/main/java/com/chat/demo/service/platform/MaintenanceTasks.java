package com.chat.demo.service.platform;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.chat.demo.model.ConversationMetric;
import com.chat.demo.repository.ConversationArchiveRepository;
import com.chat.demo.repository.ConversationMetricRepository;
import com.chat.demo.repository.ConversationRepository;
import com.chat.demo.repository.MaintenanceRepository;
import com.chat.demo.repository.MessageArchiveRepository;

/**
 * Pasos del mantenimiento de la base (los orquesta MaintenanceServiceImpl): decide los rangos, los
 * lotes y las transacciones; el SQL está en MaintenanceRepository. Cada paso es idempotente: si
 * una corrida se corta, la siguiente retoma sin duplicar nada.
 */
@Component
public class MaintenanceTasks {

    private static final Logger log = LoggerFactory.getLogger(MaintenanceTasks.class);

    public record MetricsResult(LocalDate from, LocalDate to, int days, int rows) {
    }

    public record ArchiveResult(long conversations, long messages) {
    }

    public record PurgeResult(long conversations, long messages, long queryLogs) {
    }

    private final MaintenanceRepository maintenanceRepository;
    private final ConversationMetricRepository metricRepository;
    private final ConversationRepository conversationRepository;
    private final ConversationArchiveRepository conversationArchiveRepository;
    private final MessageArchiveRepository messageArchiveRepository;
    private final DailyMetricsCalculator calculator;
    private final TransactionTemplate tx;

    public MaintenanceTasks(MaintenanceRepository maintenanceRepository,
                            ConversationMetricRepository metricRepository,
                            ConversationRepository conversationRepository,
                            ConversationArchiveRepository conversationArchiveRepository,
                            MessageArchiveRepository messageArchiveRepository,
                            DailyMetricsCalculator calculator,
                            PlatformTransactionManager transactionManager) {
        this.maintenanceRepository = maintenanceRepository;
        this.metricRepository = metricRepository;
        this.conversationRepository = conversationRepository;
        this.conversationArchiveRepository = conversationArchiveRepository;
        this.messageArchiveRepository = messageArchiveRepository;
        this.calculator = calculator;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /**
     * Registra las métricas de los días completos (hasta ayer) posteriores al último registrado; la
     * primera vez, desde el primer día con actividad. Los días del rango se reemplazan enteros en una
     * transacción. null si no había días nuevos.
     */
    public MetricsResult recordDailyMetrics(LocalDate today) {
        LocalDate to = today.minusDays(1);
        LocalDate recordedThrough = calculator.recordedThrough();
        LocalDate from = recordedThrough != null ? recordedThrough.plusDays(1) : calculator.firstActivityDate();
        if (from == null || from.isAfter(to)) {
            return null;
        }
        List<ConversationMetric> rows = calculator.calculate(from, to, null, null);
        tx.executeWithoutResult(status -> {
            metricRepository.deleteByMetricDateBetween(from, to);
            metricRepository.saveAll(rows);
        });
        int days = (int) ChronoUnit.DAYS.between(from, to) + 1;
        log.info("Mantenimiento: métricas registradas del {} al {} ({} días, {} filas)", from, to, days, rows.size());
        return new MetricsResult(from, to, days, rows.size());
    }

    /**
     * Copia al archivo y borra de las tablas activas las conversaciones creadas antes de cutoff,
     * con sus mensajes. Cada lote es una transacción (copiar + borrar juntos): nunca queda una
     * conversación borrada sin copia ni copiada dos veces.
     */
    public ArchiveResult archiveConversations(LocalDateTime cutoff, int batchSize) {
        long conversations = 0;
        long messages = 0;
        LocalDateTime archivedAt = LocalDateTime.now();
        while (true) {
            List<Long> ids = maintenanceRepository.findConversationIdsCreatedBefore(cutoff, batchSize);
            if (ids.isEmpty()) {
                break;
            }
            long[] moved = tx.execute(status -> {
                maintenanceRepository.copyConversationsToArchive(ids, archivedAt);
                maintenanceRepository.copyMessagesToArchive(ids, archivedAt);
                long deletedMessages = maintenanceRepository.deleteMessagesOfConversations(ids);
                long deletedConversations = maintenanceRepository.deleteConversations(ids);
                return new long[] { deletedConversations, deletedMessages };
            });
            conversations += moved[0];
            messages += moved[1];
            if (ids.size() < batchSize) {
                break;
            }
        }
        if (conversations > 0) {
            log.info("Mantenimiento: {} conversaciones y {} mensajes archivados (creadas antes de {})",
                    conversations, messages, cutoff);
        }
        return new ArchiveResult(conversations, messages);
    }

    /** Borra del archivo lo creado antes de archiveCutoff y de query_logs lo anterior a queryLogCutoff. */
    public PurgeResult purge(LocalDateTime archiveCutoff, LocalDateTime queryLogCutoff) {
        long[] archive = tx.execute(status -> {
            long messages = maintenanceRepository.deleteArchivedMessagesOfConversationsCreatedBefore(archiveCutoff);
            long conversations = maintenanceRepository.deleteArchivedConversationsCreatedBefore(archiveCutoff);
            return new long[] { conversations, messages };
        });
        long queryLogs = maintenanceRepository.deleteQueryLogsCreatedBefore(queryLogCutoff);
        if (archive[0] + archive[1] + queryLogs > 0) {
            log.info("Mantenimiento: borradas del archivo {} conversaciones y {} mensajes; {} consultas de query_logs",
                    archive[0], archive[1], queryLogs);
        }
        return new PurgeResult(archive[0], archive[1], queryLogs);
    }

    /**
     * VACUUM ANALYZE de las tablas del mantenimiento, fuera de toda transacción (este método no es
     * transaccional). Devuelve false si alguna tabla falló (queda el warning en el log).
     */
    public boolean vacuumAnalyze() {
        boolean ok = true;
        for (String table : MaintenanceRepository.VACUUM_TABLES) {
            try {
                maintenanceRepository.vacuumAnalyze(table);
            } catch (RuntimeException e) {
                ok = false;
                log.warn("Mantenimiento: VACUUM ANALYZE {} falló: {}", table, e.getMessage());
            }
        }
        return ok;
    }

    public long conversationsCreatedBefore(LocalDateTime cutoff) {
        return conversationRepository.countByCreatedAtBefore(cutoff);
    }

    public long archivedConversations() {
        return conversationArchiveRepository.count();
    }

    public long archivedMessages() {
        return messageArchiveRepository.count();
    }

    public LocalDate metricsRecordedThrough() {
        return calculator.recordedThrough();
    }
}
