package com.chat.demo.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class AISettingsRequest {
	
	// Opcionales (el panel no los pide): vacíos = la cadena de app.llm.chain (Claude primero,
	// Groq de respaldo) con el modelo por defecto de cada proveedor. Si vienen, los valida
	// LlmOptionsResolver.validate (proveedor configurado, modelo permitido).
	private String modelName;
	@NotNull
    private Long organizationId;
	// Opcional: si se especifica, esta configuración solo aplica a esa área
	// (permite un tono/saludo distinto por área). Nulo = configuración por defecto de la organización.
	private Long areaId;
	@NotNull
    private Double temperature;
    
    
    // Personalidad: nombre, tono y estilo (el panel guarda acá también el saludo).
    @NotBlank
    private String systemPrompt;
    // Opcional: información y criterios de la organización que el bot usa al responder
    // (horarios, derivaciones...). No puede modificar las reglas de la plataforma.
    private String adminInstructions;
    @NotNull 
    private Integer maxTokens;
    private String provider;
    @NotNull
    private Boolean active;
}
