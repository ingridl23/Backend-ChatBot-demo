package com.chat.demo.service.platform.impl;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.stereotype.Service;

import com.chat.demo.dto.platform.PlatformSummaryResponse;
import com.chat.demo.dto.platform.AreaStatsResponse;
import com.chat.demo.dto.platform.ConversationStatsResponse;
import com.chat.demo.dto.platform.DailyMetricResponse;
import com.chat.demo.dto.platform.DatabaseStatsResponse;
import com.chat.demo.dto.platform.StatsFilter;
import com.chat.demo.dto.platform.StatsPeriod;
import com.chat.demo.dto.platform.TokenUsageResponse;
import com.chat.demo.dto.platform.UnansweredStatsResponse;
import com.chat.demo.dto.platform.UserStatsResponse;
import com.chat.demo.model.Area;
import com.chat.demo.model.ConversationMetric;
import com.chat.demo.model.Organization;
import com.chat.demo.model.QueryOutcome;
import com.chat.demo.repository.PlatformStatsRepository;
import com.chat.demo.repository.PlatformStatsRepository.QueryAggregate;
import com.chat.demo.repository.PlatformStatsRepository.Totals;
import com.chat.demo.repository.AreaRepository;
import com.chat.demo.repository.ConversationMetricRepository;
import com.chat.demo.repository.OrganizationRepository;
import com.chat.demo.service.platform.PlatformStatsService;
import com.chat.demo.service.platform.DailyMetricsCalculator;

import lombok.RequiredArgsConstructor;

/**
 * Arma las estadísticas del panel con las filas de PlatformStatsRepository (el SQL está ahí):
 * completa los días sin uso, une los resultados por área y por usuario, redondea y ordena.
 */
@Service
@RequiredArgsConstructor
public class PlatformStatsServiceImpl implements PlatformStatsService {

    /** Ventana de "usuarios activos" del resumen. */
    static final int ACTIVE_USER_DAYS = 30;

    static final String NO_AREA = "(sin área)";
    static final String DELETED_AREA = "(área eliminada)";

    private final PlatformStatsRepository statsRepository;
    private final ConversationMetricRepository metricRepository;
    private final OrganizationRepository organizationRepository;
    private final AreaRepository areaRepository;
    private final DailyMetricsCalculator metricsCalculator;

    // ===================== Resumen =====================

    @Override
    public PlatformSummaryResponse summary(Long organizationId, Long areaId, Long userId) {
        StatsFilter scope = new StatsFilter(organizationId, areaId, userId, null);
        Totals conversations = statsRepository.conversationTotals(scope);
        Totals messages = statsRepository.messageTotals(scope);
        Totals archive = statsRepository.archiveTotals(scope);
        Totals users = statsRepository.userTotals(scope);
        Totals faqs = statsRepository.faqTotals(organizationId, areaId);
        Totals queries = statsRepository.queryTotals(scope);
        long activeUsers = statsRepository.countActiveUsers(scope, LocalDateTime.now().minusDays(ACTIVE_USER_DAYS));

        return PlatformSummaryResponse.builder()
                .organizationId(organizationId)
                .areaId(areaId)
                .userId(userId)
                .conversations(conversations.total())
                .openConversations(conversations.subset())
                .messages(messages.total())
                .userMessages(messages.subset())
                .archivedConversations(archive.total())
                .archivedMessages(archive.subset())
                .users(users.total())
                .enabledUsers(users.subset())
                .activeUsers(activeUsers)
                .activeUserDays(ACTIVE_USER_DAYS)
                .faqs(faqs.total())
                .activeFaqs(faqs.subset())
                .queries(queries.total())
                .unansweredQueries(queries.subset())
                .build();
    }

    // ===================== Conversaciones por día =====================

