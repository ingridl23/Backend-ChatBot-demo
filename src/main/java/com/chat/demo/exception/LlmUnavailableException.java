package com.chat.demo.exception;

import org.springframework.http.HttpStatus;

/** 503: ningún proveedor de LLM de la cadena pudo responder. */
public class LlmUnavailableException extends ApiException {

    public LlmUnavailableException(Throwable lastError) {
        super(HttpStatus.SERVICE_UNAVAILABLE, "The AI service is temporarily unavailable. Try again later.");
        if (lastError != null) {
            initCause(lastError);
        }
    }
}
