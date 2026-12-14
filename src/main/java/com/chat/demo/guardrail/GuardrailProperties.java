package com.chat.demo.guardrail;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Límites de la capa de guardrails ({@code app.guardrails.*}).
 *
 * @param maxQuestionLength largo máximo de una pregunta del chat, en caracteres.
 * @param maxPersonaLength  largo máximo del systemPrompt (personalidad) que carga cada
 *                          organización desde el panel.
 */
@ConfigurationProperties(prefix = "app.guardrails")
public record GuardrailProperties(
        @DefaultValue("2000") int maxQuestionLength,
        @DefaultValue("4000") int maxPersonaLength) {
}
