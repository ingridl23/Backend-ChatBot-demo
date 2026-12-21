package com.chat.demo.llm;

/**
 * Se publica cada vez que {@link LlmProviderRefresher} termina de recargar los proveedores
 * (al arrancar y tras un cambio desde el panel), haya salido bien o no. Los guardrails lo
 * escuchan para releer su configuración.
 */
public class LlmProvidersRefreshedEvent {
}
