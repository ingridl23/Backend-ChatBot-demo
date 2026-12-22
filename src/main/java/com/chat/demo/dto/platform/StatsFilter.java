package com.chat.demo.dto.platform;

/**
 * Alcance ya validado de una consulta del panel: organización, área y usuario opcionales (null =
 * sin filtrar) y el período.
 */
public record StatsFilter(Long organizationId, Long areaId, Long userId, StatsPeriod period) {
}
