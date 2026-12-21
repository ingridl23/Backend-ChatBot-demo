package com.chat.demo.llm;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Getter;
import lombok.Setter;

/**
 * Configuración de proveedores de LLM (prefijo app.llm).
 *
 * <pre>
 * app.llm.chain=groq                      # orden de prioridad (el primero es el principal)
 * app.llm.max-tokens-limit=4096
 * app.llm.providers.groq.enabled=true
 * app.llm.providers.groq.default-model=openai/gpt-oss-120b
 * app.llm.providers.groq.allowed-models=llama-3.1-8b-instant
 * </pre>
 *
 * La conexión con cada proveedor (URL, API key) sigue en las propiedades de Spring AI
 * (spring.ai.openai.* para Groq); acá solo se decide cuál usar y con qué modelos.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app.llm")
public class LlmProperties {

    /** Ids de proveedores en orden de prioridad. */
    private List<String> chain = new ArrayList<>(List.of("groq"));

    /** Tope de maxTokens que una organización puede configurar en AISettings. */
    private int maxTokensLimit = 4096;

    private Map<String, Provider> providers = new LinkedHashMap<>();

    private CircuitBreaker circuitBreaker = new CircuitBreaker();

    /**
     * Clave maestra (32 bytes en base64) con la que se cifran las API keys cargadas desde
     * el panel. Ver {@link CredentialCipher}. Vacía = el panel no puede guardar keys.
     */
    private String credentialsKey;

    /** Ver {@link LlmCircuitBreaker}. */
    @Getter
    @Setter
    public static class CircuitBreaker {
        /** Fallas seguidas (429, 5xx, timeout...) antes de saltear el proveedor. */
        private int failureThreshold = 3;
        /** Pausa tras esas fallas. */
        private Duration openDuration = Duration.ofSeconds(60);
        /** Pausa ante falta de créditos o API key inválida (no se resuelve sola). */
        private Duration blockedOpenDuration = Duration.ofMinutes(30);
    }

    @Getter
    @Setter
    public static class Provider {
        /** Permite apagar un proveedor sin sacarlo de la cadena (p. ej. por variable de entorno). */
        private boolean enabled = true;
        /** Modelo usado cuando AISettings no indica uno (o indica uno no permitido). */
        private String defaultModel;
        /** Modelos que una organización puede elegir, además del default. */
        private List<String> allowedModels = new ArrayList<>();

        /**
         * false = el proveedor no acepta temperature (Claude Opus 5.5 responde 400 si se
         * envía): el valor de AISettings se ignora para ese proveedor.
         */
        private boolean supportsTemperature = true;

        /**
         * Mínimo de maxTokens que se envía aunque AISettings pida menos. En modelos con
         * thinking siempre activo (Claude) el razonamiento consume max_tokens: un tope bajo
         * dejaría la respuesta vacía o cortada.
         */
        private int maxTokensFloor = 1;

        // --- Solo para proveedores que la aplicación instancia (no autoconfigurados) ---

        /** API key; requerida si el proveedor está habilitado. */
        private String apiKey;
        /** URL base opcional (vacía = la del SDK). */
        private String baseUrl;
        /** max_tokens cuando la request no indica uno. */
        private int defaultMaxTokens = 16000;
        /** Esfuerzo de razonamiento (low/medium/high/xhigh/max); vacío = default del modelo. */
        private String effort;
        /** Timeout de cada request al proveedor. */
        private Duration timeout = Duration.ofSeconds(90);
        /**
         * Reintentos del SDK ante 429/5xx/red. Pocos a propósito: si el proveedor falla
         * conviene pasar rápido al siguiente de la cadena en lugar de insistir.
         */
        private int maxRetries = 1;

        /** Copia independiente, para combinarla con lo cargado en el panel sin tocar la original. */
        public Provider copy() {
            Provider copy = new Provider();
            copy.enabled = enabled;
            copy.defaultModel = defaultModel;
            copy.allowedModels = new ArrayList<>(allowedModels);
            copy.supportsTemperature = supportsTemperature;
            copy.maxTokensFloor = maxTokensFloor;
            copy.apiKey = apiKey;
            copy.baseUrl = baseUrl;
            copy.defaultMaxTokens = defaultMaxTokens;
            copy.effort = effort;
            copy.timeout = timeout;
            copy.maxRetries = maxRetries;
            return copy;
        }
    }
}
