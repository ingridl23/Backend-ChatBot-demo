package com.chat.demo.llm;

import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import com.anthropic.errors.AnthropicException;
import com.anthropic.errors.AnthropicIoException;
import com.anthropic.errors.AnthropicServiceException;

/**
 * Decide qué hacer cuando falla la llamada a un proveedor de LLM.
 *
 * <ul>
 *   <li>{@link Kind#REQUEST_ERROR}: el problema es el pedido (400/413/422 de validación): el
 *       siguiente proveedor fallaría igual, así que no hay fallback ni cuenta para el circuit
 *       breaker.</li>
 *   <li>{@link Kind#UNAVAILABLE}: falla del proveedor que puede ser pasajera (429, 5xx, 529,
 *       timeout, red, modelo inexistente, respuesta vacía): se pasa al siguiente y cuenta como
 *       falla para el circuit breaker.</li>
 *   <li>{@link Kind#BLOCKED}: el proveedor no va a responder hasta que alguien intervenga (sin
 *       créditos: 402 o 400 "credit balance is too low"; API key inválida o sin permiso:
 *       401/403): se pasa al siguiente y el circuit breaker lo saltea por un tiempo largo.</li>
 * </ul>
 *
 * Spring AI (Groq) informa el status en el mensaje ("429 - {body}") de
 * Transient/NonTransientAiException en las llamadas bloqueantes y como
 * WebClientResponseException en streaming; el SDK de Anthropic lo expone en
 * AnthropicServiceException.statusCode().
 */
public final class LlmErrorClassifier {

    public enum Kind { REQUEST_ERROR, UNAVAILABLE, BLOCKED }

    // Spring AI: RetryUtils arma el mensaje como "<status> - <body>".
    private static final Pattern SPRING_AI_STATUS = Pattern.compile("^\\s*(?:HTTP\\s+)?(\\d{3})\\b");

    private LlmErrorClassifier() {
    }

    public static Kind classify(Throwable error) {
        // Se recorre la cadena de causas: Reactor o el ChatClient pueden envolver el error original.
        for (Throwable t = error; t != null; t = t.getCause() == t ? null : t.getCause()) {
            Kind kind = classifyOne(t);
            if (kind != null) {
                return kind;
            }
        }
        return Kind.REQUEST_ERROR;
    }

    private static Kind classifyOne(Throwable t) {
        if (t instanceof EmptyLlmResponseException) {
            return Kind.UNAVAILABLE;
        }
        if (t instanceof AnthropicServiceException e) {
            return byStatus(e.statusCode(), e.getMessage() + " " + safeBody(e));
        }
        if (t instanceof AnthropicIoException) {
            return Kind.UNAVAILABLE;
        }
        if (t instanceof AnthropicException) {
            // Respuesta mal formada u otro error interno del SDK: problema del proveedor.
            return Kind.UNAVAILABLE;
        }
        if (t instanceof WebClientResponseException e) {
            return byStatus(e.getStatusCode().value(), e.getMessage() + " " + e.getResponseBodyAsString());
        }
        if (t instanceof RestClientResponseException e) {
            return byStatus(e.getStatusCode().value(), e.getMessage() + " " + e.getResponseBodyAsString());
        }
        if (t instanceof TransientAiException e) {
            Integer status = springAiStatus(e.getMessage());
            return status != null ? byStatus(status, e.getMessage()) : Kind.UNAVAILABLE;
        }
        if (t instanceof NonTransientAiException e) {
            Integer status = springAiStatus(e.getMessage());
            return status != null ? byStatus(status, e.getMessage()) : Kind.UNAVAILABLE;
        }
        if (t instanceof ResourceAccessException || t instanceof WebClientRequestException
                || t instanceof TimeoutException || t instanceof IOException) {
            return Kind.UNAVAILABLE;
        }
        return null;
    }

    static Kind byStatus(int status, String text) {
        String lower = text == null ? "" : text.toLowerCase(Locale.ROOT);
        if (status == 402 || isOutOfCredits(lower)) {
            return Kind.BLOCKED;
        }
        if (status == 401 || status == 403) {
            return Kind.BLOCKED;
        }
        // 404: modelo dado de baja o inexistente en ese proveedor (pasó con llama-3.3-70b en Groq).
        if (status == 404 || status == 408 || status == 409 || status == 429 || status >= 500) {
            return Kind.UNAVAILABLE;
        }
        return Kind.REQUEST_ERROR;
    }

    // Claude informa la falta de créditos con 402 o con 400 "credit balance is too low";
    // OpenAI/Groq usan 429 "insufficient_quota" / "exceeded your current quota".
    private static boolean isOutOfCredits(String lower) {
        return lower.contains("credit balance") || lower.contains("insufficient_quota")
                || lower.contains("exceeded your current quota") || lower.contains("billing_error");
    }

    static Integer springAiStatus(String message) {
        if (message == null) {
            return null;
        }
        Matcher m = SPRING_AI_STATUS.matcher(message);
        return m.find() ? Integer.valueOf(m.group(1)) : null;
    }

    private static String safeBody(AnthropicServiceException e) {
        try {
            return String.valueOf(e.body());
        } catch (RuntimeException ignored) {
            return "";
        }
    }
}
