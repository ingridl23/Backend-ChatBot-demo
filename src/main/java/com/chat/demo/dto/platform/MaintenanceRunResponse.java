package com.chat.demo.dto.platform;

import java.time.LocalDate;
import java.time.LocalDateTime;

import lombok.Builder;
import lombok.Getter;

/** Una corrida del mantenimiento de la base (maintenance_runs). */
@Getter
@Builder
public class MaintenanceRunResponse {

    private Long id;
    private String triggerType;
    private String triggeredBy;
    private String status;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;
    private Long durationMs;

    private Integer metricDays;
    private LocalDate metricsFrom;
    private LocalDate metricsTo;
    private Long conversationsArchived;
    private Long messagesArchived;
    private Long archivedConversationsPurged;
    private Long archivedMessagesPurged;
    private Long queryLogsPurged;
    private Boolean vacuumOk;
    private LocalDateTime archiveCutoff;
    private LocalDateTime purgeCutoff;
    private String errorMessage;
}
