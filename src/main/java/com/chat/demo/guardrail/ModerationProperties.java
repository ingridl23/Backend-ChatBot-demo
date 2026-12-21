package com.chat.demo.guardrail;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Moderación de las respuestas del chatbot (app.guardrails.moderation.*), por defecto con
 * gpt-oss-20b en Groq. gpt-oss-safeguard-20b da el mismo resultado, pero en el plan gratuito
 * solo admite 3 consultas por minuto y pasado ese límite las respuestas quedan sin moderar.
 *
 * @param enabled        si está apagada no se hace ninguna llamada extra.
 * @param provider       id del proveedor LLM del registry ("groq", "claude"...). Sirve
 *                       cualquier modelo de chat general: la política va como system prompt.
 * @param model          modelo de moderación; tiene que ser uno que {@code provider} sirva.
 * @param maxAnswerChars las respuestas más largas se moderan hasta este largo.
 */
@ConfigurationProperties(prefix = "app.guardrails.moderation")
public record ModerationProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("groq") String provider,
        @DefaultValue("openai/gpt-oss-20b") String model,
        @DefaultValue("8000") int maxAnswerChars) {

    public static ModerationProperties disabled() {
        return new ModerationProperties(false, "groq", "openai/gpt-oss-20b", 8000);
    }
}