    @Override
    public ConversationStatsResponse conversations(StatsFilter filter) {
        StatsPeriod period = filter.period();
        // Por día: conversations, messages, userMessages, activeUsers (los días sin uso quedan en 0).
        Map<LocalDate, long[]> days = new LinkedHashMap<>();
        for (LocalDate d = period.from(); !d.isAfter(period.to()); d = d.plusDays(1)) {
            days.put(d, new long[4]);
        }
        for (PlatformStatsRepository.DayCount c : statsRepository.countConversationsPerDay(filter)) {
            long[] day = days.get(c.date());
            if (day != null) {
                day[0] = c.count();
            }
        }
        for (PlatformStatsRepository.DayMessages m : statsRepository.countMessagesPerDay(filter)) {
            long[] day = days.get(m.date());
            if (day != null) {
                day[1] = m.messages();
                day[2] = m.userMessages();
                day[3] = m.activeUsers();
            }
        }
        PlatformStatsRepository.ConversationAverages averages = statsRepository.conversationAverages(filter);

        List<ConversationStatsResponse.Day> daily = new ArrayList<>();
        long conversations = 0;
        long messages = 0;
        long userMessages = 0;
        for (Map.Entry<LocalDate, long[]> e : days.entrySet()) {
            long[] v = e.getValue();
            conversations += v[0];
            messages += v[1];
            userMessages += v[2];
            daily.add(ConversationStatsResponse.Day.builder()
                    .date(e.getKey()).conversations(v[0]).messages(v[1]).userMessages(v[2]).activeUsers(v[3])
                    .build());
        }
        return ConversationStatsResponse.builder()
                .from(period.from())
                .to(period.to())
                .conversations(conversations)
                .messages(messages)
                .userMessages(userMessages)
                .avgDurationMinutes(round(averages.avgMinutes()))
                .avgMessagesPerConversation(round(averages.avgMessages()))
                .daily(daily)
                .build();
    }

    // ===================== Tokens =====================

    @Override
    public TokenUsageResponse tokens(StatsFilter filter) {
        List<TokenUsageResponse.Provider> providers = statsRepository.sumTokensByProvider(filter).stream()
                .map(u -> TokenUsageResponse.Provider.builder()
                        .provider(u.provider())
                        .model(u.model())
                        .queries(u.queries())
                        .queriesWithUsage(u.queriesWithUsage())
                        .promptTokens(u.promptTokens())
                        .completionTokens(u.completionTokens())
                        .totalTokens(u.promptTokens() + u.completionTokens())
                        .avgResponseMs(round(u.avgResponseMs()))
                        .build())
                .toList();
        List<TokenUsageResponse.Day> daily = statsRepository.sumTokensByDay(filter).stream()
                .map(d -> TokenUsageResponse.Day.builder()
                        .date(d.date())
                        .provider(d.provider())
                        .queries(d.queries())
                        .promptTokens(d.promptTokens())
                        .completionTokens(d.completionTokens())
                        .build())
                .toList();

        long prompt = providers.stream().mapToLong(TokenUsageResponse.Provider::getPromptTokens).sum();
        long completion = providers.stream().mapToLong(TokenUsageResponse.Provider::getCompletionTokens).sum();
        return TokenUsageResponse.builder()
                .from(filter.period().from())
                .to(filter.period().to())
                .trackedSince(statsRepository.findQueryTrackingStart())
                .queries(providers.stream().mapToLong(TokenUsageResponse.Provider::getQueries).sum())
                .promptTokens(prompt)
                .completionTokens(completion)
                .totalTokens(prompt + completion)
                .providers(providers)
                .daily(daily)
                .build();
    }

    // ===================== Preguntas sin respuesta =====================

    @Override
    public UnansweredStatsResponse unanswered(StatsFilter filter, QueryOutcome outcome, int limit) {
        // Todos los resultados, aunque no aparezcan (en 0).
        Map<String, Long> byOutcome = new LinkedHashMap<>();
        for (QueryOutcome o : QueryOutcome.values()) {
            byOutcome.put(o.name(), 0L);
        }
        byOutcome.putAll(statsRepository.countQueriesByOutcome(filter));

        List<UnansweredStatsResponse.Question> questions = statsRepository
                .findUnansweredQuestions(filter, outcome != null ? outcome.name() : null, limit).stream()
                .map(q -> UnansweredStatsResponse.Question.builder()
                        .question(q.question())
                        .times(q.times())
                        .users(q.users())
                        .outcomes(q.outcomes())
                        .lastAskedAt(q.lastAskedAt())
                        .build())
                .toList();

        long total = byOutcome.values().stream().mapToLong(Long::longValue).sum();
        return UnansweredStatsResponse.builder()
                .from(filter.period().from())
                .to(filter.period().to())
                .queries(total)
                .unanswered(total - byOutcome.get(QueryOutcome.ANSWERED.name()))
                .byOutcome(byOutcome)
                .questions(questions)
                .build();
    }

