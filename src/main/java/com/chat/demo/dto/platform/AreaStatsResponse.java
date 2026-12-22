package com.chat.demo.dto.platform;

import lombok.Builder;
import lombok.Getter;

/**
 * Uso de un área en el período (una fila por área; areaId null = usuarios sin área).
 * Conversaciones y mensajes por el área actual del usuario; consultas y tokens por el área que
 * tenía al preguntar.
 */
@Getter
@Builder
public class AreaStatsResponse {

    private Long organizationId;
    private String organizationName;
    private Long areaId;
    private String areaName;

    private long users;
    private long enabledUsers;
    private long activeUsers;

    private long conversations;
    private Double avgDurationMinutes;
    private long messages;
    private long userMessages;

    private long queries;
    private long unanswered;
    private long promptTokens;
    private long completionTokens;
    private Double avgResponseMs;
}
