package com.chat.demo.guardrail;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Límites de la capa de guardrails ({@code app.guardrails.*}).
 *
 * @param maxQuestionLength largo máximo de una pregunta del chat, en caracteres.
 * @param maxPersonaLength  largo máximo del systemPrompt (personalidad) que carga cada
 *                          organización desde el panel.
 * @param promptGuard       clasificador de prompt injection (Llama Prompt Guard 2 en Groq).
 */
@ConfigurationProperties(prefix = "app.guardrails")
public record GuardrailProperties(
        @DefaultValue("2000") int maxQuestionLength,
        @DefaultValue("4000") int maxPersonaLength,
        @DefaultValue PromptGuard promptGuard) {

    /**
     * @param enabled   si se consulta el clasificador para cada pregunta.
     * @param model     modelo de Groq (meta-llama/llama-prompt-guard-2-86m o -22m).
     * @param threshold puntaje (0..1) desde el cual la pregunta se bloquea.
     */
    public record PromptGuard(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("meta-llama/llama-prompt-guard-2-86m") String model,
            @DefaultValue("0.8") double threshold) {

        public static PromptGuard disabled() {
            return new PromptGuard(false, "meta-llama/llama-prompt-guard-2-86m", 0.8);
        }
    }
}
