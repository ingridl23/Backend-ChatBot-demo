package com.chat.demo.dto.platform;

import java.time.LocalDate;
import java.time.OffsetDateTime;

import lombok.Builder;
import lombok.Getter;

/** Configuración y estado actual del mantenimiento automático. */
@Getter
@Builder
public class MaintenanceStatusResponse {

    private boolean enabled;
    private boolean running;
    private String cron;
    private String zone;
    /** Próxima corrida programada (null si está deshabilitado). */
    private OffsetDateTime nextRunAt;

    private int archiveAfterDays;
    private int archiveRetentionDays;
    private int queryLogRetentionDays;

    /** Conversaciones activas que la próxima corrida archivaría. */
    private long conversationsPendingArchive;
    private long archivedConversations;
    private long archivedMessages;
    /** Último día con métricas diarias registradas. */
    private LocalDate metricsRecordedThrough;

    private MaintenanceRunResponse lastRun;
}
