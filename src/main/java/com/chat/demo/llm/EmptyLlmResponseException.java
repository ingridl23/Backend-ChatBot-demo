package com.chat.demo.llm;

/**
 * El proveedor respondió sin texto. Se trata como una falla del proveedor (se intenta con el
 * siguiente de la cadena) en lugar de devolverle al usuario una respuesta vacía.
 */
public class EmptyLlmResponseException extends RuntimeException {

    public EmptyLlmResponseException(String providerId) {
        super("LLM provider '" + providerId + "' returned an empty response");
    }
}
