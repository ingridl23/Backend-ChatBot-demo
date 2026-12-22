package com.chat.demo.dto.platform;

import java.time.LocalDate;
import java.util.List;

import lombok.Builder;
import lombok.Getter;

/** Conversaciones del período (tablas activas), con la serie diaria completa (días sin uso en 0). */
@Getter
@Builder
public class ConversationStatsResponse {

    private LocalDate from;
    private LocalDate to;

    private long conversations;
    private long messages;
    private long userMessages;
    /** Promedio de updated_at - created_at de las conversaciones creadas en el período. */
    private Double avgDurationMinutes;
    private Double avgMessagesPerConversation;

    private List<Day> daily;

    @Getter
    @Builder
    public static class Day {
        private LocalDate date;
        private long conversations;
        private long messages;
        private long userMessages;
        private long activeUsers;
    }
}