    // ===================== Base de datos =====================

    @Override
    public DatabaseStatsResponse database(boolean exactRowCounts) {
        List<DatabaseStatsResponse.Table> tables = statsRepository.findTableSizes().stream()
                .map(t -> DatabaseStatsResponse.Table.builder()
                        .name(t.name())
                        .rows(exactRowCounts ? statsRepository.countRows(t.name()) : t.liveRows())
                        .deadRows(t.deadRows())
                        .totalBytes(t.totalBytes())
                        .tableBytes(t.tableBytes())
                        .indexBytes(t.indexBytes())
                        .totalSize(t.totalSize())
                        .build())
                .toList();
        PlatformStatsRepository.DatabaseSize db = statsRepository.findDatabaseSize();
        return DatabaseStatsResponse.builder()
                .database(db.name())
                .databaseBytes(db.bytes())
                .databaseSize(db.size())
                .exactRowCounts(exactRowCounts)
                .tables(tables)
                .build();
    }

    // ===================== Por área =====================

    private record AreaKey(Long organizationId, Long areaId) {
    }

    /** Valores acumulados de un área mientras se unen las consultas. */
    private static final class AreaTotals {
        long users;
        long enabledUsers;
        long activeUsers;
        long conversations;
        Double avgDurationMinutes;
        long messages;
        long userMessages;
        long queries;
        long unanswered;
        long promptTokens;
        long completionTokens;
        Double avgResponseMs;
    }

    @Override
    public List<AreaStatsResponse> areas(StatsFilter filter) {
        Map<Long, String> organizationNames = organizationNames();
        Map<AreaKey, String> areaNames = new HashMap<>();
        Map<AreaKey, AreaTotals> rows = new HashMap<>();

        // Todas las áreas del filtro aparecen, aunque no tengan uso.
        for (Area area : areasOf(filter.organizationId(), filter.areaId())) {
            AreaKey key = new AreaKey(area.getOrganization() != null ? area.getOrganization().getId() : null,
                    area.getId());
            areaNames.put(key, area.getName());
            rows.put(key, new AreaTotals());
        }

        // Si una consulta trae un área que no está en la lista (usuarios sin área, o un área
        // borrada que sigue en query_logs) se agrega su fila. El filtro de usuario no aplica acá.
        for (PlatformStatsRepository.AreaUsers u : statsRepository.countUsersByArea(filter.organizationId(),
                filter.areaId())) {
            AreaTotals t = rows.computeIfAbsent(new AreaKey(u.organizationId(), u.areaId()), k -> new AreaTotals());
            t.users = u.users();
            t.enabledUsers = u.enabled();
        }
        for (PlatformStatsRepository.AreaConversations c : statsRepository.countConversationsByArea(filter)) {
            AreaTotals t = rows.computeIfAbsent(new AreaKey(c.organizationId(), c.areaId()), k -> new AreaTotals());
            t.conversations = c.conversations();
            t.avgDurationMinutes = round(c.avgMinutes());
        }
        for (PlatformStatsRepository.AreaMessages m : statsRepository.countMessagesByArea(filter)) {
            AreaTotals t = rows.computeIfAbsent(new AreaKey(m.organizationId(), m.areaId()), k -> new AreaTotals());
            t.messages = m.messages();
            t.userMessages = m.userMessages();
            t.activeUsers = m.activeUsers();
        }
        for (QueryAggregate q : statsRepository.aggregateQueriesByArea(filter)) {
            AreaTotals t = rows.computeIfAbsent(new AreaKey(q.organizationId(), q.areaId()), k -> new AreaTotals());
            t.queries = q.queries();
            t.unanswered = q.unanswered();
            t.promptTokens = q.promptTokens();
            t.completionTokens = q.completionTokens();
            t.avgResponseMs = round(q.avgResponseMs());
        }

        List<AreaStatsResponse> result = new ArrayList<>();
        for (Map.Entry<AreaKey, AreaTotals> e : rows.entrySet()) {
            AreaKey key = e.getKey();
            AreaTotals t = e.getValue();
            result.add(AreaStatsResponse.builder()
                    .organizationId(key.organizationId())
                    .organizationName(organizationNames.get(key.organizationId()))
                    .areaId(key.areaId())
                    .areaName(key.areaId() == null ? NO_AREA
                            : Objects.requireNonNullElse(areaNames.get(key), DELETED_AREA))
                    .users(t.users).enabledUsers(t.enabledUsers).activeUsers(t.activeUsers)
                    .conversations(t.conversations).avgDurationMinutes(t.avgDurationMinutes)
                    .messages(t.messages).userMessages(t.userMessages)
                    .queries(t.queries).unanswered(t.unanswered)
                    .promptTokens(t.promptTokens).completionTokens(t.completionTokens)
                    .avgResponseMs(t.avgResponseMs)
                    .build());
        }
        result.sort(Comparator
                .comparing(AreaStatsResponse::getOrganizationId, Comparator.nullsLast(Comparator.<Long>naturalOrder()))
                .thenComparing(AreaStatsResponse::getAreaId, Comparator.nullsLast(Comparator.<Long>naturalOrder())));
        return result;
    }

