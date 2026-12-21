package com.chat.demo.llm;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

import com.chat.demo.llm.LlmErrorClassifier.Kind;

class LlmCircuitBreakerTest {

    /** Reloj que se puede adelantar. */
    static final class MutableClock extends Clock {
        Instant now = Instant.parse("2026-12-01T10:00:00Z");

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }
    }

    private final MutableClock clock = new MutableClock();
    private final LlmCircuitBreaker breaker =
            new LlmCircuitBreaker(3, Duration.ofSeconds(60), Duration.ofMinutes(30), clock);

    @Test
    void opensAfterThresholdAndRetriesAfterPause() {
        breaker.recordFailure("claude", Kind.UNAVAILABLE);
        breaker.recordFailure("claude", Kind.UNAVAILABLE);
        assertTrue(breaker.isAvailable("claude"));

        breaker.recordFailure("claude", Kind.UNAVAILABLE);
        assertFalse(breaker.isAvailable("claude"));

        clock.advance(Duration.ofSeconds(61));
        assertTrue(breaker.isAvailable("claude"), "half-open after the pause");

        // Una sola falla en half-open vuelve a abrirlo.
        breaker.recordFailure("claude", Kind.UNAVAILABLE);
        assertFalse(breaker.isAvailable("claude"));

        clock.advance(Duration.ofSeconds(61));
        breaker.recordSuccess("claude");
        breaker.recordFailure("claude", Kind.UNAVAILABLE);
        assertTrue(breaker.isAvailable("claude"), "a success resets the failure count");
    }

    @Test
    void blockedOpensImmediatelyForTheLongPause() {
        breaker.recordFailure("claude", Kind.BLOCKED);
        assertFalse(breaker.isAvailable("claude"));
        clock.advance(Duration.ofMinutes(29));
        assertFalse(breaker.isAvailable("claude"));
        clock.advance(Duration.ofMinutes(2));
        assertTrue(breaker.isAvailable("claude"));
        assertTrue(breaker.isAvailable("groq"), "providers are independent");
    }

    @Test
    void requestErrorsDoNotCount() {
        for (int i = 0; i < 5; i++) {
            breaker.recordFailure("groq", Kind.REQUEST_ERROR);
        }
        assertTrue(breaker.isAvailable("groq"));
    }
}
