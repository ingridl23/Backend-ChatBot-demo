package com.chat.demo.guardrail;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Límites de la capa de guardrails ({@code app.guardrails.*}).
 *
 * @param maxQuestionLength largo máximo de una pregunta del chat, en caracteres.
 * @param maxPersonaLength  largo máximo del systemPrompt (personalidad) que se carga en
 *                          AISettings desde el panel.
 * @param maxNonLatinLetters cantidad de letras de alfabetos no latinos (chino, cirílico, árabe...)
 *                          que se toleran en una pregunta o personalidad. 0 = ninguna.
 * @param promptGuard       clasificador de prompt injection (por defecto Llama Prompt Guard 2 en Groq).
 */
@ConfigurationProperties(prefix = "app.guardrails")
public record GuardrailProperties(
        @DefaultValue("2000") int maxQuestionLength,
        @DefaultValue("4000") int maxPersonaLength,
        @DefaultValue("0") int maxNonLatinLetters,
        @DefaultValue PromptGuard promptGuard) {

    /**
     * @param enabled   si se consulta el clasificador para cada pregunta.
     * @param provider  id del proveedor LLM del registry que sirve el clasificador ("groq"...).
     *                  Tiene que servir {@code model}: Prompt Guard es un clasificador que
     *                  devuelve un puntaje, no lo ofrecen todos los proveedores (OpenAI y
     *                  Claude no). Si el proveedor no lo sirve, la llamada falla y la pregunta
     *                  pasa (warning en el log).
     * @param model     modelo clasificador (en Groq: meta-llama/llama-prompt-guard-2-86m o -22m).
     * @param threshold puntaje (0..1) desde el cual la pregunta se bloquea.
     */
    public record PromptGuard(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("groq") String provider,
            @DefaultValue("meta-llama/llama-prompt-guard-2-86m") String model,
            @DefaultValue("0.8") double threshold) {

        public static PromptGuard disabled() {
            return new PromptGuard(false, "groq", "meta-llama/llama-prompt-guard-2-86m", 0.8);
        }
    }
}
