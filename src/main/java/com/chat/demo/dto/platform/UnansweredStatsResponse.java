package com.chat.demo.dto.platform;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import lombok.Builder;
import lombok.Getter;

/**
 * Consultas sin respuesta satisfactoria (query_logs.outcome distinto de ANSWERED): sin contexto
 * de documentos, bloqueadas, moderadas o con error. Las preguntas se agrupan por texto
 * normalizado (minúsculas, sin espacios extremos) y se ordenan por repeticiones.
 */
@Getter
@Builder
public class UnansweredStatsResponse {

    private LocalDate from;
    private LocalDate to;

    private long queries;
    private long unanswered;
    /** Cantidad por resultado (ANSWERED, NO_CONTEXT, BLOCKED, MODERATED, ERROR). */
    private Map<String, Long> byOutcome;

    private List<Question> questions;

    @Getter
    @Builder
    public static class Question {
        private String question;
        private long times;
        private long users;
        /** Resultados con los que terminó, separados por coma. */
        private String outcomes;
        private LocalDateTime lastAskedAt;
    }
}
