package com.chat.demo.exception;

import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.Nullable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import com.anthropic.errors.AnthropicIoException;
import com.anthropic.errors.AnthropicServiceException;

import jakarta.validation.ConstraintViolationException;

/**
 * Traduce excepciones a respuestas problem+json (ver {@link ProblemDetails}).
 *
 * Extiende ResponseEntityExceptionHandler para que los errores propios de Spring MVC
 * (JSON mal formado, parámetro faltante o de tipo incorrecto, método no soportado,
 * archivo demasiado grande, ruta inexistente...) respondan 4xx en vez de caer en el 500.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    // --- Dominio -----------------------------------------------------------------------

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ProblemDetail> handleApi(ApiException e) {
        return problem(e.getStatus(), e.getMessage());
    }

    // Violación de unique/FK en la base (p. ej. userName o email repetido).
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ProblemDetail> handleDataIntegrity(DataIntegrityViolationException e) {
        log.warn("Data integrity violation: {}", e.getMostSpecificCause().getMessage());
        return problem(HttpStatus.CONFLICT, "The request conflicts with existing data");
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ProblemDetail> handleConstraintViolation(ConstraintViolationException e) {
        List<Map<String, String>> errors = e.getConstraintViolations().stream()
                .map(v -> Map.of("field", v.getPropertyPath().toString(), "message", v.getMessage()))
                .toList();
        ProblemDetail body = ProblemDetails.of(HttpStatus.BAD_REQUEST, firstMessage(errors));
        body.setProperty("errors", errors);
        return ResponseEntity.badRequest().body(body);
    }

    // --- Proveedor de IA ----------------------------------------------------------------

    // Errores del LLM (Groq caído, rate limit del proveedor, API key inválida, timeout):
    // para el cliente es un servicio externo no disponible. El detalle va solo al log.
    // Spring AI (Groq) lanza Transient/NonTransientAiException o ResourceAccessException; el SDK
    // de Anthropic (Claude) lanza AnthropicServiceException (HTTP) o AnthropicIoException (red).
    @ExceptionHandler({TransientAiException.class, NonTransientAiException.class, ResourceAccessException.class,
            AnthropicServiceException.class, AnthropicIoException.class})
    public ResponseEntity<ProblemDetail> handleAiUnavailable(RuntimeException e) {
        log.error("AI provider error: {}", e.getMessage(), e);
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "The AI service is temporarily unavailable. Try again later.");
    }

    // --- Seguridad ----------------------------------------------------------------------

    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ProblemDetail> handleBadCredentials(BadCredentialsException e) {
        return problem(HttpStatus.UNAUTHORIZED, "Invalid username or password");
    }

    @ExceptionHandler(DisabledException.class)
    public ResponseEntity<ProblemDetail> handleDisabled(DisabledException e) {
        return problem(HttpStatus.UNAUTHORIZED, "Account is disabled");
    }

    // Cualquier otra falla de autenticación dentro de un controller (p. ej. sin usuario en
    // el SecurityContext): 401 en lugar de caer en el handler genérico de 500.
    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ProblemDetail> handleAuthentication(AuthenticationException e) {
        return problem(HttpStatus.UNAUTHORIZED, "Authentication required");
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ProblemDetail> handleAccessDenied(AccessDeniedException e) {
        return problem(HttpStatus.FORBIDDEN, "Access denied");
    }

    // --- Fallback -----------------------------------------------------------------------

    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<ProblemDetail> handleRuntime(RuntimeException e) {
        log.error("Unhandled exception: {}", e.getMessage(), e);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "Internal server error");
    }

    // --- Errores de Spring MVC (heredados) ------------------------------------------------

    // Validación de @Valid @RequestBody: además del primer error (campo "error", compatible
    // con el formato anterior) se devuelve la lista completa en "errors".
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<Map<String, String>> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> Map.of("field", fe.getField(),
                        "message", fe.getDefaultMessage() != null ? fe.getDefaultMessage() : "invalid"))
                .toList();
        ProblemDetail body = ProblemDetails.of(HttpStatus.BAD_REQUEST, firstMessage(errors));
        body.setProperty("errors", errors);
        return ResponseEntity.badRequest().headers(headers).body(body);
    }

    // Todas las respuestas generadas por ResponseEntityExceptionHandler pasan por acá:
    // se les agregan los campos de compatibilidad.
    @Override
    protected ResponseEntity<Object> createResponseEntity(@Nullable Object body, HttpHeaders headers,
            HttpStatusCode statusCode, WebRequest request) {
        if (body instanceof ProblemDetail problem) {
            ProblemDetails.withCompatFields(problem);
        }
        return super.createResponseEntity(body, headers, statusCode, request);
    }

    private static ResponseEntity<ProblemDetail> problem(HttpStatus status, String detail) {
        return ResponseEntity.status(status).body(ProblemDetails.of(status, detail));
    }

    private static String firstMessage(List<Map<String, String>> errors) {
        return errors.stream()
                .findFirst()
                .map(e -> e.get("field") + ": " + e.get("message"))
                .orElse("Validation error");
    }
}
