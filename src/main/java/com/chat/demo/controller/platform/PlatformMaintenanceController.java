package com.chat.demo.controller.platform;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.chat.demo.dto.platform.MaintenanceRunResponse;
import com.chat.demo.dto.platform.MaintenanceStatusResponse;
import com.chat.demo.exception.BadRequestException;
import com.chat.demo.security.CurrentUserProvider;
import com.chat.demo.service.platform.MaintenanceService;

import lombok.RequiredArgsConstructor;

/**
 * Mantenimiento de la base (métricas diarias, archivo, limpieza y VACUUM ANALYZE). Solo SUPER_ADMIN.
 * Corre solo una vez por semana (app.maintenance.cron); acá se puede lanzar a mano y ver el historial.
 */
@RestController
@RequestMapping("/api/platform/maintenance")
@RequiredArgsConstructor
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class PlatformMaintenanceController {

    static final int MAX_HISTORY = 100;

    private final MaintenanceService maintenanceService;
    private final CurrentUserProvider currentUserProvider;

    // Lanza una corrida en segundo plano (202); 409 si ya hay una en curso. El avance se ve en /runs/{id}.
    @PostMapping("/run")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public MaintenanceRunResponse run() {
        return maintenanceService.runNow(currentUserProvider.requireUser().getUserName());
    }

    // Configuración, próxima corrida, pendientes de archivar y última corrida.
    @GetMapping("/status")
    public MaintenanceStatusResponse status() {
        return maintenanceService.status();
    }

    @GetMapping("/runs")
    public List<MaintenanceRunResponse> history(@RequestParam(defaultValue = "20") int limit) {
        if (limit < 1 || limit > MAX_HISTORY) {
            throw new BadRequestException("limit must be between 1 and " + MAX_HISTORY);
        }
        return maintenanceService.history(limit);
    }

    @GetMapping("/runs/{id}")
    public MaintenanceRunResponse findRun(@PathVariable Long id) {
        return maintenanceService.findRun(id);
    }
}
