package com.chat.demo.service.platform;

import com.chat.demo.dto.platform.StatsFilter;

import java.util.List;

import com.chat.demo.dto.platform.PlatformSummaryResponse;
import com.chat.demo.dto.platform.AreaStatsResponse;
import com.chat.demo.dto.platform.ConversationStatsResponse;
import com.chat.demo.dto.platform.DailyMetricResponse;
import com.chat.demo.dto.platform.DatabaseStatsResponse;
import com.chat.demo.dto.platform.TokenUsageResponse;
import com.chat.demo.dto.platform.UnansweredStatsResponse;
import com.chat.demo.dto.platform.UserStatsResponse;
import com.chat.demo.model.QueryOutcome;

/**
 * Estadísticas del panel de Sistemas (/api/platform/stats). Los filtros ya vienen validados
 * (PlatformScopeResolver). Conversaciones y mensajes salen de las tablas activas (lo archivado solo
 * cuenta en el resumen y en las métricas diarias registradas).
 */
public interface PlatformStatsService {

    PlatformSummaryResponse summary(Long organizationId, Long areaId, Long userId);

    ConversationStatsResponse conversations(StatsFilter filter);

    TokenUsageResponse tokens(StatsFilter filter);

    /** outcome null = todas las que no son ANSWERED. */
    UnansweredStatsResponse unanswered(StatsFilter filter, QueryOutcome outcome, int limit);

    DatabaseStatsResponse database(boolean exactRowCounts);

    /** Una fila por área de las organizaciones filtradas, más una "sin área" por organización si tiene uso. */
    List<AreaStatsResponse> areas(StatsFilter filter);

    List<UserStatsResponse> users(StatsFilter filter);

    /** Métricas guardadas por el mantenimiento más los días posteriores calculados en el momento. */
    List<DailyMetricResponse> dailyMetrics(StatsFilter filter);
}
