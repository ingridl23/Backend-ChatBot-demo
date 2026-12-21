package com.chat.demo.exception;

import java.time.LocalDateTime;

import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;

/**
 * Construcción uniforme de respuestas de error (RFC 9457, application/problem+json).
 *
 * Además de los campos estándar (type, title, status, detail, instance) se agregan
 * "error" y "timestamp", que eran el formato anterior de la API, para no romper al front.
 */
public final class ProblemDetails {

    private ProblemDetails() {
    }

    public static ProblemDetail of(HttpStatusCode status, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        return withCompatFields(problem);
    }

    public static ProblemDetail withCompatFields(ProblemDetail problem) {
        String message = problem.getDetail() != null ? problem.getDetail() : problem.getTitle();
        problem.setProperty("error", message);
        problem.setProperty("timestamp", LocalDateTime.now().toString());
        return problem;
    }
}
