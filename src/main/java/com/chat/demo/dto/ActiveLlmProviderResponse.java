package com.chat.demo.dto;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** Un proveedor que el chat está usando, en el orden en que se intenta. */
@Getter
@AllArgsConstructor
public class ActiveLlmProviderResponse {

    private String providerId;
    private String defaultModel;
    private List<String> allowedModels;

    /** PANEL = configurado desde el panel; PROPERTIES = application.properties / variables de entorno. */
    private String source;
}
