package com.chat.demo.dto;

import lombok.Getter;
import lombok.Setter;

/**
 * Proveedor y modelo de los guardrails elegidos desde el panel. Vacío o null = rige
 * application.properties.
 * <p>
 * Prompt Guard necesita un proveedor que sirva un modelo clasificador (Groq:
 * meta-llama/llama-prompt-guard-2-86m); OpenAI y Claude no lo ofrecen. La moderación
 * funciona con cualquier modelo de chat.
 */
@Getter
@Setter
public class GuardrailSettingsRequest {

    private String promptGuardProvider;
    private String promptGuardModel;
    private String moderationProvider;
    private String moderationModel;
}
