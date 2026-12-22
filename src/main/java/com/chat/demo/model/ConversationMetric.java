package com.chat.demo.model;

import java.time.LocalDate;
import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Métricas de un día por organización y área (area_id null = usuarios sin área). Las calcula el
 * mantenimiento semanal antes de archivar, así el uso histórico se conserva aunque las
 * conversaciones se archiven y el archivo se borre al año. Ids sueltos, sin FKs.
 * Conversaciones y mensajes se cuentan por el área actual del usuario; consultas y tokens por el
 * área que tenía al preguntar (query_logs).
 */
@Entity
@Table(name = "conversation_metrics")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ConversationMetric {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private LocalDate metricDate;

    @Column(name = "organization_id")
    private Long organizationId;

    @Column(name = "area_id")
    private Long areaId;

    // Conversaciones creadas ese día.
    private Long conversations;

    // Mensajes de ese día (preguntas + respuestas) y, de ellos, preguntas de usuarios.
    private Long messages;

    private Long userMessages;

    // Usuarios distintos que preguntaron ese día.
    private Long activeUsers;

    // Duración promedio (updated_at - created_at) de las conversaciones creadas ese día.
    private Double avgConversationSeconds;

    // Consultas registradas en query_logs ese día, por resultado.
    private Long queries;

    private Long answered;

    private Long noContext;

    private Long blocked;

    private Long moderated;

    private Long errors;

    private Long promptTokens;

    private Long completionTokens;

    private Double avgResponseMs;

    private LocalDateTime createdAt;
}
