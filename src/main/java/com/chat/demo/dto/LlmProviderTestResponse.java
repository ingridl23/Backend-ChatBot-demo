package com.chat.demo.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** Resultado de probar un proveedor con una llamada mínima. */
@Getter
@AllArgsConstructor
public class LlmProviderTestResponse {

    private boolean ok;
    private String providerId;
    private String model;

    /** Duración de la llamada; null si no se llegó a llamar. */
    private Long latencyMs;

    /** Respuesta del modelo si salió bien; el motivo si falló (sin la API key). */
    private String message;
}
