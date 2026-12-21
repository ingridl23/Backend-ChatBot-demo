package com.chat.demo.llm;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Circuit breaker por proveedor (en memoria, por instancia).
 *
 * - Tras {@code failureThreshold} fallas UNAVAILABLE seguidas, el proveedor se saltea durante
 *   {@code openDuration}.
 * - Una falla BLOCKED (sin créditos, API key inválida) lo saltea de inmediato durante
 *   {@code blockedOpenDuration}, porque no se va a resolver solo en segundos.
 * - Vencida la pausa se vuelve a probar (half-open): un éxito lo cierra y una falla lo abre
 *   de nuevo sin esperar a juntar otras {@code failureThreshold}.
 * - Las fallas REQUEST_ERROR no cuentan: el problema era el pedido, no el proveedor.
 */
public class LlmCircuitBreaker {

    private static final Logger log = LoggerFactory.getLogger(LlmCircuitBreaker.class);

    private final int failureThreshold;
    private final Duration openDuration;
    private final Duration blockedOpenDuration;
    private final Clock clock;
    private final Map<String, State> states = new ConcurrentHashMap<>();

    public LlmCircuitBreaker(int failureThreshold, Duration openDuration, Duration blockedOpenDuration, Clock clock) {
        this.failureThreshold = Math.max(1, failureThreshold);
        this.openDuration = openDuration;
        this.blockedOpenDuration = blockedOpenDuration;
        this.clock = clock;
    }

    private static final class State {
        int consecutiveFailures;
        Instant openUntil;
    }

    /** false mientras el proveedor esté en pausa. */
    public boolean isAvailable(String providerId) {
        State state = states.get(providerId);
        if (state == null) {
            return true;
        }
        synchronized (state) {
            return state.openUntil == null || !clock.instant().isBefore(state.openUntil);
        }
    }

    public void recordSuccess(String providerId) {
        State state = states.get(providerId);
        if (state == null) {
            return;
        }
        synchronized (state) {
            if (state.openUntil != null || state.consecutiveFailures > 0) {
                log.info("LLM provider '{}' recovered", providerId);
            }
            state.consecutiveFailures = 0;
            state.openUntil = null;
        }
    }

    /**
     * Olvida las fallas de un proveedor. Se usa cuando cambian sus credenciales desde el
     * panel: una API key nueva no tiene que esperar la pausa larga que dejó la anterior.
     */
    public void reset(String providerId) {
        if (states.remove(providerId) != null) {
            log.info("LLM provider '{}' circuit breaker reset (credentials changed)", providerId);
        }
    }

    public void recordFailure(String providerId, LlmErrorClassifier.Kind kind) {
        if (kind == LlmErrorClassifier.Kind.REQUEST_ERROR) {
            return;
        }
        State state = states.computeIfAbsent(providerId, id -> new State());
        synchronized (state) {
            state.consecutiveFailures++;
            Duration pause = null;
            if (kind == LlmErrorClassifier.Kind.BLOCKED) {
                pause = blockedOpenDuration;
            } else if (state.consecutiveFailures >= failureThreshold) {
                pause = openDuration;
            }
            if (pause != null) {
                state.openUntil = clock.instant().plus(pause);
                log.warn("LLM provider '{}' paused for {} after {} consecutive failure(s) (last: {})",
                        providerId, pause, state.consecutiveFailures, kind);
            }
        }
    }
}
