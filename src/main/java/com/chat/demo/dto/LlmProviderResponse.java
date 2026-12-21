package com.chat.demo.dto;

import java.time.LocalDateTime;
import java.util.List;

import com.chat.demo.model.LlmProviderType;

import lombok.Getter;
import lombok.Setter;

/** Proveedor cargado en el panel. La API key nunca se devuelve: solo sus últimos caracteres. */
@Getter
@Setter
public class LlmProviderResponse {

    private Long id;
    private String providerId;
    private LlmProviderType providerType;

    /** Por ejemplo "••••a1b2"; null si el panel no tiene key (se usa la de properties). */
    private String apiKeyMasked;

    private String baseUrl;
    private String defaultModel;

    /** null = se heredan los de application.properties. */
    private List<String> allowedModels;

    private Boolean supportsTemperature;
    private Integer maxTokensFloor;
    private Integer priority;
    private Boolean enabled;

    /** true si este proveedor existe también en application.properties (la fila lo reemplaza). */
    private boolean overridesProperties;

    /** true si el chat lo está usando con lo cargado en el panel. */
    private boolean inUse;

    /** Por qué no se pudo usar lo cargado (falta un dato, la key no se descifra...), o null. */
    private String error;

    private LocalDateTime updatedAt;
}
