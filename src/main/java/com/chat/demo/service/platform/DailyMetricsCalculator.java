package com.chat.demo.service.platform;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.chat.demo.dto.platform.StatsPeriod;
import com.chat.demo.model.ConversationMetric;
import com.chat.demo.repository.ConversationMetricRepository;
import com.chat.demo.repository.DailyMetricsRepository;
import com.chat.demo.repository.MaintenanceRunRepository;

import lombok.RequiredArgsConstructor;

/**
 * Arma las métricas diarias (por día, organización y área) uniendo las agregaciones de
 * DailyMetricsRepository. Lo usa el mantenimiento para guardarlas en conversation_metrics antes de
 * archivar, y el panel para los días que todavía no se guardaron.
 */
@Component
@RequiredArgsConstructor
public class DailyMetricsCalculator {

    private final DailyMetricsRepository dailyMetricsRepository;
    private final ConversationMetricRepository metricRepository;
    private final MaintenanceRunRepository runRepository;

    record Key(LocalDate date, Long organizationId, Long areaId) {
    }

    /** Métricas de los días [from, to] (inclusive); organizationId/areaId null = todas. Sin guardar. */
    public List<ConversationMetric> calculate(LocalDate from, LocalDate to, Long organizationId, Long areaId) {
        StatsPeriod period = new StatsPeriod(from, to);
        Map<Key, ConversationMetric> rows = new LinkedHashMap<>();
        LocalDateTime now = LocalDateTime.now();

        for (DailyMetricsRepository.ConversationsByDay c :
                dailyMetricsRepository.countConversations(period, organizationId, areaId)) {
            ConversationMetric row = row(rows, new Key(c.date(), c.organizationId(), c.areaId()), now);
            row.setConversations(c.conversations());
            row.setAvgConversationSeconds(c.avgSeconds());
        }
        for (DailyMetricsRepository.MessagesByDay m :
                dailyMetricsRepository.countMessages(period, organizationId, areaId)) {
            ConversationMetric row = row(rows, new Key(m.date(), m.organizationId(), m.areaId()), now);
            row.setMessages(m.messages());
            row.setUserMessages(m.userMessages());
            row.setActiveUsers(m.activeUsers());
        }
        for (DailyMetricsRepository.QueriesByDay q :
                dailyMetricsRepository.countQueries(period, organizationId, areaId)) {
            ConversationMetric row = row(rows, new Key(q.date(), q.organizationId(), q.areaId()), now);
            row.setQueries(q.queries());
            row.setAnswered(q.answered());
            row.setNoContext(q.noContext());
            row.setBlocked(q.blocked());
            row.setModerated(q.moderated());
            row.setErrors(q.errors());
            row.setPromptTokens(q.promptTokens());
            row.setCompletionTokens(q.completionTokens());
            row.setAvgResponseMs(q.avgResponseMs());
        }

        List<ConversationMetric> result = new ArrayList<>(rows.values());
        result.sort(Comparator.comparing(ConversationMetric::getMetricDate)
                .thenComparing(ConversationMetric::getOrganizationId, Comparator.nullsLast(Comparator.<Long>naturalOrder()))
                .thenComparing(ConversationMetric::getAreaId, Comparator.nullsFirst(Comparator.<Long>naturalOrder())));
        return result;
    }

    /**
     * Último día cubierto por el mantenimiento: el mayor entre el que registraron las corridas
     * (aunque esos días no tuvieran uso) y el último día con métricas guardadas. null si nunca se
     * registraron métricas.
     */
    public LocalDate recordedThrough() {
        LocalDate runs = runRepository.findLastMetricsTo();
        LocalDate metrics = metricRepository.findLastMetricDate();
        if (runs == null) {
            return metrics;
        }
        return metrics == null || runs.isAfter(metrics) ? runs : metrics;
    }

    /** Primer día con actividad en las tablas activas o en query_logs; null si no hay nada. */
    public LocalDate firstActivityDate() {
        return dailyMetricsRepository.findFirstActivityDate();
    }

    // Una fila nueva arranca con todos los contadores en 0: un día puede tener consultas pero no
    // conversaciones nuevas, etc.
    private static ConversationMetric row(Map<Key, ConversationMetric> rows, Key key, LocalDateTime now) {
        return rows.computeIfAbsent(key, k -> ConversationMetric.builder()
                .metricDate(k.date())
                .organizationId(k.organizationId())
                .areaId(k.areaId())
                .conversations(0L).messages(0L).userMessages(0L).activeUsers(0L)
                .queries(0L).answered(0L).noContext(0L).blocked(0L).moderated(0L).errors(0L)
                .promptTokens(0L).completionTokens(0L)
                .createdAt(now)
                .build());
    }
}
