package com.chat.demo.dto;

import java.util.List;

import com.chat.demo.model.LlmProviderType;

import lombok.Getter;
import lombok.Setter;

/**
 * Alta o modificación de un proveedor de LLM desde el panel (SUPER_ADMIN).
 * <p>
 * En una modificación, un campo null no cambia nada. Un texto vacío borra el valor del
 * panel y vuelve a regir el de application.properties (si el proveedor existe ahí).
 * <p>
 * Si providerId es uno de application.properties (groq, claude) alcanza con indicar lo que
 * se quiere cambiar (p. ej. solo apiKey). Si es nuevo, providerType, apiKey y defaultModel
 * son obligatorios, y baseUrl también salvo para los conocidos (openai, groq).
 */
@Getter
@Setter
public class LlmProviderRequest {

    /** "openai", "groq"...: minúsculas, números, '-' o '_'. No se puede cambiar después. */
    private String providerId;

    private LlmProviderType providerType;

    /** Se cifra al guardar y nunca se devuelve. Vacío o null = se conserva la actual. */
    private String apiKey;

    /** true = borra la key del panel (vuelve a regir la de application.properties). */
    private Boolean clearApiKey;

    private String baseUrl;

    private String defaultModel;

    /** Modelos que AISettings puede elegir además del default. */
    private List<String> allowedModels;

    /** false = no se envía temperature (p. ej. Claude Opus). */
    private Boolean supportsTemperature;

    /** Mínimo de maxTokens que se envía (Claude: 4096 por el razonamiento). */
    private Integer maxTokensFloor;

    /** Menor = se intenta primero. Los de properties ocupan 10, 20, 30... */
    private Integer priority;

    /** false = el proveedor no se usa (también apaga uno de application.properties). */
    private Boolean enabled;
}
