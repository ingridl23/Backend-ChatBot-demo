package com.chat.demo.service.platform;

import java.util.List;

import com.chat.demo.dto.platform.MaintenanceRunResponse;
import com.chat.demo.dto.platform.MaintenanceStatusResponse;

/**
 * Mantenimiento de la base: semanal (app.maintenance.cron) o manual desde el panel. Cada corrida,
 * en orden:
 * <ol>
 *   <li>Registra en conversation_metrics los días completos que todavía no tenían métricas.</li>
 *   <li>Archiva (conversations_archive / messages_archive) y borra de las tablas activas las
 *       conversaciones creadas hace más de app.maintenance.archive-after-days.</li>
 *   <li>Borra del archivo lo creado hace más de archive-retention-days y de query_logs lo de hace
 *       más de query-log-retention-days.</li>
 *   <li>VACUUM ANALYZE de las tablas tocadas.</li>
 * </ol>
 * Si fallan las métricas no se archiva nada (se perderían de las estadísticas). Una sola corrida a
 * la vez por instancia.
 */
public interface MaintenanceService {

    /** Inicia una corrida en segundo plano; 409 si ya hay una en curso. */
    MaintenanceRunResponse runNow(String requestedBy);

    MaintenanceStatusResponse status();

    List<MaintenanceRunResponse> history(int limit);

    MaintenanceRunResponse findRun(Long id);
}
