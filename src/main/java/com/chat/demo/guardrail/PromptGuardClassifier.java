package com.chat.demo.guardrail;

import java.util.Locale;
import java.util.OptionalDouble;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.chat.demo.llm.LlmProviderRegistry;

/**
 * Segunda barrera de entrada: un modelo clasificador puntúa de 0 a 1 qué tan probable es
 * que el texto sea un intento de prompt injection o jailbreak. Detecta reformulaciones que
 * los patrones de {@link Guardrails} no cubren.
 * <p>
 * El proveedor y el modelo los decide {@link GuardrailTargets} en cada llamada: lo elegido
 * en el panel, o app.guardrails.prompt-guard.provider/model (por defecto Groq). Si el
 * proveedor no está habilitado, el clasificador queda apagado.
 * <p>
 * Si el clasificador falla (proveedor caído, límite de uso, respuesta inesperada) la pregunta
 * se deja pasar y se registra un warning: el chat no deja de funcionar por el clasificador,
 * y los patrones y las reglas del system prompt siguen aplicándose.
 */
@Component
public class PromptGuardClassifier {

    private static final Logger log = LoggerFactory.getLogger(PromptGuardClassifier.class);

    // El modelo acepta 512 tokens: textos más largos se evalúan en ventanas y gana la peor.
    static final int WINDOW_CHARS = 1500;

    private static final Pattern NUMBER = Pattern.compile("\\d*\\.?\\d+(?:[eE][-+]?\\d+)?");

    // Se resuelve en cada llamada: el proveedor puede cambiar desde el panel.
    private final Supplier<GuardrailTargets.Target> target;
    private final GuardrailProperties.PromptGuard config;

    @Autowired
    public PromptGuardClassifier(GuardrailTargets targets, GuardrailProperties properties) {
        this(targets::promptGuard, properties.promptGuard());
    }

    /** Solo con application.properties (sin panel). */
    PromptGuardClassifier(LlmProviderRegistry registry, GuardrailProperties properties) {
        this(new GuardrailTargets(registry, properties, ModerationProperties.disabled(), null)::promptGuard,
                properties.promptGuard());
    }

    PromptGuardClassifier(ChatClient chatClient, GuardrailProperties.PromptGuard config) {
        this(fixedTarget(chatClient, config.model()), config);
    }

    private PromptGuardClassifier(Supplier<GuardrailTargets.Target> target, GuardrailProperties.PromptGuard config) {
        this.target = target;
        this.config = config;
    }

    private static Supplier<GuardrailTargets.Target> fixedTarget(ChatClient chatClient, String model) {
        GuardrailTargets.Target fixed = chatClient == null ? null : new GuardrailTargets.Target(chatClient, null, model);
        return () -> fixed;
    }

    public static PromptGuardClassifier disabled() {
        return new PromptGuardClassifier((ChatClient) null, GuardrailProperties.PromptGuard.disabled());
    }

    public boolean enabled() {
        return config.enabled() && target.get() != null;
    }

    public double threshold() {
        return config.threshold();
    }

    /** Puntaje de ataque (0..1), o vacío si está desactivado o no se pudo evaluar. */
    public OptionalDouble score(String text) {
        GuardrailTargets.Target current = config.enabled() ? target.get() : null;
        if (current == null || text == null || text.isBlank()) {
            return OptionalDouble.empty();
        }
        ChatClient chatClient = current.getChatClient();
        try {
            double worst = 0;
            for (int start = 0; start < text.length(); start += WINDOW_CHARS) {
                String window = text.substring(start, Math.min(text.length(), start + WINDOW_CHARS));
                String content = chatClient.prompt()
                        .options(ChatOptions.builder().model(current.getModel()).temperature(0.0).build())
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

    // Se asume que Groq devuelve el puntaje como texto (por ejemplo "0.9995"); por las dudas
    // también se aceptan etiquetas (BENIGN / MALICIOUS / JAILBREAK / INJECTION).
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
