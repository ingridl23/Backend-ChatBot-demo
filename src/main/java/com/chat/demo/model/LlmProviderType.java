package com.chat.demo.model;

/**
 * Cómo se habla con un proveedor de LLM.
 * <ul>
 *   <li>OPENAI_COMPATIBLE: API de chat de OpenAI (OpenAI, Groq, OpenRouter, Mistral,
 *       Together...). Solo cambian la URL base y la API key.</li>
 *   <li>ANTHROPIC: Claude, con el SDK oficial de Anthropic.</li>
 * </ul>
 * Para sumar otro tipo: agregar el valor acá y su caso en DynamicChatClientFactory.
 */
public enum LlmProviderType {
    OPENAI_COMPATIBLE,
    ANTHROPIC
}
