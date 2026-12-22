package com.chat.demo.dto.platform;

import java.time.LocalDate;

import lombok.Builder;
import lombok.Getter;

/**
 * Resumen diario de uso por organización y área (conversation_metrics). recorded=false: día
 * todavía no registrado por el mantenimiento, calculado en el momento desde las tablas activas.
 */
@Getter
@Builder
public class DailyMetricResponse {

    private LocalDate date;
    private Long organizationId;
    private String organizationName;
    private Long areaId;
    private String areaName;

    private long conversations;
    private long messages;
    private long userMessages;
    private long activeUsers;
    private Double avgConversationSeconds;

    private long queries;
    private long answered;
    private long noContext;
    private long blocked;
    private long moderated;
    private long errors;
    private long promptTokens;
    private long completionTokens;
    private Double avgResponseMs;

    private boolean recorded;
}
