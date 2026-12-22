package com.chat.demo.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.chat.demo.model.MaintenanceRun;
import com.chat.demo.model.MaintenanceStatus;

public interface MaintenanceRunRepository extends JpaRepository<MaintenanceRun, Long> {

    List<MaintenanceRun> findAllByOrderByStartedAtDescIdDesc(Pageable pageable);

    Optional<MaintenanceRun> findFirstByOrderByStartedAtDescIdDesc();

    List<MaintenanceRun> findByStatus(MaintenanceStatus status);

    // Último día de métricas que registró alguna corrida (aunque esos días no tuvieran uso).
    @Query("SELECT max(r.metricsTo) FROM MaintenanceRun r")
    LocalDate findLastMetricsTo();
}
