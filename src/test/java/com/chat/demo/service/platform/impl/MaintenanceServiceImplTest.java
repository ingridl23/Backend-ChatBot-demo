package com.chat.demo.service.platform.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.chat.demo.config.MaintenanceProperties;
import com.chat.demo.exception.ConflictException;
import com.chat.demo.model.MaintenanceRun;
import com.chat.demo.model.MaintenanceStatus;
import com.chat.demo.repository.MaintenanceRunRepository;
import com.chat.demo.service.platform.MaintenanceTasks;

class MaintenanceServiceImplTest {

    private final MaintenanceTasks tasks = mock(MaintenanceTasks.class);
    private final MaintenanceRunRepository runs = mock(MaintenanceRunRepository.class);
    private final MaintenanceProperties properties =
            new MaintenanceProperties(true, "0 0 3 * * SUN", "America/Argentina/Buenos_Aires", 90, 365, 365, 500);
    // Guarda las tareas en lugar de correrlas: el test decide cuándo.
    private final List<Runnable> queued = new ArrayList<>();
    private MaintenanceServiceImpl service;

    @BeforeEach
    void setUp() {
        ExecutorService executor = mock(ExecutorService.class);
        org.mockito.Mockito.doAnswer(inv -> queued.add(inv.getArgument(0))).when(executor).execute(any());
        when(runs.save(any())).thenAnswer(inv -> {
            MaintenanceRun run = inv.getArgument(0);
            if (run.getId() == null) {
                run.setId(1L);
            }
            return run;
        });
        when(tasks.recordDailyMetrics(any()))
                .thenReturn(new MaintenanceTasks.MetricsResult(LocalDate.of(2026, 12, 14), LocalDate.of(2026, 12, 20), 7, 9));
        when(tasks.archiveConversations(any(), anyInt())).thenReturn(new MaintenanceTasks.ArchiveResult(3, 12));
        when(tasks.purge(any(), any())).thenReturn(new MaintenanceTasks.PurgeResult(1, 4, 20));
        when(tasks.vacuumAnalyze()).thenReturn(true);
        service = new MaintenanceServiceImpl(tasks, runs, properties, executor);
    }

    private MaintenanceRun runQueued() {
        assertEquals("RUNNING", service.runNow("admin").getStatus());
        queued.remove(0).run();
        org.mockito.ArgumentCaptor<MaintenanceRun> saved = org.mockito.ArgumentCaptor.forClass(MaintenanceRun.class);
        verify(runs, org.mockito.Mockito.atLeastOnce()).save(saved.capture());
        return saved.getValue();
    }

    @Test
    void manualRunExecutesEveryStepAndEndsInSuccess() {
        MaintenanceRun run = runQueued();

        assertEquals(MaintenanceStatus.SUCCESS, run.getStatus());
        assertEquals("admin", run.getTriggeredBy());
        assertEquals(7, run.getMetricDays());
        assertEquals(3L, run.getConversationsArchived());
        assertEquals(12L, run.getMessagesArchived());
        assertEquals(20L, run.getQueryLogsPurged());
        assertEquals(Boolean.TRUE, run.getVacuumOk());
        assertEquals(run.getStartedAt().minusDays(90), run.getArchiveCutoff());
    }

    @Test
    void ifMetricsFailNothingIsArchivedOrDeleted() {
        when(tasks.recordDailyMetrics(any())).thenThrow(new IllegalStateException("boom"));

        MaintenanceRun run = runQueued();

        assertEquals(MaintenanceStatus.FAILED, run.getStatus());
        assertEquals("boom", run.getErrorMessage());
        verify(tasks, never()).archiveConversations(any(), anyInt());
        verify(tasks, never()).purge(any(), any());
        verify(tasks, never()).vacuumAnalyze();
    }

    @Test
    void aFailedVacuumLeavesTheRunPartial() {
        when(tasks.vacuumAnalyze()).thenReturn(false);

        assertEquals(MaintenanceStatus.PARTIAL, runQueued().getStatus());
    }

    @Test
    void onlyOneRunAtATime() {
        service.runNow("admin");

        assertThrows(ConflictException.class, () -> service.runNow("otro"));
        // La programada se saltea en lugar de fallar.
        service.scheduledRun();
        verify(tasks, never()).recordDailyMetrics(any());

        queued.remove(0).run();
        service.runNow("otro");
    }

    @Test
    void runsLeftRunningByARestartAreMarkedFailed() {
        MaintenanceRun stale = MaintenanceRun.builder().id(5L).status(MaintenanceStatus.RUNNING).build();
        when(runs.findByStatus(MaintenanceStatus.RUNNING)).thenReturn(List.of(stale));

        service.markInterruptedRuns();

        assertEquals(MaintenanceStatus.FAILED, stale.getStatus());
        verify(runs).save(stale);
    }
}
