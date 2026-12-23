package com.chat.demo.security.config;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.chat.demo.exception.ProblemDetails;
import com.chat.demo.service.auth.CustomUserDetails;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Rate limit en memoria (por instancia):
 * - POST /api/auth/login: por IP (contra fuerza bruta).
 * - POST /api/auth/verify-2fa, forgot-password, reset-password y google: mismo límite por IP,
 *   contado aparte en cada uno (contra adivinar el código de 6 dígitos o mandar mails en masa).
 * - /api/chat/**: por usuario autenticado (cada pregunta tiene costo en el LLM).
 *
 * Corre después de JwtFilter para poder identificar al usuario. La IP real detrás de un
 * reverse proxy sale de app.rate-limit.client-ip-header (Cloudflare/Render) o de
 * server.forward-headers-strategy=native (nginx o Apache propios, ver application-prod).
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Duration WINDOW = Duration.ofMinutes(1);
    private static final Duration IDLE_TIMEOUT = Duration.ofMinutes(10);

    private static final List<String> AUTH_PATHS = List.of("/api/auth/verify-2fa",
            "/api/auth/forgot-password", "/api/auth/reset-password", "/api/auth/google");

    private final ExpiringBucketStore loginBuckets;
    private final ExpiringBucketStore chatBuckets;
    private final ObjectMapper objectMapper;
    // Header donde el proxy informa la IP del cliente; vacío = la de la conexión.
    private final String clientIpHeader;

    public RateLimitFilter(
            ObjectMapper objectMapper,
            @Value("${app.rate-limit.login.requests-per-minute:5}") long loginPerMinute,
            @Value("${app.rate-limit.chat.requests-per-minute:20}") long chatPerMinute,
            @Value("${app.rate-limit.client-ip-header:}") String clientIpHeader) {
        this.objectMapper = objectMapper;
        this.clientIpHeader = clientIpHeader.trim();
        this.loginBuckets = new ExpiringBucketStore(() -> newBucket(loginPerMinute), IDLE_TIMEOUT);
        this.chatBuckets = new ExpiringBucketStore(() -> newBucket(chatPerMinute), IDLE_TIMEOUT);
    }

    private static Bucket newBucket(long perMinute) {
        return Bucket.builder()
                .addLimit(Bandwidth.builder().capacity(perMinute).refillGreedy(perMinute, WINDOW).build())
                .build();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain)
            throws ServletException, IOException {

        String uri = request.getRequestURI();
        String authPath = AUTH_PATHS.stream().filter(uri::startsWith).findFirst().orElse(null);

        if (uri.startsWith("/api/auth/login") && "POST".equalsIgnoreCase(request.getMethod())) {
            if (!tryConsume(loginBuckets.get("ip:" + clientIp(request)), response,
                    "Too many login attempts. Try again later.")) {
                return;
            }
        } else if (authPath != null && "POST".equalsIgnoreCase(request.getMethod())) {
            if (!tryConsume(loginBuckets.get(authPath + "|ip:" + clientIp(request)), response,
                    "Too many attempts. Try again later.")) {
                return;
            }
        } else if (uri.startsWith("/api/chat/")) {
            Long userId = currentUserId();
            // Sin usuario no se limita acá: la autorización posterior responde 401.
            if (userId != null && !tryConsume(chatBuckets.get("user:" + userId), response,
                    "Too many chat requests. Try again later.")) {
                return;
            }
        }

        filterChain.doFilter(request, response);
    }

    private String clientIp(HttpServletRequest request) {
        String ip = clientIpHeader.isEmpty() ? null : request.getHeader(clientIpHeader);
        return ip == null || ip.isBlank() ? request.getRemoteAddr() : ip.trim();
    }

    private Long currentUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof CustomUserDetails details) {
            return details.getUser().getId();
        }
        return null;
    }

    private boolean tryConsume(Bucket bucket, HttpServletResponse response, String message) throws IOException {
        ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);
        if (probe.isConsumed()) {
            return true;
        }
        long retryAfterSeconds = Math.max(1, TimeUnit.NANOSECONDS.toSeconds(probe.getNanosToWaitForRefill()));
        response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfterSeconds));
        ProblemDetail problem = ProblemDetails.of(HttpStatus.TOO_MANY_REQUESTS, message);
        problem.setProperty("retryAfterSeconds", retryAfterSeconds);
        JsonSecurityErrorHandler.writeProblem(objectMapper, response, problem);
        return false;
    }
}
