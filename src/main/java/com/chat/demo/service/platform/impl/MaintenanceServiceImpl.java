package com.chat.demo.service.platform.impl;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;

import com.chat.demo.config.MaintenanceProperties;
import com.chat.demo.dto.platform.MaintenanceRunResponse;
import com.chat.demo.dto.platform.MaintenanceStatusResponse;
import com.chat.demo.exception.ConflictException;
import com.chat.demo.exception.ResourceNotFoundException;
import com.chat.demo.model.MaintenanceRun;
import com.chat.demo.model.MaintenanceStatus;
import com.chat.demo.model.MaintenanceTrigger;
import com.chat.demo.repository.MaintenanceRunRepository;
import com.chat.demo.service.platform.MaintenanceService;
import com.chat.demo.service.platform.MaintenanceTasks;

import jakarta.annotation.PreDestroy;

@Service
public class MaintenanceServiceImpl implements MaintenanceService {

    private static final Logger log = LoggerFactory.getLogger(MaintenanceServiceImpl.class);

    static final int MAX_ERROR_LENGTH = 2000;

    private final MaintenanceTasks tasks;
    private final MaintenanceRunRepository runRepository;
    private final MaintenanceProperties properties;
    // Una corrida a la vez (por instancia): la programada y la manual comparten la marca.
    private final AtomicBoolean running = new AtomicBoolean(false);
    // Las corridas manuales van en un hilo propio para que POST /run responda enseguida.
    private final ExecutorService executor;

