package com.chat.demo.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ChatRequest {

    // Tope de largo: cada caracter termina en el prompt del LLM (costo y abuso).
    @NotBlank
    @Size(max = 2000)
    private String question;

    // Conversación en la que se pregunta: tiene que ser del usuario y estar abierta (404 /
    // 409 si no). Si no se manda, el backend crea una nueva y devuelve su id (campo
    // conversationId de la respuesta en /ask, header X-Conversation-Id en /ask/stream).
    private Long conversationId;

    // Estos campos los sobreescribe el controller desde el token JWT,
    // no se toman del body enviado por el cliente.
    private Long organizationId;
    private Long userId;
    private Long areaId;
}
