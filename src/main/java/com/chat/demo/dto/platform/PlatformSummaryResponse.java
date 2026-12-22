package com.chat.demo.dto.platform;

import lombok.Builder;
import lombok.Getter;

/** Totales actuales (sin período) para la organización/área/usuario filtrados. */
@Getter
@Builder
public class PlatformSummaryResponse {

    private Long organizationId;
    private Long areaId;
    private Long userId;

    // Tablas activas (lo archivado va aparte).
    private long conversations;
    private long openConversations;
    private long messages;
    private long userMessages;

    private long archivedConversations;
    private long archivedMessages;

    private long users;
    private long enabledUsers;
    /** Usuarios con alguna conversación usada en los últimos activeUserDays días. */
    private long activeUsers;
    private int activeUserDays;

    private long faqs;
    private long activeFaqs;

    /** Consultas registradas en query_logs y cuántas no terminaron en ANSWERED. */
    private long queries;
    private long unansweredQueries;
}
