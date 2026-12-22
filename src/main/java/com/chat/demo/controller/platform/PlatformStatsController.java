package com.chat.demo.controller.platform;

import java.util.List;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.chat.demo.dto.platform.PlatformSummaryResponse;
import com.chat.demo.dto.platform.AreaStatsResponse;
import com.chat.demo.dto.platform.ConversationStatsResponse;
import com.chat.demo.dto.platform.DailyMetricResponse;
import com.chat.demo.dto.platform.DatabaseStatsResponse;
import com.chat.demo.dto.platform.StatsQuery;
import com.chat.demo.dto.platform.TokenUsageResponse;
import com.chat.demo.dto.platform.UnansweredStatsResponse;
import com.chat.demo.dto.platform.UserStatsResponse;
import com.chat.demo.exception.BadRequestException;
import com.chat.demo.model.QueryOutcome;
import com.chat.demo.service.platform.PlatformScopeResolver;
import com.chat.demo.service.platform.PlatformStatsService;

import lombok.RequiredArgsConstructor;

/**
 * Estadísticas del panel de Sistemas. Solo SUPER_ADMIN, sobre cualquier organización.
 * Filtros comunes (query params, todos opcionales): organizationId, areaId, userId y el período
 * (days, por defecto 30, o from/to en formato yyyy-MM-dd). Ver StatsQuery.
 */
@RestController
@RequestMapping("/api/platform/stats")
@RequiredArgsConstructor
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class PlatformStatsController {

    static final int MAX_UNANSWERED_LIMIT = 500;

    private final PlatformStatsService statsService;
    private final PlatformScopeResolver scopeResolver;

    // Totales actuales: conversaciones, mensajes, usuarios activos, FAQs, consultas (sin período).
    @GetMapping("/summary")
    public PlatformSummaryResponse summary(@ModelAttribute StatsQuery query) {
        scopeResolver.validate(query.getOrganizationId(), query.getAreaId(), query.getUserId());
        return statsService.summary(query.getOrganizationId(), query.getAreaId(), query.getUserId());
    }

    // Conversaciones y mensajes por día, duración y mensajes promedio por conversación.
    @GetMapping("/conversations")
    public ConversationStatsResponse conversations(@ModelAttribute StatsQuery query) {
        return statsService.conversations(scopeResolver.resolveAndValidate(query, PlatformScopeResolver.MAX_STATS_DAYS));
    }

    // Tokens por proveedor y modelo (desde que se registran las consultas).
    @GetMapping("/tokens")
    public TokenUsageResponse tokens(@ModelAttribute StatsQuery query) {
        return statsService.tokens(scopeResolver.resolveAndValidate(query, PlatformScopeResolver.MAX_STATS_DAYS));
    }

    // Preguntas sin respuesta satisfactoria, agrupadas por texto. outcome filtra un resultado.
    @GetMapping("/unanswered")
    public UnansweredStatsResponse unanswered(@ModelAttribute StatsQuery query,
                                              @RequestParam(required = false) QueryOutcome outcome,
                                              @RequestParam(defaultValue = "50") int limit) {
        if (limit < 1 || limit > MAX_UNANSWERED_LIMIT) {
            throw new BadRequestException("limit must be between 1 and " + MAX_UNANSWERED_LIMIT);
        }
        return statsService.unanswered(scopeResolver.resolveAndValidate(query, PlatformScopeResolver.MAX_STATS_DAYS),
                outcome, limit);
    }

    // Tamaño de la base y de cada tabla. exact=true cuenta las filas con count(*) (más lento).
    @GetMapping("/database")
    public DatabaseStatsResponse database(@RequestParam(defaultValue = "false") boolean exact) {
        return statsService.database(exact);
    }

    // Uso por área (organizationId opcional; userId no aplica).
    @GetMapping("/areas")
    public List<AreaStatsResponse> areas(@ModelAttribute StatsQuery query) {
        return statsService.areas(scopeResolver.resolveAndValidate(query, PlatformScopeResolver.MAX_STATS_DAYS));
    }

    // Uso por usuario (organizationId/areaId/userId opcionales).
    @GetMapping("/users")
    public List<UserStatsResponse> users(@ModelAttribute StatsQuery query) {
        return statsService.users(scopeResolver.resolveAndValidate(query, PlatformScopeResolver.MAX_STATS_DAYS));
    }

    // Resumen diario por organización y área (conversation_metrics + días aún no registrados).
    @GetMapping("/daily")
    public List<DailyMetricResponse> daily(@ModelAttribute StatsQuery query) {
        return statsService.dailyMetrics(scopeResolver.resolveAndValidate(query, PlatformScopeResolver.MAX_STATS_DAYS));
    }
}
