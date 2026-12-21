package com.chat.demo.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;

import lombok.Getter;

/**
 * Evento del SSE de /api/chat/ask/stream. Cada uno sale como {@code event: <type>} y en
 * {@code data:} los campos no nulos serializados a JSON.
 *
 * Secuencia normal: meta -> delta (uno o más) -> done. Si algo falla una vez abierto el
 * stream, en lugar de done llega un único error y el stream se cierra.
 *
 * Si la moderación rechaza la respuesta ya enviada, antes de done llega un replace: el front
 * tiene que reemplazar todo el texto mostrado de esa respuesta por el de replace (no se guarda
 * en el historial). Un front que lo ignore igual recibe done.
 *
 * El texto va dentro de JSON (y no crudo en data:) para que se conserven los espacios
 * iniciales y los saltos de línea de cada fragmento.
 *
 * Se crea solo con los métodos estáticos (meta, delta, done, error).
 */
@Getter
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ChatStreamEvent {

    public static final String TYPE_META = "meta";
    public static final String TYPE_DELTA = "delta";
    public static final String TYPE_REPLACE = "replace";
    public static final String TYPE_DONE = "done";
    public static final String TYPE_ERROR = "error";

    /** Ningún proveedor pudo responder (equivale al 503 de /ask). */
    public static final String ERROR_LLM_UNAVAILABLE = "LLM_UNAVAILABLE";
    /** El proveedor falló a mitad de la respuesta; ya no se puede cambiar de proveedor. */
    public static final String ERROR_STREAM_INTERRUPTED = "STREAM_INTERRUPTED";
    /** Cualquier otra falla. */
    public static final String ERROR_INTERNAL = "INTERNAL_ERROR";

    // Va en "event:", no en el JSON.
    @JsonIgnore
    private final String type;

    private Long conversationId;   // meta, done
    private String text;           // delta, replace
    private String provider;       // done
    private String model;          // done
    private String code;           // error
    private String message;        // error
    private Boolean partial;       // error: ya se habían enviado fragmentos

    private ChatStreamEvent(String type) {
        this.type = type;
    }

    /** Primer evento: la conversación a la que pertenece la respuesta (nueva o existente). */
    public static ChatStreamEvent meta(Long conversationId) {
        ChatStreamEvent event = new ChatStreamEvent(TYPE_META);
        event.conversationId = conversationId;
        return event;
    }

    /** Un fragmento de la respuesta, en orden. */
    public static ChatStreamEvent delta(String text) {
        ChatStreamEvent event = new ChatStreamEvent(TYPE_DELTA);
        event.text = text;
        return event;
    }

    /** La respuesta ya enviada fue rechazada por la moderación: reemplazarla toda por {@code text}. */
    public static ChatStreamEvent replace(String text) {
        ChatStreamEvent event = new ChatStreamEvent(TYPE_REPLACE);
        event.text = text;
        return event;
    }

    /** Fin correcto: la respuesta completa ya quedó guardada en el historial (salvo un replace previo). */
    public static ChatStreamEvent done(Long conversationId, String provider, String model) {
        ChatStreamEvent event = new ChatStreamEvent(TYPE_DONE);
        event.conversationId = conversationId;
        event.provider = provider;
        event.model = model;
        return event;
    }

    /**
     * Fin con error. Si {@code partial} es true la respuesta quedó cortada y no se guardó
     * en el historial.
     */
    public static ChatStreamEvent error(String code, String message, boolean partial) {
        ChatStreamEvent event = new ChatStreamEvent(TYPE_ERROR);
        event.code = code;
        event.message = message;
        event.partial = partial;
        return event;
    }
}
