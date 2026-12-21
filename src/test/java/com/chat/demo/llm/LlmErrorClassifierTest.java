package com.chat.demo.llm;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.SocketTimeoutException;

import org.junit.jupiter.api.Test;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.web.client.ResourceAccessException;

import com.chat.demo.llm.LlmErrorClassifier.Kind;

class LlmErrorClassifierTest {

    @Test
    void springAiMessagesCarryTheStatus() {
        assertEquals(Kind.UNAVAILABLE,
                LlmErrorClassifier.classify(new NonTransientAiException("429 - {\"error\":\"rate limit\"}")));
        assertEquals(Kind.UNAVAILABLE,
                LlmErrorClassifier.classify(new NonTransientAiException("404 - {\"code\":\"model_not_found\"}")));
        assertEquals(Kind.BLOCKED,
                LlmErrorClassifier.classify(new NonTransientAiException("401 - Invalid API Key")));
        assertEquals(Kind.REQUEST_ERROR,
                LlmErrorClassifier.classify(new NonTransientAiException("400 - context_length_exceeded")));
        assertEquals(Kind.UNAVAILABLE,
                LlmErrorClassifier.classify(new TransientAiException("503 - Service Unavailable")));
    }

    @Test
    void outOfCreditsIsBlocked() {
        assertEquals(Kind.BLOCKED, LlmErrorClassifier.byStatus(402, "payment required"));
        assertEquals(Kind.BLOCKED, LlmErrorClassifier.byStatus(400,
                "{\"type\":\"invalid_request_error\",\"message\":\"Your credit balance is too low\"}"));
        assertEquals(Kind.BLOCKED, LlmErrorClassifier.byStatus(429, "insufficient_quota"));
    }

    @Test
    void overloadedAndServerErrorsAreUnavailable() {
        assertEquals(Kind.UNAVAILABLE, LlmErrorClassifier.byStatus(529, "overloaded_error"));
        assertEquals(Kind.UNAVAILABLE, LlmErrorClassifier.byStatus(500, ""));
        assertEquals(Kind.REQUEST_ERROR, LlmErrorClassifier.byStatus(422, "invalid"));
    }

    @Test
    void networkErrorsAreUnavailableEvenWhenWrapped() {
        assertEquals(Kind.UNAVAILABLE,
                LlmErrorClassifier.classify(new ResourceAccessException("I/O error", new SocketTimeoutException())));
        assertEquals(Kind.UNAVAILABLE,
                LlmErrorClassifier.classify(new RuntimeException("wrapper", new SocketTimeoutException("read"))));
        assertEquals(Kind.UNAVAILABLE, LlmErrorClassifier.classify(new EmptyLlmResponseException("groq")));
    }

    @Test
    void unknownErrorsDoNotTriggerFallback() {
        assertEquals(Kind.REQUEST_ERROR, LlmErrorClassifier.classify(new IllegalStateException("bug")));
    }
}
