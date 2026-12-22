package com.chat.demo.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Mantenimiento automático de la base ({@code app.maintenance.*}), ver MaintenanceService.
 *
 * @param enabled               false = el job programado no corre (el manual sí).
 * @param cron                  expresión cron de Spring (segundo minuto hora día mes día-semana).
 * @param zone                  zona horaria del cron.
 * @param archiveAfterDays      se archivan las conversaciones creadas hace más de estos días.
 * @param archiveRetentionDays  se borran del archivo las conversaciones creadas hace más de estos días.
 * @param queryLogRetentionDays se borran de query_logs las consultas de hace más de estos días (las
 *                              métricas diarias ya las resumieron).
 * @param batchSize             conversaciones archivadas por transacción.
 */
@ConfigurationProperties(prefix = "app.maintenance")
public record MaintenanceProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("0 0 3 * * SUN") String cron,
        @DefaultValue("America/Argentina/Buenos_Aires") String zone,
        @DefaultValue("90") int archiveAfterDays,
        @DefaultValue("365") int archiveRetentionDays,
        @DefaultValue("365") int queryLogRetentionDays,
        @DefaultValue("500") int batchSize) {

    public MaintenanceProperties {
        if (archiveAfterDays < 1 || archiveRetentionDays < archiveAfterDays || queryLogRetentionDays < 1
                || batchSize < 1) {
            throw new IllegalArgumentException("app.maintenance: archive-after-days >= 1, archive-retention-days >= "
                    + "archive-after-days, query-log-retention-days >= 1 and batch-size >= 1 are required");
        }
    }
}
