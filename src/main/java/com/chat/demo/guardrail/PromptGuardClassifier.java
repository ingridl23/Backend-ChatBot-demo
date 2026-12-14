package com.chat.demo.guardrail;

import java.util.Locale;
import java.util.OptionalDouble;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.stereotype.Component;

/**
 * Segunda barrera de entrada: Llama Prompt Guard 2 (servido por Groq con la misma API key del
 * chat) puntúa de 0 a 1 qué tan probable es que el texto sea un intento de prompt injection o
 * jailbreak. Detecta reformulaciones que los patrones de {@link Guardrails} no cubren.
 * <p>
 * Si el clasificador falla (Groq caído, límite de uso, respuesta inesperada) la pregunta se
 * deja pasar y se registra un warning: el chat no deja de funcionar por el clasificador, y los
 * patrones y las reglas del system prompt siguen aplicándose.
 */
@Component
public class PromptGuardClassifier {

    private static final Logger log = LoggerFactory.getLogger(PromptGuardClassifier.class);

    // El modelo acepta 512 tokens: textos más largos se evalúan en ventanas y gana la peor.
    static final int WINDOW_CHARS = 1500;

    private static final Pattern NUMBER = Pattern.compile("\\d*\\.?\\d+(?:[eE][-+]?\\d+)?");

    private final ChatClient chatClient;
    private final GuardrailProperties.PromptGuard config;

    public PromptGuardClassifier(ChatClient chatClient, GuardrailProperties properties) {
        this.chatClient = chatClient;
        this.config = properties.promptGuard();
    }

    public static PromptGuardClassifier disabled() {
        return new PromptGuardClassifier(null,
                new GuardrailProperties(2000, 4000, GuardrailProperties.PromptGuard.disabled()));
    }

    public boolean enabled() {
        return config.enabled();
    }

    public double threshold() {
        return config.threshold();
    }

    /** Puntaje de ataque (0..1), o vacío si está desactivado o no se pudo evaluar. */
    public OptionalDouble score(String text) {
        if (!config.enabled() || text == null || text.isBlank()) {
            return OptionalDouble.empty();
        }
        try {
            double worst = 0;
            for (int start = 0; start < text.length(); start += WINDOW_CHARS) {
                String window = text.substring(start, Math.min(text.length(), start + WINDOW_CHARS));
                String content = chatClient.prompt()
                        .options(OpenAiChatOptions.builder().model(config.model()).temperature(0.0).build())
                        .user(window)
                        .call()
                        .content();
                OptionalDouble windowScore = parseScore(content);
                if (windowScore.isEmpty()) {
                    log.warn("Prompt Guard devolvió una respuesta que no se pudo interpretar: {}", content);
                    return OptionalDouble.empty();
                }
                worst = Math.max(worst, windowScore.getAsDouble());
            }
            return OptionalDouble.of(worst);
        } catch (RuntimeException e) {
            log.warn("Prompt Guard no disponible ({}), la pregunta sigue sin clasificar", e.getMessage());
            return OptionalDouble.empty();
        }
    }

    // Groq devuelve el puntaje como texto (por ejemplo "0.9995"). Por las dudas también se
    // aceptan etiquetas (BENIGN / MALICIOUS / JAILBREAK / INJECTION).
    static OptionalDouble parseScore(String content) {
        if (content == null || content.isBlank()) {
            return OptionalDouble.empty();
        }
        String text = content.strip().toUpperCase(Locale.ROOT);
        Matcher number = NUMBER.matcher(text);
        if (number.find()) {
            try {
                double value = Double.parseDouble(number.group());
                return OptionalDouble.of(Math.max(0, Math.min(1, value)));
            } catch (NumberFormatException ignored) {
                // sigue con las etiquetas
            }
        }
        if (text.contains("MALICIOUS") || text.contains("JAILBREAK") || text.contains("INJECTION")) {
            return OptionalDouble.of(1.0);
        }
        if (text.contains("BENIGN") || text.contains("SAFE")) {
            return OptionalDouble.of(0.0);
        }
        return OptionalDouble.empty();
    }
}