    private List<Area> areasOf(Long organizationId, Long areaId) {
        if (areaId != null) {
            return areaRepository.findById(areaId).map(List::of).orElse(List.of());
        }
        if (organizationId != null) {
            return areaRepository.findByOrganizationId(organizationId);
        }
        return areaRepository.findAll();
    }

    // ===================== Por usuario =====================

    /** Valores acumulados de un usuario mientras se unen las consultas. */
    private static final class UserTotals {
        long conversations;
        long userMessages;
        long queries;
        long unanswered;
        long promptTokens;
        long completionTokens;
        Double avgResponseMs;
        LocalDateTime lastActivityAt;

        void touch(LocalDateTime at) {
            if (at != null && (lastActivityAt == null || at.isAfter(lastActivityAt))) {
                lastActivityAt = at;
            }
        }
    }

    @Override
    public List<UserStatsResponse> users(StatsFilter filter) {
        List<PlatformStatsRepository.UserRow> users = statsRepository.findUsers(filter);
        if (users.isEmpty()) {
            return List.of();
        }
        Map<Long, UserTotals> totals = new HashMap<>();
        for (PlatformStatsRepository.UserRow u : users) {
            totals.put(u.id(), new UserTotals());
        }
        for (PlatformStatsRepository.UserActivity c : statsRepository.countConversationsByUser(filter)) {
            UserTotals t = totals.get(c.userId());
            if (t != null) {
                t.conversations = c.count();
                t.touch(c.lastAt());
            }
        }
        for (PlatformStatsRepository.UserActivity m : statsRepository.countQuestionsByUser(filter)) {
            UserTotals t = totals.get(m.userId());
            if (t != null) {
                t.userMessages = m.count();
                t.touch(m.lastAt());
            }
        }
        for (QueryAggregate q : statsRepository.aggregateQueriesByUser(filter)) {
            UserTotals t = totals.get(q.userId());
            if (t != null) {
                t.queries = q.queries();
                t.unanswered = q.unanswered();
                t.promptTokens = q.promptTokens();
                t.completionTokens = q.completionTokens();
                t.avgResponseMs = round(q.avgResponseMs());
                t.touch(q.lastAt());
            }
        }

        List<UserStatsResponse> result = new ArrayList<>();
        for (PlatformStatsRepository.UserRow u : users) {
            UserTotals t = totals.get(u.id());
            result.add(UserStatsResponse.builder()
                    .userId(u.id())
                    .userName(u.userName())
                    .lastName(u.lastName())
                    .email(u.email())
                    .enabled(u.enabled())
                    .organizationId(u.organizationId())
                    .organizationName(u.organizationName())
                    .areaId(u.areaId())
                    .areaName(u.areaId() == null ? NO_AREA : u.areaName())
                    .conversations(t.conversations).userMessages(t.userMessages)
                    .queries(t.queries).unanswered(t.unanswered)
                    .promptTokens(t.promptTokens).completionTokens(t.completionTokens)
                    .avgResponseMs(t.avgResponseMs)
                    .lastActivityAt(t.lastActivityAt)
                    .build());
        }
        // Los que más usan el chat primero.
        result.sort(Comparator.comparingLong((UserStatsResponse u) -> u.getUserMessages() + u.getQueries())
                .reversed()
                .thenComparing(UserStatsResponse::getUserName, Comparator.nullsLast(Comparator.<String>naturalOrder())));
        return result;
    }

