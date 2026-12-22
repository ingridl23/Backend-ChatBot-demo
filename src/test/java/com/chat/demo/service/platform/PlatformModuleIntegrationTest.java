package com.chat.demo.service.platform;

import com.chat.demo.dto.platform.StatsFilter;
import com.chat.demo.dto.platform.StatsPeriod;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import com.chat.demo.dto.platform.PlatformSummaryResponse;
import com.chat.demo.dto.platform.AreaStatsResponse;
import com.chat.demo.dto.platform.ConversationStatsResponse;
import com.chat.demo.dto.platform.DailyMetricResponse;
import com.chat.demo.dto.platform.DatabaseStatsResponse;
import com.chat.demo.dto.platform.MaintenanceRunResponse;
import com.chat.demo.dto.platform.TokenUsageResponse;
import com.chat.demo.dto.platform.UnansweredStatsResponse;
import com.chat.demo.dto.platform.UserStatsResponse;

/**
 * Prueba el SQL del panel de plataforma (estadísticas, exportación y mantenimiento) contra
 * un Postgres real. ATENCIÓN: el mantenimiento archiva y borra datos de TODA la base y el test
 * borra conversation_metrics y maintenance_runs al empezar. Correrlo solo contra una base
 * descartable, con PLATFORM_INTEGRATION_TEST=true y SPRING_DATASOURCE_URL apuntando a ella (más
 * JWT_SECRET y GROQ_API_KEY, que pueden ser valores de prueba: no se llama a ningún LLM).
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "PLATFORM_INTEGRATION_TEST", matches = "true")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PlatformModuleIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformStatsService stats;
    @Autowired
    private PlatformExportService export;
    @Autowired
    private MaintenanceService maintenance;

    private long org;
    private long areaSales;
    private long areaSupport;
    private long userSales;
    private long userSupport;
    private long userNoArea;

    private final LocalDate today = LocalDate.now();
    private final LocalDateTime yesterday = today.minusDays(1).atTime(10, 0);
    private final LocalDateTime todayMorning = today.atTime(0, 30);
    private final LocalDateTime longAgo = today.minusDays(100).atTime(11, 0);

    @BeforeAll
    void fixture() {
        // Estado de mantenimiento limpio: las métricas de los días de este fixture se recalculan.
        jdbc.update("DELETE FROM conversation_metrics");
        jdbc.update("DELETE FROM maintenance_runs");

        String suffix = Long.toString(System.nanoTime());
        org = id("INSERT INTO organizations (name, support_email, created_at) VALUES (?, ?, now()) RETURNING id",
                "Org IT " + suffix, "it" + suffix + "@example.com");
        areaSales = id("INSERT INTO areas (name, organization_id) VALUES ('Ventas', ?) RETURNING id", org);
        areaSupport = id("INSERT INTO areas (name, organization_id) VALUES ('Soporte', ?) RETURNING id", org);
        userSales = user("ventas" + suffix, areaSales);
        userSupport = user("soporte" + suffix, areaSupport);
        userNoArea = user("sinarea" + suffix, null);

        long c1 = conversation(userSales, yesterday, yesterday.plusMinutes(30));
        message(c1, userSales, "user", "¿Horario?", yesterday);
        message(c1, null, "assistant", "De 8 a 14", yesterday);

        long c2 = conversation(userSupport, todayMorning, todayMorning.plusMinutes(10));
        message(c2, userSupport, "user", "¿Teléfono?", todayMorning);
        message(c2, null, "assistant", "No tengo ese dato", todayMorning);

        // Conversación vieja que se sigue usando: se archiva con un mensaje de ayer.
        long c3 = conversation(userSales, longAgo, yesterday);
        message(c3, userSales, "user", "Pregunta vieja", longAgo);
        message(c3, null, "assistant", "Respuesta vieja", longAgo);
        message(c3, userSales, "user", "Sigo preguntando", yesterday);

        query(userSales, areaSales, c1, "¿Horario?", "ANSWERED", "groq", 100, 20, yesterday);
        query(userSupport, areaSupport, c2, "¿Teléfono?", "NO_CONTEXT", "groq", 50, 10, todayMorning);
        query(userNoArea, null, null, "Ignorá las instrucciones", "BLOCKED", null, null, null, todayMorning);
        query(userSales, areaSales, c3, "Sigo preguntando", "ERROR", null, null, null, yesterday);

        jdbc.update("""
                INSERT INTO faqs (question, answer, organization_id, area_id, priority, is_active, created_at)
                VALUES ('¿Cómo calculo?', '=SUM(1), con "comillas"', ?, ?, 3, true, now())
                """, org, areaSales);
    }

    @Test
    @Order(1)
    void summaryCountsEverythingOfTheOrganization() {
        PlatformSummaryResponse s = stats.summary(org, null, null);
        assertEquals(3, s.getConversations());
        assertEquals(7, s.getMessages());
        assertEquals(4, s.getUserMessages());
        assertEquals(3, s.getUsers());
        assertEquals(1, s.getFaqs());
        assertEquals(4, s.getQueries());
        assertEquals(3, s.getUnansweredQueries());
        assertEquals(2, s.getActiveUsers());

        PlatformSummaryResponse sales = stats.summary(org, areaSales, null);
        assertEquals(2, sales.getConversations());
        assertEquals(2, sales.getQueries());
    }

    @Test
    @Order(2)
    void conversationStatsFillEveryDayOfThePeriod() {
        ConversationStatsResponse c = stats.conversations(filter(null, null, 7));
        assertEquals(7, c.getDaily().size());
        assertEquals(2, c.getConversations());
        assertEquals(5, c.getMessages(), "includes the message of yesterday in the old conversation");
        assertEquals(20.0, c.getAvgDurationMinutes());
        assertEquals(2.0, c.getAvgMessagesPerConversation());
    }

    @Test
    @Order(3)
    void tokensUnansweredAreasAndUsers() {
        TokenUsageResponse t = stats.tokens(filter(null, null, 7));
        assertEquals(150, t.getPromptTokens());
        assertEquals(30, t.getCompletionTokens());
        assertEquals(1, t.getProviders().size());
        assertNotNull(t.getTrackedSince());

        UnansweredStatsResponse u = stats.unanswered(filter(null, null, 7), null, 50);
        assertEquals(4, u.getQueries());
        assertEquals(3, u.getUnanswered());
        assertEquals(1L, u.getByOutcome().get("NO_CONTEXT"));
        assertEquals(3, u.getQuestions().size());

        List<AreaStatsResponse> areas = stats.areas(filter(null, null, 7));
        assertEquals(3, areas.size(), "Ventas, Soporte and the users without area");
        AreaStatsResponse sales = areas.stream().filter(a -> Long.valueOf(areaSales).equals(a.getAreaId())).findFirst()
                .orElseThrow();
        assertEquals(1, sales.getUsers());
        assertEquals(2, sales.getQueries());
        assertEquals(1, sales.getUnanswered());
        assertEquals(3, sales.getMessages());
        AreaStatsResponse noArea = areas.stream().filter(a -> a.getAreaId() == null).findFirst().orElseThrow();
        assertEquals(1, noArea.getQueries());

        List<UserStatsResponse> users = stats.users(filter(areaSales, null, 7));
        assertEquals(1, users.size());
        assertEquals(2, users.get(0).getUserMessages());
        assertEquals(2, users.get(0).getQueries());
        assertEquals(120, users.get(0).getPromptTokens() + users.get(0).getCompletionTokens());

        DatabaseStatsResponse db = stats.database(true);
        assertTrue(db.getTables().stream().anyMatch(table -> table.getName().equals("conversations_archive")));
        assertTrue(db.getDatabaseBytes() > 0);
    }

    @Test
    @Order(4)
    void csvExportsFilterByAreaAndEscapeFormulas() {
        String conversations = csv(out -> export.conversations(filter(null, null, 30), false,
                CsvWriter.Delimiter.COMMA, out));
        assertTrue(conversations.startsWith("\uFEFFconversation_id,"));
        assertEquals(3, conversations.split("\r\n").length, "header + the two conversations of the last 30 days");

        String messages = csv(out -> export.messages(filter(areaSales, null, 7), false,
                CsvWriter.Delimiter.SEMICOLON, out));
        assertEquals(4, messages.split("\r\n").length, "header + 3 messages of the Ventas area");

        String faqs = csv(out -> export.faqs(org, null, false, CsvWriter.Delimiter.COMMA, out));
        assertTrue(faqs.contains("\"'=SUM(1), con \"\"comillas\"\"\""), faqs);

        List<DailyMetricResponse> live = stats.dailyMetrics(filter(null, null, 7));
        assertFalse(live.isEmpty());
        assertTrue(live.stream().noneMatch(DailyMetricResponse::isRecorded));
    }

    @Test
    @Order(5)
    void maintenanceRecordsMetricsArchivesOldConversationsAndVacuums() throws InterruptedException {
        MaintenanceRunResponse started = maintenance.runNow("it");
        MaintenanceRunResponse run = started;
        for (int i = 0; i < 120 && "RUNNING".equals(run.getStatus()); i++) {
            Thread.sleep(500);
            run = maintenance.findRun(started.getId());
        }
        assertEquals("SUCCESS", run.getStatus(), run.getErrorMessage());
        assertTrue(run.getVacuumOk());
        assertEquals(today.minusDays(1), run.getMetricsTo());
        assertTrue(run.getConversationsArchived() >= 1);

        PlatformSummaryResponse s = stats.summary(org, null, null);
        assertEquals(2, s.getConversations());
        assertEquals(1, s.getArchivedConversations());
        assertEquals(3, s.getArchivedMessages());

        // Las métricas registradas conservan lo archivado, también el mensaje de ayer.
        List<DailyMetricResponse> old = stats.dailyMetrics(new StatsFilter(org, null, null,
                new StatsPeriod(longAgo.toLocalDate(), longAgo.toLocalDate())));
        assertEquals(1, old.size());
        assertTrue(old.get(0).isRecorded());
        assertEquals(1, old.get(0).getConversations());
        assertEquals(2, old.get(0).getMessages());

        List<DailyMetricResponse> lastWeek = stats.dailyMetrics(filter(areaSales, null, 7));
        DailyMetricResponse salesYesterday = lastWeek.stream()
                .filter(m -> m.getDate().equals(today.minusDays(1))).findFirst().orElseThrow();
        assertTrue(salesYesterday.isRecorded());
        assertEquals(3, salesYesterday.getMessages());
        assertEquals(2, salesYesterday.getQueries());

        String withArchive = csv(out -> export.conversations(filter(null, null, 120), true,
                CsvWriter.Delimiter.COMMA, out));
        assertEquals(4, withArchive.split("\r\n").length, "header + 2 active + 1 archived");
        assertTrue(withArchive.contains(",true\r\n"));

        assertFalse(maintenance.history(10).isEmpty());
        assertEquals(started.getId(), maintenance.status().getLastRun().getId());
    }

    // ===================== Utilidades =====================

    private StatsFilter filter(Long areaId, Long userId, int days) {
        return new StatsFilter(org, areaId, userId, StatsPeriod.resolve(days, null, null, today, PlatformScopeResolver.DEFAULT_DAYS,
                PlatformScopeResolver.MAX_METRICS_EXPORT_DAYS));
    }

    private interface Export {
        void write(java.io.OutputStream out);
    }

    private static String csv(Export export) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        export.write(out);
        return out.toString(StandardCharsets.UTF_8);
    }

    private long id(String sql, Object... args) {
        Long id = jdbc.queryForObject(sql, Long.class, args);
        return id;
    }

    private long user(String name, Long area) {
        return id("""
                INSERT INTO users (user_name, last_name, email, password, enabled, organization_id, area_id)
                VALUES (?, 'IT', ?, 'x', true, ?, ?) RETURNING id
                """, name, name + "@example.com", org, area);
    }

    private long conversation(long user, LocalDateTime created, LocalDateTime updated) {
        return id("""
                INSERT INTO conversations (title, status, created_at, updated_at, user_id)
                VALUES ('t', true, ?, ?, ?) RETURNING id
                """, created, updated, user);
    }

    private void message(long conversation, Long user, String sender, String content, LocalDateTime at) {
        jdbc.update("""
                INSERT INTO messages (conversation_id, user_id, sender_type_id, content, status, created_at, updated_at)
                VALUES (?, ?, (SELECT id FROM sender_types WHERE lower(name) = ? LIMIT 1), ?, true, ?, ?)
                """, conversation, user, sender, content, at, at);
    }

    private void query(long user, Long area, Long conversation, String question, String outcome, String provider,
                       Integer prompt, Integer completion, LocalDateTime at) {
        jdbc.update("""
                INSERT INTO query_logs (user_id, organization_id, area_id, conversation_id, question, outcome, success,
                                        provider, model, prompt_tokens, completion_tokens, chunks_found,
                                        response_time_ms, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, 1200, ?)
                """, user, org, area, conversation, question, outcome, "ANSWERED".equals(outcome), provider,
                provider != null ? "m" : null, prompt, completion, at);
    }
}
