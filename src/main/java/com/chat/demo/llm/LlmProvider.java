package com.chat.demo.llm;

import java.util.Set;

import org.springframework.ai.chat.client.ChatClient;

/**
 * Un proveedor de LLM configurado (Groq, Claude...). El resto de la aplicación habla con
 * esta interfaz y nunca con la clase concreta del ChatModel.
 *
 * @param id                  id usado en app.llm.chain y en AISettings.provider (minúsculas)
 * @param chatClient          cliente de Spring AI ya armado sobre el ChatModel del proveedor
 * @param defaultModel        modelo por defecto
 * @param allowedModels       modelos que se pueden elegir (incluye el default)
 * @param supportsTemperature false = no se envía temperature a este proveedor
 * @param maxTokensFloor      mínimo de maxTokens a enviar (ver LlmProperties.Provider)
 */
public record LlmProvider(String id, ChatClient chatClient, String defaultModel, Set<String> allowedModels,
                          boolean supportsTemperature, int maxTokensFloor) {

    public boolean allowsModel(String model) {
        return model != null && allowedModels.contains(model.trim());
    }
}
