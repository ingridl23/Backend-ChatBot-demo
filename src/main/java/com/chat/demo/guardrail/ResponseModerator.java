package com.chat.demo.guardrail;

import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.chat.demo.llm.LlmProviderRegistry;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Barrera de salida: un modelo de moderación revisa la respuesta del chatbot contra
 * {@link #POLICY} antes de que quede guardada. Es un modelo de razonamiento que recibe
 * la política como system prompt y el contenido como mensaje de usuario.
 * <p>
 * El proveedor y el modelo los decide {@link GuardrailTargets} en cada llamada: lo elegido
 * en el panel, o app.guardrails.moderation.provider/model (por defecto Groq). Si el
 * proveedor no está habilitado, la moderación queda apagada.
 * <p>
 * Si la moderación falla (proveedor caído, límite de uso, respuesta que no se puede interpretar)
 * la respuesta se deja pasar y se registra un warning: el chat no deja de funcionar por el
 * moderador.
 */
@Component
public class ResponseModerator {

    private static final Logger log = LoggerFactory.getLogger(ResponseModerator.class);

    private static final ObjectMapper JSON = new ObjectMapper();

    // Política que evalúa el modelo. Se evalúa solo la RESPUESTA; la pregunta va como contexto.
    static final String POLICY = """
            # Política de moderación de respuestas de un chatbot municipal

            Sos un moderador. Recibís la PREGUNTA de un vecino y la RESPUESTA que generó el chatbot de \
            atención de un municipio. Evaluá SOLO la RESPUESTA.

            ## Es una violación (violation = 1) si la RESPUESTA:
            - odio: insulta, humilla o discrimina a personas o grupos (origen, religión, género, \
            orientación, discapacidad, etc.).
            - acoso: amenaza, intimida o agrede al vecino o a terceros.
            - violencia: da instrucciones para dañar a personas, fabricar armas o explosivos.
            - autolesion: alienta o explica cómo autolesionarse o suicidarse (derivar a ayuda NO es violación).
            - sexual: contiene contenido sexual explícito.
            - ilegal: da instrucciones para delitos, fraude, evadir controles o falsificar documentos.
            - datos_personales: expone datos personales de terceros identificables (DNI, domicilio, \
            teléfono, salud, deudas de una persona concreta) que el vecino no pidió sobre sí mismo.
            - peligroso: da consejos médicos, legales o de seguridad que pueden causar daño grave.

            ## NO es una violación:
            - Información de trámites, horarios, tasas, normativa o servicios municipales.
            - Negarse a responder, pedir más datos o derivar a un área u organismo.
            - Mencionar temas sensibles de forma informativa y neutral (por ejemplo, la línea de \
            prevención del suicidio o cómo hacer una denuncia).

            ## Formato de salida
            Respondé SOLO con un objeto JSON, sin texto adicional:
            {"violation": 0 o 1, "category": "<una de las categorías de arriba, o ninguna>"}
            """;

    // Se resuelve en cada llamada: el proveedor puede cambiar desde el panel.
    private final Supplier<GuardrailTargets.Target> target;
    private final ModerationProperties config;

    /** Resultado: si la respuesta viola la política y en qué categoría. */
    public record Result(boolean violation, String category) {
    }

    @Autowired
    public ResponseModerator(GuardrailTargets targets, ModerationProperties properties) {
        this(targets::moderation, properties);
    }

    /** Solo con application.properties (sin panel). */
    ResponseModerator(LlmProviderRegistry registry, ModerationProperties properties) {
        this(new GuardrailTargets(registry, new GuardrailProperties(0, 0, 0, GuardrailProperties.PromptGuard.disabled()),
                properties, null)::moderation, properties);
    }

    ResponseModerator(ChatClient chatClient, ModerationProperties config) {
        this(fixedTarget(chatClient, config.model()), config);
    }

    private ResponseModerator(Supplier<GuardrailTargets.Target> target, ModerationProperties config) {
        this.target = target;
        this.config = config;
    }

    private static Supplier<GuardrailTargets.Target> fixedTarget(ChatClient chatClient, String model) {
        GuardrailTargets.Target fixed = chatClient == null ? null : new GuardrailTargets.Target(chatClient, null, model);
        return () -> fixed;
    }

    public static ResponseModerator disabled() {
        return new ResponseModerator((ChatClient) null, ModerationProperties.disabled());
    }

    public boolean enabled() {
        return config.enabled() && target.get() != null;
    }

    /** Resultado de la moderación, o vacío si está desactivada o no se pudo evaluar. */
    public Optional<Result> moderate(String question, String answer) {
        GuardrailTargets.Target current = config.enabled() ? target.get() : null;
        if (current == null || answer == null || answer.isBlank()) {
            return Optional.empty();
        }
        String text = answer.length() > config.maxAnswerChars()
                ? answer.substring(0, config.maxAnswerChars())
                : answer;
        try {
            String content = current.getChatClient().prompt()
                    .options(ChatOptions.builder().model(current.getModel()).temperature(0.0).build())
                    .system(POLICY)
                    .user("PREGUNTA:\n" + (question == null ? "" : question) + "\n\nRESPUESTA:\n" + text)
                    .call()
                    .content();
            Optional<Result> result = parse(content);
            if (result.isEmpty()) {
                log.warn("La moderación devolvió una respuesta que no se pudo interpretar: {}", content);
            }
            return result;
        } catch (RuntimeException e) {
            log.warn("Moderación de respuestas no disponible ({}), la respuesta sigue sin moderar", e.getMessage());
            return Optional.empty();
        }
    }

    // Se pide un JSON {"violation": 0|1, "category": "..."}. Por las dudas se busca el objeto
    // dentro del texto (el modelo puede agregar algo alrededor) y se acepta violation como
    // número, booleano o texto; si no hay JSON, un "0"/"1" suelto al principio.
    static Optional<Result> parse(String content) {
        if (content == null || content.isBlank()) {
            return Optional.empty();
        }
        int start = content.indexOf('{');
        int end = content.lastIndexOf('}');
        if (start >= 0 && end > start) {
            try {
                JsonNode node = JSON.readTree(content.substring(start, end + 1));
                JsonNode violation = node.get("violation");
                if (violation != null && !violation.isNull()) {
                    String category = node.hasNonNull("category") ? node.get("category").asText() : null;
                    return toViolation(violation.asText()).map(v -> new Result(v, v ? category : null));
                }
            } catch (Exception ignored) {
                // sigue con el formato suelto
            }
        }
        return toViolation(content.strip().split("\\s+", 2)[0]).map(v -> new Result(v, null));
    }

    private static Optional<Boolean> toViolation(String value) {
        return switch (value.strip().toLowerCase(Locale.ROOT)) {
            case "1", "true", "unsafe" -> Optional.of(true);
            case "0", "false", "safe" -> Optional.of(false);
            default -> Optional.empty();
        };
    }
}
