package com.chat.demo.llm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.ai.retry.TransientAiException;

import com.chat.demo.exception.LlmUnavailableException;

import reactor.core.publisher.Flux;

class LlmExecutorTest {

    private static LlmProvider provider(String id) {
        return new LlmProvider(id, null, id + "-model", Set.of(id + "-model"), true, 1);
    }

    private final LlmProvider claude = provider("claude");
    private final LlmProvider groq = provider("groq");
    private final List<LlmProvider> chain = List.of(claude, groq);
    private final LlmCircuitBreaker breaker =
            new LlmCircuitBreaker(3, Duration.ofSeconds(60), Duration.ofMinutes(30), Clock.systemUTC());
    private final LlmExecutor executor = new LlmExecutor(breaker);

    @Test
    void callUsesThePrimaryWhenItWorks() {
        List<String> tried = new ArrayList<>();
        LlmExecutor.Result<String> result = executor.call(chain, p -> {
            tried.add(p.id());
            return "ok from " + p.id();
        });
        assertEquals("claude", result.provider().id());
        assertEquals(List.of("claude"), tried);
    }

    @Test
    void callFallsBackToGroqWhenClaudeHasNoCredits() {
        List<String> tried = new ArrayList<>();
        LlmExecutor.Result<String> result = executor.call(chain, p -> {
            tried.add(p.id());
            if (p == claude) {
                throw new NonTransientAiException("400 - Your credit balance is too low to access the API");
            }
            return "ok";
        });
        assertEquals("groq", result.provider().id());
        assertEquals(List.of("claude", "groq"), tried);

        // Sin créditos -> Claude queda en pausa larga: la siguiente pregunta va directo a Groq.
        assertFalse(breaker.isAvailable("claude"));
        tried.clear();
        executor.call(chain, p -> {
            tried.add(p.id());
            return "ok";
        });
        assertEquals(List.of("groq"), tried);
    }

    @Test
    void callDoesNotFallBackOnRequestErrors() {
        List<String> tried = new ArrayList<>();
        NonTransientAiException badRequest = new NonTransientAiException("400 - invalid_request_error");
        RuntimeException thrown = assertThrows(RuntimeException.class, () -> executor.call(chain, p -> {
            tried.add(p.id());
            throw badRequest;
        }));
        assertSame(badRequest, thrown);
        assertEquals(List.of("claude"), tried);
        assertTrue(breaker.isAvailable("claude"));
    }

    @Test
    void callThrows503WhenEveryProviderFails() {
        LlmUnavailableException e = assertThrows(LlmUnavailableException.class,
                () -> executor.call(chain, p -> {
                    throw new TransientAiException("503 - unavailable");
                }));
        assertEquals(503, e.getStatus().value());
    }

    @Test
    void callTriesTheFullChainWhenEveryProviderIsPaused() {
        breaker.recordFailure("claude", LlmErrorClassifier.Kind.BLOCKED);
        breaker.recordFailure("groq", LlmErrorClassifier.Kind.BLOCKED);
        LlmExecutor.Result<String> result = executor.call(chain, p -> "ok");
        assertEquals("claude", result.provider().id());
    }

    @Test
    void streamFallsBackBeforeTheFirstChunk() {
        List<String> chunks = executor.stream(chain, p -> p == claude
                        ? Flux.error(new NonTransientAiException("429 - rate limited"))
                        : Flux.just("Hola", " mundo"))
                .collectList()
                .block();
        assertEquals(List.of("Hola", " mundo"), chunks);
    }

    @Test
    void streamReportsTheProviderThatAnsweredOnlyOnce() {
        List<String> reported = new ArrayList<>();
        executor.stream(chain, p -> p == claude
                        ? Flux.error(new TransientAiException("503 - overloaded"))
                        : Flux.just("Hola", " mundo"),
                        p -> reported.add(p.id()))
                .blockLast();
        assertEquals(List.of("groq"), reported);
    }

    @Test
    void streamDoesNotSwitchProviderAfterTheFirstChunk() {
        List<String> received = new ArrayList<>();
        List<String> tried = new ArrayList<>();
        Flux<String> flux = executor.stream(chain, p -> {
            tried.add(p.id());
            return Flux.concat(Flux.just("parcial"), Flux.error(new TransientAiException("500 - boom")));
        });
        assertThrows(RuntimeException.class, () -> flux.doOnNext(received::add).blockLast());
        assertEquals(List.of("parcial"), received);
        assertEquals(List.of("claude"), tried);
    }

    @Test
    void streamFallsBackWhenTheAttemptThrowsSynchronously() {
        List<String> chunks = executor.stream(chain, p -> {
                    if (p == claude) {
                        throw new TransientAiException("503 - overloaded");
                    }
                    return Flux.just("ok");
                })
                .collectList()
                .block();
        assertEquals(List.of("ok"), chunks);
    }

    @Test
    void streamFailsWith503WhenEveryProviderFails() {
        Flux<String> flux = executor.stream(chain, p -> Flux.error(new TransientAiException("503 - down")));
        assertThrows(LlmUnavailableException.class, flux::blockLast);
    }
}