    @Autowired
    public MaintenanceServiceImpl(MaintenanceTasks tasks, MaintenanceRunRepository runRepository,
                                  MaintenanceProperties properties) {
        this(tasks, runRepository, properties, Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, "db-maintenance");
            thread.setDaemon(true);
            return thread;
        }));
    }

    MaintenanceServiceImpl(MaintenanceTasks tasks, MaintenanceRunRepository runRepository,
                           MaintenanceProperties properties, ExecutorService executor) {
        this.tasks = tasks;
        this.runRepository = runRepository;
        this.properties = properties;
        this.executor = executor;
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    /** Una corrida que quedó RUNNING es una que cortó un reinicio: se marca como fallida. */
    @EventListener(ApplicationReadyEvent.class)
    public void markInterruptedRuns() {
        for (MaintenanceRun run : runRepository.findByStatus(MaintenanceStatus.RUNNING)) {
            run.setStatus(MaintenanceStatus.FAILED);
            run.setFinishedAt(LocalDateTime.now());
            run.setErrorMessage("Interrumpida: la aplicación se reinició durante la corrida");
            runRepository.save(run);
            log.warn("Mantenimiento: la corrida {} quedó interrumpida por un reinicio", run.getId());
        }
    }

    // ===================== Disparadores =====================

    @Scheduled(cron = "${app.maintenance.cron:0 0 3 * * SUN}", zone = "${app.maintenance.zone:America/Argentina/Buenos_Aires}")
    public void scheduledRun() {
        if (!properties.enabled()) {
            return;
        }
        if (!running.compareAndSet(false, true)) {
            log.warn("Mantenimiento programado salteado: ya hay una corrida en curso");
            return;
        }
        try {
            execute(start(MaintenanceTrigger.SCHEDULED, null));
        } finally {
            running.set(false);
        }
    }

    @Override
    public MaintenanceRunResponse runNow(String requestedBy) {
        if (!running.compareAndSet(false, true)) {
            throw new ConflictException("A maintenance run is already in progress");
        }
        MaintenanceRun run;
        try {
            run = start(MaintenanceTrigger.MANUAL, requestedBy);
            executor.execute(() -> {
                try {
                    execute(run);
                } finally {
                    running.set(false);
                }
            });
        } catch (RuntimeException e) {
            running.set(false);
            throw e;
        }
        return toResponse(run);
    }

    private MaintenanceRun start(MaintenanceTrigger trigger, String requestedBy) {
        LocalDateTime now = LocalDateTime.now();
        return runRepository.save(MaintenanceRun.builder()
                .triggerType(trigger)
                .triggeredBy(requestedBy)
                .status(MaintenanceStatus.RUNNING)
                .startedAt(now)
                .archiveCutoff(now.minusDays(properties.archiveAfterDays()))
                .purgeCutoff(now.minusDays(properties.archiveRetentionDays()))
                .build());
    }

    // ===================== Corrida =====================

    /**
     * Pasos en orden; cada resultado se guarda apenas termina (el panel ve el avance). Si las
     * métricas fallan no se archiva ni se borra nada: esos días quedarían sin estadísticas.
     */
    void execute(MaintenanceRun run) {
        log.info("Mantenimiento {} iniciado ({})", run.getId(), run.getTriggerType());
        try {
            MaintenanceTasks.MetricsResult metrics = tasks.recordDailyMetrics(LocalDate.now());
            if (metrics != null) {
                run.setMetricsFrom(metrics.from());
                run.setMetricsTo(metrics.to());
                run.setMetricDays(metrics.days());
            } else {
                run.setMetricDays(0);
            }
            runRepository.save(run);

            MaintenanceTasks.ArchiveResult archived =
                    tasks.archiveConversations(run.getArchiveCutoff(), properties.batchSize());
            run.setConversationsArchived(archived.conversations());
            run.setMessagesArchived(archived.messages());
            runRepository.save(run);

            MaintenanceTasks.PurgeResult purged = tasks.purge(run.getPurgeCutoff(),
                    run.getStartedAt().minusDays(properties.queryLogRetentionDays()));
            run.setArchivedConversationsPurged(purged.conversations());
            run.setArchivedMessagesPurged(purged.messages());
            run.setQueryLogsPurged(purged.queryLogs());
            runRepository.save(run);
        } catch (RuntimeException e) {
            log.error("Mantenimiento {} falló: {}", run.getId(), e.getMessage(), e);
            finish(run, MaintenanceStatus.FAILED, truncate(e.getMessage()));
            return;
        }

        boolean vacuumOk = tasks.vacuumAnalyze();
        run.setVacuumOk(vacuumOk);
        finish(run, vacuumOk ? MaintenanceStatus.SUCCESS : MaintenanceStatus.PARTIAL,
                vacuumOk ? null : "VACUUM ANALYZE failed for at least one table (see the application log)");
        log.info("Mantenimiento {} terminado: {}", run.getId(), run.getStatus());
    }

    private void finish(MaintenanceRun run, MaintenanceStatus status, String error) {
        run.setStatus(status);
        run.setErrorMessage(error);
        run.setFinishedAt(LocalDateTime.now());
        try {
            runRepository.save(run);
        } catch (RuntimeException e) {
            log.error("Mantenimiento {}: no se pudo guardar el estado final {}: {}", run.getId(), status,
                    e.getMessage());
        }
    }

    private static String truncate(String message) {
        if (message == null) {
            return "Unexpected error";
        }
        return message.length() <= MAX_ERROR_LENGTH ? message : message.substring(0, MAX_ERROR_LENGTH);
    }

    // ===================== Consultas =====================

    @Override
    public MaintenanceStatusResponse status() {
        LocalDateTime archiveCutoff = LocalDateTime.now().minusDays(properties.archiveAfterDays());
        return MaintenanceStatusResponse.builder()
                .enabled(properties.enabled())
                .running(running.get())
                .cron(properties.cron())
                .zone(properties.zone())
                .nextRunAt(nextRun())
                .archiveAfterDays(properties.archiveAfterDays())
                .archiveRetentionDays(properties.archiveRetentionDays())
                .queryLogRetentionDays(properties.queryLogRetentionDays())
                .conversationsPendingArchive(tasks.conversationsCreatedBefore(archiveCutoff))
                .archivedConversations(tasks.archivedConversations())
                .archivedMessages(tasks.archivedMessages())
                .metricsRecordedThrough(tasks.metricsRecordedThrough())
                .lastRun(runRepository.findFirstByOrderByStartedAtDescIdDesc().map(MaintenanceServiceImpl::toResponse)
                        .orElse(null))
                .build();
    }

    private java.time.OffsetDateTime nextRun() {
        if (!properties.enabled()) {
            return null;
        }
        try {
            ZonedDateTime next = CronExpression.parse(properties.cron())
                    .next(ZonedDateTime.now(ZoneId.of(properties.zone())));
            return next != null ? next.toOffsetDateTime() : null;
        } catch (RuntimeException e) {
            log.warn("app.maintenance.cron/zone inválidos: {}", e.getMessage());
            return null;
        }
    }

    @Override
    public List<MaintenanceRunResponse> history(int limit) {
        return runRepository.findAllByOrderByStartedAtDescIdDesc(PageRequest.of(0, limit)).stream()
                .map(MaintenanceServiceImpl::toResponse)
                .toList();
    }

    @Override
    public MaintenanceRunResponse findRun(Long id) {
        return runRepository.findById(id)
                .map(MaintenanceServiceImpl::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException("Maintenance run not found"));
    }

    static MaintenanceRunResponse toResponse(MaintenanceRun run) {
        Long duration = run.getStartedAt() != null && run.getFinishedAt() != null
                ? Duration.between(run.getStartedAt(), run.getFinishedAt()).toMillis() : null;
        return MaintenanceRunResponse.builder()
                .id(run.getId())
                .triggerType(run.getTriggerType() != null ? run.getTriggerType().name() : null)
                .triggeredBy(run.getTriggeredBy())
                .status(run.getStatus() != null ? run.getStatus().name() : null)
                .startedAt(run.getStartedAt())
                .finishedAt(run.getFinishedAt())
                .durationMs(duration)
                .metricDays(run.getMetricDays())
                .metricsFrom(run.getMetricsFrom())
                .metricsTo(run.getMetricsTo())
                .conversationsArchived(run.getConversationsArchived())
                .messagesArchived(run.getMessagesArchived())
                .archivedConversationsPurged(run.getArchivedConversationsPurged())
                .archivedMessagesPurged(run.getArchivedMessagesPurged())
                .queryLogsPurged(run.getQueryLogsPurged())
                .vacuumOk(run.getVacuumOk())
                .archiveCutoff(run.getArchiveCutoff())
                .purgeCutoff(run.getPurgeCutoff())
                .errorMessage(run.getErrorMessage())
                .build();
    }
}
