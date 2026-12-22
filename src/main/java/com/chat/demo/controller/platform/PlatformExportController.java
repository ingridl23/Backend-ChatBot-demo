package com.chat.demo.controller.platform;

import java.time.LocalDate;
import java.util.function.Consumer;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import com.chat.demo.dto.platform.StatsQuery;
import com.chat.demo.service.platform.PlatformExportService;
import com.chat.demo.service.platform.PlatformScopeResolver;
import com.chat.demo.service.platform.CsvWriter;
import com.chat.demo.dto.platform.StatsFilter;

import lombok.RequiredArgsConstructor;

/**
 * Exportaciones CSV del panel de Sistemas. Solo SUPER_ADMIN. Mismos filtros que /api/platform/stats
 * (organizationId, areaId, userId, days o from/to; por defecto los últimos 30 días) más
 * delimiter=COMMA (por defecto) o SEMICOLON (Excel en español). Los filtros se validan antes de
 * empezar a escribir: un error responde 400/404 en JSON, no un CSV a medias.
 */
@RestController
@RequestMapping("/api/platform/export")
@RequiredArgsConstructor
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class PlatformExportController {

    static final MediaType TEXT_CSV = new MediaType("text", "csv", java.nio.charset.StandardCharsets.UTF_8);

    private final PlatformExportService exportService;
    private final PlatformScopeResolver scopeResolver;

    // includeArchived=true suma las conversaciones archivadas por el mantenimiento.
    @GetMapping("/conversations")
    public ResponseEntity<StreamingResponseBody> conversations(@ModelAttribute StatsQuery query,
            @RequestParam(defaultValue = "false") boolean includeArchived,
            @RequestParam(defaultValue = "COMMA") CsvWriter.Delimiter delimiter) {
        StatsFilter filter = scopeResolver.resolveAndValidate(query, PlatformScopeResolver.MAX_EXPORT_DAYS);
        return csv("conversaciones", filter, out -> exportService.conversations(filter, includeArchived, delimiter, out));
    }

    @GetMapping("/messages")
    public ResponseEntity<StreamingResponseBody> messages(@ModelAttribute StatsQuery query,
            @RequestParam(defaultValue = "false") boolean includeArchived,
            @RequestParam(defaultValue = "COMMA") CsvWriter.Delimiter delimiter) {
        StatsFilter filter = scopeResolver.resolveAndValidate(query, PlatformScopeResolver.MAX_EXPORT_DAYS);
        return csv("mensajes", filter, out -> exportService.messages(filter, includeArchived, delimiter, out));
    }

    // FAQs actuales (sin período ni usuario).
    @GetMapping("/faqs")
    public ResponseEntity<StreamingResponseBody> faqs(@RequestParam(required = false) Long organizationId,
            @RequestParam(required = false) Long areaId,
            @RequestParam(defaultValue = "false") boolean activeOnly,
            @RequestParam(defaultValue = "COMMA") CsvWriter.Delimiter delimiter) {
        scopeResolver.validate(organizationId, areaId, null);
        return csv("faqs", null, out -> exportService.faqs(organizationId, areaId, activeOnly, delimiter, out));
    }

    // Resumen diario de uso por organización y área.
    @GetMapping("/daily-metrics")
    public ResponseEntity<StreamingResponseBody> dailyMetrics(@ModelAttribute StatsQuery query,
            @RequestParam(defaultValue = "COMMA") CsvWriter.Delimiter delimiter) {
        StatsFilter filter = scopeResolver.resolveAndValidate(query, PlatformScopeResolver.MAX_METRICS_EXPORT_DAYS);
        return csv("metricas-diarias", filter, out -> exportService.dailyMetrics(filter, delimiter, out));
    }

    @GetMapping("/areas")
    public ResponseEntity<StreamingResponseBody> areas(@ModelAttribute StatsQuery query,
            @RequestParam(defaultValue = "COMMA") CsvWriter.Delimiter delimiter) {
        StatsFilter filter = scopeResolver.resolveAndValidate(query, PlatformScopeResolver.MAX_STATS_DAYS);
        return csv("estadisticas-areas", filter, out -> exportService.areaStats(filter, delimiter, out));
    }

    @GetMapping("/users")
    public ResponseEntity<StreamingResponseBody> users(@ModelAttribute StatsQuery query,
            @RequestParam(defaultValue = "COMMA") CsvWriter.Delimiter delimiter) {
        StatsFilter filter = scopeResolver.resolveAndValidate(query, PlatformScopeResolver.MAX_STATS_DAYS);
        return csv("estadisticas-usuarios", filter, out -> exportService.userStats(filter, delimiter, out));
    }

    // Nombre del archivo: <tipo>_<desde>_<hasta>.csv (o <tipo>_<hoy>.csv sin período).
    private static ResponseEntity<StreamingResponseBody> csv(String name, StatsFilter filter,
                                                             Consumer<java.io.OutputStream> writer) {
        String fileName = filter != null
                ? name + "_" + filter.period().from() + "_" + filter.period().to() + ".csv"
                : name + "_" + LocalDate.now() + ".csv";
        StreamingResponseBody body = writer::accept;
        return ResponseEntity.ok()
                .contentType(TEXT_CSV)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(fileName).build().toString())
                .body(body);
    }
}
