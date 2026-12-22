package com.chat.demo.dto.platform;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;

import lombok.Getter;
import lombok.Setter;

/**
 * Filtros comunes de /api/platform/stats y /api/platform/export (query params). Todos opcionales:
 * sin organizationId abarca todas las organizaciones. El período es days (últimos N días,
 * contando hoy) o from/to (fechas ISO, ambas inclusive); no las dos cosas a la vez.
 */
@Getter
@Setter
public class StatsQuery {

    private Long organizationId;

    private Long areaId;

    private Long userId;

    private Integer days;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate from;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate to;
}
