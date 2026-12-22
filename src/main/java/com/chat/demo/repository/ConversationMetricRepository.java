package com.chat.demo.repository;

import java.time.LocalDate;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.chat.demo.model.ConversationMetric;

// Métricas diarias que guarda el mantenimiento (las calcula DailyMetricsRepository).
public interface ConversationMetricRepository extends JpaRepository<ConversationMetric, Long> {

    // Días [from, to]; organizationId/areaId null = todas.
    @Query("""
            SELECT m FROM ConversationMetric m
            WHERE m.metricDate BETWEEN :from AND :to
              AND (:organizationId IS NULL OR m.organizationId = :organizationId)
              AND (:areaId IS NULL OR m.areaId = :areaId)
            ORDER BY m.metricDate, m.organizationId, m.areaId
            """)
    List<ConversationMetric> findInPeriod(@Param("from") LocalDate from, @Param("to") LocalDate to,
                                          @Param("organizationId") Long organizationId,
                                          @Param("areaId") Long areaId);

    @Query("SELECT max(m.metricDate) FROM ConversationMetric m")
    LocalDate findLastMetricDate();

    // Se reemplazan los días enteros al volver a registrarlos.
    @Modifying
    @Query("DELETE FROM ConversationMetric m WHERE m.metricDate BETWEEN :from AND :to")
    int deleteByMetricDateBetween(@Param("from") LocalDate from, @Param("to") LocalDate to);
}
