package com.chat.demo.model;

/**
 * Cómo terminó una consulta al chat (query_logs.outcome). Las que no son ANSWERED son las
 * "preguntas sin respuesta satisfactoria" del panel de estadísticas.
 */
public enum QueryOutcome {
    /** El modelo respondió con contexto de documentos y la respuesta se guardó. */
    ANSWERED,
    /** El modelo respondió, pero no se encontró ningún fragmento de documento para la pregunta. */
    NO_CONTEXT,
    /** Los guardrails de entrada bloquearon la pregunta (no llegó al modelo). */
    BLOCKED,
    /** La respuesta se descartó: la rechazó la moderación o filtraba instrucciones internas. */
    MODERATED,
    /** Fallaron todos los proveedores o se cortó la respuesta. */
    ERROR
}
