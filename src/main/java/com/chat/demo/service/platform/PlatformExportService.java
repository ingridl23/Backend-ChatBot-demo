package com.chat.demo.service.platform;

import com.chat.demo.dto.platform.StatsFilter;

import java.io.OutputStream;

/**
 * Exportaciones CSV del panel de Sistemas (/api/platform/export). Escriben directo en la respuesta
 * (sin armar el archivo en memoria): los filtros se validan antes de empezar a escribir.
 */
public interface PlatformExportService {

    /** Conversaciones creadas en el período; includeArchived suma las de conversations_archive. */
    void conversations(StatsFilter filter, boolean includeArchived, CsvWriter.Delimiter delimiter, OutputStream out);

    /** Mensajes creados en el período (de las conversaciones del filtro). */
    void messages(StatsFilter filter, boolean includeArchived, CsvWriter.Delimiter delimiter, OutputStream out);

    /** FAQs actuales (sin período). */
    void faqs(Long organizationId, Long areaId, boolean activeOnly, CsvWriter.Delimiter delimiter, OutputStream out);

    /** Resumen diario de uso por organización y área (conversation_metrics + días sin registrar). */
    void dailyMetrics(StatsFilter filter, CsvWriter.Delimiter delimiter, OutputStream out);

    void areaStats(StatsFilter filter, CsvWriter.Delimiter delimiter, OutputStream out);

    void userStats(StatsFilter filter, CsvWriter.Delimiter delimiter, OutputStream out);
}
