package com.chat.demo.guardrail;

/**
 * Un dato que configura un administrador (por ejemplo la personalidad del chatbot) intenta
 * desactivar o contradecir las reglas de seguridad de la plataforma. Se responde 400.
 */
public class GuardrailViolationException extends RuntimeException {

    public GuardrailViolationException(String message) {
        super(message);
    }
}