    // ===================== Métricas diarias =====================

    @Override
    public List<DailyMetricResponse> dailyMetrics(StatsFilter filter) {
        StatsPeriod period = filter.period();
        // Días del período posteriores a lo que registró el mantenimiento: se calculan en el
        // momento (el job es semanal; sin esto la última semana no aparecería).
        LocalDate recordedThrough = metricsCalculator.recordedThrough();
        LocalDate liveFrom = recordedThrough != null && !recordedThrough.isBefore(period.from())
                ? recordedThrough.plusDays(1) : period.from();

        Map<Long, String> organizationNames = organizationNames();
        Map<Long, String> areaNames = new HashMap<>();
        for (Area area : areaRepository.findAll()) {
            areaNames.put(area.getId(), area.getName());
        }

        List<DailyMetricResponse> result = new ArrayList<>();
        if (recordedThrough != null) {
            for (ConversationMetric m : metricRepository.findInPeriod(period.from(), period.to(),
                    filter.organizationId(), filter.areaId())) {
                if (m.getMetricDate().isBefore(liveFrom)) {
                    result.add(toResponse(m, true, organizationNames, areaNames));
                }
            }
        }
        if (!liveFrom.isAfter(period.to())) {
            for (ConversationMetric m : metricsCalculator.calculate(liveFrom, period.to(), filter.organizationId(),
                    filter.areaId())) {
                result.add(toResponse(m, false, organizationNames, areaNames));
            }
        }
        result.sort(Comparator.comparing(DailyMetricResponse::getDate)
                .thenComparing(DailyMetricResponse::getOrganizationId, Comparator.nullsLast(Comparator.<Long>naturalOrder()))
                .thenComparing(DailyMetricResponse::getAreaId, Comparator.nullsFirst(Comparator.<Long>naturalOrder())));
        return result;
    }

    private static DailyMetricResponse toResponse(ConversationMetric m, boolean recorded,
                                                  Map<Long, String> organizationNames, Map<Long, String> areaNames) {
        return DailyMetricResponse.builder()
                .date(m.getMetricDate())
                .organizationId(m.getOrganizationId())
                .organizationName(organizationNames.get(m.getOrganizationId()))
                .areaId(m.getAreaId())
                .areaName(m.getAreaId() == null ? NO_AREA
                        : Objects.requireNonNullElse(areaNames.get(m.getAreaId()), DELETED_AREA))
                .conversations(nz(m.getConversations()))
                .messages(nz(m.getMessages()))
                .userMessages(nz(m.getUserMessages()))
                .activeUsers(nz(m.getActiveUsers()))
                .avgConversationSeconds(round(m.getAvgConversationSeconds()))
                .queries(nz(m.getQueries()))
                .answered(nz(m.getAnswered()))
                .noContext(nz(m.getNoContext()))
                .blocked(nz(m.getBlocked()))
                .moderated(nz(m.getModerated()))
                .errors(nz(m.getErrors()))
                .promptTokens(nz(m.getPromptTokens()))
                .completionTokens(nz(m.getCompletionTokens()))
                .avgResponseMs(round(m.getAvgResponseMs()))
                .recorded(recorded)
                .build();
    }

    // ===================== Utilidades =====================

    private Map<Long, String> organizationNames() {
        Map<Long, String> names = new HashMap<>();
        for (Organization organization : organizationRepository.findAll()) {
            names.put(organization.getId(), organization.getName());
        }
        return names;
    }

    private static long nz(Long value) {
        return value != null ? value : 0L;
    }

    // Dos decimales: es para mostrar.
    static Double round(Double value) {
        return value == null ? null : Math.round(value * 100.0) / 100.0;
    }
}
