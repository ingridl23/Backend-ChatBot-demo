package com.chat.demo.model;

import java.time.LocalDate;
import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Historial del mantenimiento de la base (una fila por corrida, programada o manual). */
@Entity
@Table(name = "maintenance_runs")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class MaintenanceRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(length = 20, nullable = false)
    private MaintenanceTrigger triggerType;

    // userName de quien la pidió (MANUAL); null en las programadas.
    private String triggeredBy;

    @Enumerated(EnumType.STRING)
    @Column(length = 20, nullable = false)
    private MaintenanceStatus status;

    private LocalDateTime startedAt;

    private LocalDateTime finishedAt;

    // Días de métricas registrados (rango from..to; null si no había días nuevos).
    private Integer metricDays;

    private LocalDate metricsFrom;

    private LocalDate metricsTo;

    private Long conversationsArchived;

    private Long messagesArchived;

    private Long archivedConversationsPurged;

    private Long archivedMessagesPurged;

    private Long queryLogsPurged;

    private Boolean vacuumOk;

    // Límites usados en esta corrida.
    private LocalDateTime archiveCutoff;

    private LocalDateTime purgeCutoff;

    @Column(columnDefinition = "TEXT")
    private String errorMessage;
}
