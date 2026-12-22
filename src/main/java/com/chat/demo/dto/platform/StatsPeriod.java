package com.chat.demo.dto.platform;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

import com.chat.demo.exception.BadRequestException;

/**
 * Rango de días [from, to], ambos inclusive. En SQL se usa como
 * {@code created_at >= fromTime() AND created_at < toTimeExclusive()}.
 */
public record StatsPeriod(LocalDate from, LocalDate to) {

    /**
     * days = últimos N días contando hoy (7 = hoy y los 6 anteriores); o from/to (si falta to es
     * hoy; si falta from, defaultDays hacia atrás desde to). No se pueden mandar las dos formas.
     */
    public static StatsPeriod resolve(Integer days, LocalDate from, LocalDate to, LocalDate today,
                                      int defaultDays, int maxDays) {
        if (from != null || to != null) {
            if (days != null) {
                throw new BadRequestException("Use either days or from/to, not both");
            }
            LocalDate end = to != null ? to : today;
            LocalDate start = from != null ? from : end.minusDays(defaultDays - 1L);
            if (start.isAfter(end)) {
                throw new BadRequestException("from must be on or before to");
            }
            if (ChronoUnit.DAYS.between(start, end) + 1 > maxDays) {
                throw new BadRequestException("The period cannot be longer than " + maxDays + " days");
            }
            return new StatsPeriod(start, end);
        }
        int count = days != null ? days : defaultDays;
        if (count < 1 || count > maxDays) {
            throw new BadRequestException("days must be between 1 and " + maxDays);
        }
        return new StatsPeriod(today.minusDays(count - 1L), today);
    }

    public LocalDateTime fromTime() {
        return from.atStartOfDay();
    }

    public LocalDateTime toTimeExclusive() {
        return to.plusDays(1).atStartOfDay();
    }
}
