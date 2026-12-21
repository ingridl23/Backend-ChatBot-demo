package com.chat.demo.dto;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** Todo lo que la pantalla de proveedores necesita en una sola llamada. */
@Getter
@AllArgsConstructor
public class LlmProvidersOverviewResponse {

    /** false = falta LLM_CREDENTIALS_KEY en el servidor: no se pueden guardar API keys. */
    private boolean credentialsKeyConfigured;

    /** Proveedores que usa el chat ahora, en orden de prioridad. */
    private List<ActiveLlmProviderResponse> activeChain;

    /** Filas cargadas en el panel (habilitadas o no). */
    private List<LlmProviderResponse> panelProviders;

    /** Ids definidos en application.properties (groq, claude), habilitados o no. */
    private List<String> propertiesProviders;
}
