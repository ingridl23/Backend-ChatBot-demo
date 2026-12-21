package com.chat.demo.dto;

import lombok.Getter;
import lombok.Setter;

/**
 * Configuración de los guardrails: lo elegido en el panel (null = nada) y lo que rige en
 * la práctica (panel o, si no, application.properties).
 */
@Getter
@Setter
public class GuardrailSettingsResponse {

    // Elegido en el panel.
    private String promptGuardProvider;
    private String promptGuardModel;
    private String moderationProvider;
    private String moderationModel;

    // Lo que rige.
    /** Encendido en application.properties (PROMPT_GUARD_ENABLED). */
    private boolean promptGuardEnabled;
    private String effectivePromptGuardProvider;
    private String effectivePromptGuardModel;
    /** false = su proveedor no está habilitado: Prompt Guard no corre. */
    private boolean promptGuardAvailable;

    /** Encendida en application.properties (RESPONSE_MODERATION_ENABLED). */
    private boolean moderationEnabled;
    private String effectiveModerationProvider;
    private String effectiveModerationModel;
    /** false = su proveedor no está habilitado: la moderación no corre. */
    private boolean moderationAvailable;
}
