package com.chat.demo.dto.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import com.chat.demo.exception.BadRequestException;

class StatsPeriodTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 22);

    @Test
    void daysCountsTodayAsTheLastDay() {
        StatsPeriod period = StatsPeriod.resolve(7, null, null, TODAY, 30, 366);
        assertEquals(LocalDate.of(2026, 12, 16), period.from());
        assertEquals(TODAY, period.to());
        assertEquals(TODAY.plusDays(1).atStartOfDay(), period.toTimeExclusive());
    }

    @Test
    void withoutParametersUsesTheDefault() {
        assertEquals(TODAY.minusDays(29), StatsPeriod.resolve(null, null, null, TODAY, 30, 366).from());
    }

    @Test
    void fromAndToAreInclusiveAndAMissingToMeansToday() {
        StatsPeriod period = StatsPeriod.resolve(null, LocalDate.of(2026, 12, 1), null, TODAY, 30, 366);
        assertEquals(LocalDate.of(2026, 12, 1), period.from());
        assertEquals(TODAY, period.to());
    }

    @Test
    void invalidPeriodsAreRejected() {
        assertThrows(BadRequestException.class, () -> StatsPeriod.resolve(7, TODAY, null, TODAY, 30, 366));
        assertThrows(BadRequestException.class, () -> StatsPeriod.resolve(0, null, null, TODAY, 30, 366));
        assertThrows(BadRequestException.class, () -> StatsPeriod.resolve(367, null, null, TODAY, 30, 366));
        assertThrows(BadRequestException.class,
                () -> StatsPeriod.resolve(null, TODAY, TODAY.minusDays(1), TODAY, 30, 366));
        assertThrows(BadRequestException.class,
                () -> StatsPeriod.resolve(null, TODAY.minusDays(366), TODAY, TODAY, 30, 366));
    }
}
