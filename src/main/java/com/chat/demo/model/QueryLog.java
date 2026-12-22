package com.chat.demo.model;

import java.time.LocalDateTime;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Una fila por cada pregunta al chat (/ask y /ask/stream), la escribe QueryLogService.record.
 * Alimenta las estadísticas del panel de Sistemas: tokens por proveedor, preguntas sin
 * respuesta y uso por área. El área es la del usuario al preguntar (si después cambia de área,
 * la consulta queda en la anterior). conversationId es un id suelto, sin FK: las conversaciones
 * se archivan y se borran de la tabla activa (MaintenanceService).
 */
@Entity
@Table(name = "query_logs")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class QueryLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne
    @JoinColumn(name = "user_id")
    private User user;

    @ManyToOne
    @JoinColumn(name = "organization_id")
    private Organization organization;

    @ManyToOne
    @JoinColumn(name = "area_id")
    private Area area;

    private Long conversationId;

    @Column(columnDefinition = "TEXT")
    private String question;

    @Column(columnDefinition = "TEXT")
    private String response;

    private Long responseTimeMs;

    private Boolean success;

    private Boolean positiveFeedback;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private QueryOutcome outcome;

    // Proveedor (id de app.llm o del panel) y modelo que respondieron; null si no se llamó al modelo.
    private String provider;

    private String model;

    // Tokens informados por el proveedor; null si no los informó.
    private Integer promptTokens;

    private Integer completionTokens;

    // Fragmentos de documentos que se mandaron como contexto.
    private Integer chunksFound;

    private LocalDateTime createdAt;


}
