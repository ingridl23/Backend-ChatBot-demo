package com.chat.demo.dto;
import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ChatResponse {
	@NotBlank
	 private String answer;
	@NotNull
	    private List<String> sources;

	// Qué respondió: útil para el front (p. ej. mostrar "respondido por...") y para
	// auditar cuándo se usa el proveedor de respaldo.
	// Conversación en la que quedó guardado el intercambio (la nueva si la request no traía una).
	private Long conversationId;

	private String provider;
	private String model;
	private Usage usage;

	public record Usage(Integer promptTokens, Integer completionTokens) {}
}
