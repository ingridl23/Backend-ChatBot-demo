package com.chat.demo.llm;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.chat.demo.exception.LlmUnavailableException;

import reactor.core.publisher.Flux;

/**
 * Ejecuta una pregunta contra la cadena de proveedores con fallback automático
 * (p. ej. Claude -> Groq) y circuit breaker.
 *
 * - Se intentan en orden los proveedores disponibles (circuit breaker cerrado). Si todos
 *   están en pausa se intenta igual la cadena completa: es preferible un intento más a
 *   rechazar la pregunta sin probar.
 * - Una falla REQUEST_ERROR (el pedido es inválido) se propaga sin probar el siguiente.
 * - Si fallan todos: {@link LlmUnavailableException} (503).
 * - En streaming el cambio de proveedor solo es posible antes del primer fragmento: después
 *   el usuario ya vio parte de la respuesta y el error se propaga.
 */
public class LlmExecutor {

    private static final Logger log = LoggerFactory.getLogger(LlmExecutor.class);

    private final LlmCircuitBreaker circuitBreaker;

    public LlmExecutor(LlmCircuitBreaker circuitBreaker) {
        this.circuitBreaker = circuitBreaker;
    }

    /** Resultado de una llamada y el proveedor que la respondió. */
    public record Result<T>(LlmProvider provider, T value) {}

    public <T> Result<T> call(List<LlmProvider> chain, Function<LlmProvider, T> attempt) {
        List<LlmProvider> candidates = candidates(chain);
        RuntimeException lastError = null;
        for (int i = 0; i < candidates.size(); i++) {
            LlmProvider provider = candidates.get(i);
            try {
                T value = attempt.apply(provider);
                circuitBreaker.recordSuccess(provider.id());
                logIfFallback(chain, provider);
                return new Result<>(provider, value);
            } catch (RuntimeException e) {
                LlmErrorClassifier.Kind kind = LlmErrorClassifier.classify(e);
                circuitBreaker.recordFailure(provider.id(), kind);
                if (kind == LlmErrorClassifier.Kind.REQUEST_ERROR) {
                    throw e;
                }
                logFailure(provider, kind, e, i + 1 < candidates.size() ? candidates.get(i + 1) : null);
                lastError = e;
            }
        }
        throw new LlmUnavailableException(lastError);
    }

    /**
     * Versión streaming de {@link #call}: la usa POST /api/chat/ask/stream.
     *
     * Devuelve un Flux de Reactor (no tiene relación con java.util.stream): una secuencia de
     * fragmentos de texto que van llegando a medida que el modelo los genera ("De 8 ",
     * "a 14 hs."...). El controller reenvía cada fragmento al navegador por SSE, así el usuario
     * ve la respuesta escribirse en lugar de esperar a que termine.
     *
     * Aplica el mismo fallback y circuit breaker que {@link #call}, con una diferencia: solo se
     * puede cambiar de proveedor ANTES del primer fragmento. Si Claude ya mandó parte de la
     * respuesta y después falla, el usuario ya vio ese texto y no se puede empezar de nuevo con
     * Groq sin mezclar dos respuestas; en ese caso el error se propaga.
     */
    public Flux<String> stream(List<LlmProvider> chain, Function<LlmProvider, Flux<String>> attempt) {
        return stream(chain, attempt, provider -> { });
    }

    /**
     * Igual que {@link #stream(List, Function)}, pero además avisa qué proveedor quedó
     * respondiendo: llama a {@code onFirstChunk} una sola vez, al llegar el primer fragmento
     * (recién ahí se sabe, porque antes puede haber habido fallback).
     *
     * Por qué una sobrecarga con un Consumer: el evento SSE "done" tiene que informar el
     * proveedor (claude/groq), igual que /ask devuelve "provider", pero el Flux solo transporta
     * texto y la elección del proveedor ocurre acá adentro. Se evaluaron otras opciones:
     * - Cambiar el Flux para que emita objetos (proveedor + texto): más explícito, pero cambia
     *   la firma y obliga a tocar el código y los tests que ya usan stream().
     * - No informar el proveedor en el streaming: el front pierde ese dato.
     * La sobrecarga es el cambio más chico: el método original sigue igual y delega en este.
     */
    public Flux<String> stream(List<LlmProvider> chain, Function<LlmProvider, Flux<String>> attempt,
                               Consumer<LlmProvider> onFirstChunk) {
        return Flux.defer(() -> streamFrom(chain, candidates(chain), 0, attempt, onFirstChunk, null));
    }

    // Intenta con candidates[index]; si falla antes del primer fragmento (y no es un error del
    // pedido), se llama a sí mismo con el siguiente proveedor.
    private Flux<String> streamFrom(List<LlmProvider> chain, List<LlmProvider> candidates, int index,
                                    Function<LlmProvider, Flux<String>> attempt,
                                    Consumer<LlmProvider> onFirstChunk, Throwable lastError) {
        if (index >= candidates.size()) {
            return Flux.error(new LlmUnavailableException(lastError));
        }
        LlmProvider provider = candidates.get(index);
        LlmProvider next = index + 1 < candidates.size() ? candidates.get(index + 1) : null;
        AtomicBoolean started = new AtomicBoolean(false);

        return Flux.defer(() -> attempt.apply(provider))
                .doOnNext(chunk -> {
                    if (started.compareAndSet(false, true)) {
                        logIfFallback(chain, provider);
                        onFirstChunk.accept(provider);
                    }
                })
                .doOnComplete(() -> circuitBreaker.recordSuccess(provider.id()))
                .onErrorResume(e -> {
                    LlmErrorClassifier.Kind kind = LlmErrorClassifier.classify(e);
                    circuitBreaker.recordFailure(provider.id(), kind);
                    if (started.get()) {
                        log.error("LLM provider '{}' failed mid-stream ({}); the answer was cut: {}",
                                provider.id(), kind, e.getMessage());
                        return Flux.error(e);
                    }
                    if (kind == LlmErrorClassifier.Kind.REQUEST_ERROR) {
                        return Flux.error(e);
                    }
                    logFailure(provider, kind, e, next);
                    return streamFrom(chain, candidates, index + 1, attempt, onFirstChunk, e);
                });
    }

    private List<LlmProvider> candidates(List<LlmProvider> chain) {
        List<LlmProvider> available = new ArrayList<>();
        for (LlmProvider p : chain) {
            if (circuitBreaker.isAvailable(p.id())) {
                available.add(p);
            }
        }
        if (available.isEmpty()) {
            log.warn("All LLM providers are paused by the circuit breaker; trying the full chain anyway");
            return chain;
        }
        return available;
    }

    private static void logFailure(LlmProvider provider, LlmErrorClassifier.Kind kind, Throwable e, LlmProvider next) {
        if (next != null) {
            log.warn("LLM provider '{}' failed ({}): {} -> falling back to '{}'",
                    provider.id(), kind, e.getMessage(), next.id());
        } else {
            log.error("LLM provider '{}' failed ({}) and there is no other provider to try: {}",
                    provider.id(), kind, e.getMessage(), e);
        }
    }

    // Respuesta servida por un proveedor que no es el preferido: se loguea en WARN para que
    // se note cuando el respaldo está activo (p. ej. Claude sin créditos).
    private static void logIfFallback(List<LlmProvider> chain, LlmProvider provider) {
        if (!chain.isEmpty() && !chain.get(0).id().equals(provider.id())) {
            log.warn("LLM fallback active: answered by '{}' instead of '{}'", provider.id(), chain.get(0).id());
        }
    }
}
