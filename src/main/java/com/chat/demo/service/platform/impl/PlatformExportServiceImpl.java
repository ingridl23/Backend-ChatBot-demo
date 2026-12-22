package com.chat.demo.service.platform.impl;

import java.io.BufferedWriter;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.springframework.stereotype.Service;

import com.chat.demo.dto.platform.AreaStatsResponse;
import com.chat.demo.dto.platform.DailyMetricResponse;
import com.chat.demo.dto.platform.StatsFilter;
import com.chat.demo.dto.platform.UserStatsResponse;
import com.chat.demo.repository.PlatformExportRepository;
import com.chat.demo.service.platform.PlatformExportService;
import com.chat.demo.service.platform.PlatformStatsService;
import com.chat.demo.service.platform.CsvWriter;

import lombok.RequiredArgsConstructor;

/**
 * Arma los CSV: las filas de conversaciones, mensajes y FAQs llegan de a una desde
 * PlatformExportRepository (se escriben a medida que llegan); métricas y estadísticas por área y
 * usuario salen de PlatformStatsService.
 */
@Service
@RequiredArgsConstructor
public class PlatformExportServiceImpl implements PlatformExportService {

    private final PlatformExportRepository exportRepository;
    private final PlatformStatsService statsService;

    private static CsvWriter csv(OutputStream out, CsvWriter.Delimiter delimiter) {
        return new CsvWriter(new BufferedWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8)), delimiter);
    }

    @Override
    public void conversations(StatsFilter filter, boolean includeArchived, CsvWriter.Delimiter delimiter,
                              OutputStream out) {
        CsvWriter csv = csv(out, delimiter);
        csv.row("conversation_id", "title", "open", "created_at", "updated_at", "duration_minutes", "messages",
                "user_id", "user_name", "organization_id", "organization", "area_id", "area", "archived");
        exportRepository.streamConversations(filter, includeArchived, c -> {
            Long duration = c.createdAt() != null && c.updatedAt() != null
                    ? Duration.between(c.createdAt(), c.updatedAt()).toMinutes() : null;
            csv.row(c.id(), c.title(), c.open(), c.createdAt(), c.updatedAt(), duration, c.messages(), c.userId(),
                    c.userName(), c.organizationId(), c.organizationName(), c.areaId(), c.areaName(), c.archived());
        });
        csv.flush();
    }

    @Override
    public void messages(StatsFilter filter, boolean includeArchived, CsvWriter.Delimiter delimiter,
                         OutputStream out) {
        CsvWriter csv = csv(out, delimiter);
        csv.row("message_id", "conversation_id", "created_at", "sender", "content", "conversation_user_id",
                "user_name", "organization_id", "organization", "area_id", "area", "archived");
        exportRepository.streamMessages(filter, includeArchived, m -> csv.row(m.id(), m.conversationId(),
                m.createdAt(), m.sender(), m.content(), m.userId(), m.userName(), m.organizationId(),
                m.organizationName(), m.areaId(), m.areaName(), m.archived()));
        csv.flush();
    }

    @Override
    public void faqs(Long organizationId, Long areaId, boolean activeOnly, CsvWriter.Delimiter delimiter,
                     OutputStream out) {
        CsvWriter csv = csv(out, delimiter);
        csv.row("faq_id", "organization_id", "organization", "area_id", "area", "question", "answer", "priority",
                "active", "created_at", "updated_at");
        exportRepository.streamFaqs(organizationId, areaId, activeOnly, f -> csv.row(f.id(), f.organizationId(),
                f.organizationName(), f.areaId(), f.areaName(), f.question(), f.answer(), f.priority(), f.active(),
                f.createdAt(), f.updatedAt()));
        csv.flush();
    }

    @Override
    public void dailyMetrics(StatsFilter filter, CsvWriter.Delimiter delimiter, OutputStream out) {
        CsvWriter csv = csv(out, delimiter);
        csv.row("date", "organization_id", "organization", "area_id", "area", "conversations", "messages",
                "user_messages", "active_users", "avg_conversation_seconds", "queries", "answered", "no_context",
                "blocked", "moderated", "errors", "prompt_tokens", "completion_tokens", "avg_response_ms",
                "recorded");
        for (DailyMetricResponse m : statsService.dailyMetrics(filter)) {
            csv.row(m.getDate(), m.getOrganizationId(), m.getOrganizationName(), m.getAreaId(), m.getAreaName(),
                    m.getConversations(), m.getMessages(), m.getUserMessages(), m.getActiveUsers(),
                    m.getAvgConversationSeconds(), m.getQueries(), m.getAnswered(), m.getNoContext(),
                    m.getBlocked(), m.getModerated(), m.getErrors(), m.getPromptTokens(), m.getCompletionTokens(),
                    m.getAvgResponseMs(), m.isRecorded());
        }
        csv.flush();
    }

    @Override
    public void areaStats(StatsFilter filter, CsvWriter.Delimiter delimiter, OutputStream out) {
        CsvWriter csv = csv(out, delimiter);
        csv.row("from", "to", "organization_id", "organization", "area_id", "area", "users", "enabled_users",
                "active_users", "conversations", "avg_duration_minutes", "messages", "user_messages", "queries",
                "unanswered", "prompt_tokens", "completion_tokens", "avg_response_ms");
        for (AreaStatsResponse a : statsService.areas(filter)) {
            csv.row(filter.period().from(), filter.period().to(), a.getOrganizationId(), a.getOrganizationName(),
                    a.getAreaId(), a.getAreaName(), a.getUsers(), a.getEnabledUsers(), a.getActiveUsers(),
                    a.getConversations(), a.getAvgDurationMinutes(), a.getMessages(), a.getUserMessages(),
                    a.getQueries(), a.getUnanswered(), a.getPromptTokens(), a.getCompletionTokens(),
                    a.getAvgResponseMs());
        }
        csv.flush();
    }

    @Override
    public void userStats(StatsFilter filter, CsvWriter.Delimiter delimiter, OutputStream out) {
        CsvWriter csv = csv(out, delimiter);
        csv.row("from", "to", "user_id", "user_name", "last_name", "email", "enabled", "organization_id",
                "organization", "area_id", "area", "conversations", "user_messages", "queries", "unanswered",
                "prompt_tokens", "completion_tokens", "avg_response_ms", "last_activity_at");
        for (UserStatsResponse u : statsService.users(filter)) {
            csv.row(filter.period().from(), filter.period().to(), u.getUserId(), u.getUserName(), u.getLastName(),
                    u.getEmail(), u.getEnabled(), u.getOrganizationId(), u.getOrganizationName(), u.getAreaId(),
                    u.getAreaName(), u.getConversations(), u.getUserMessages(), u.getQueries(), u.getUnanswered(),
                    u.getPromptTokens(), u.getCompletionTokens(), u.getAvgResponseMs(), u.getLastActivityAt());
        }
        csv.flush();
    }
}
