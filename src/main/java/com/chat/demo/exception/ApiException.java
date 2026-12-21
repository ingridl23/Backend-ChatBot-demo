package com.chat.demo.exception;

import org.springframework.http.HttpStatus;

/**
 * Base de las excepciones de dominio: cada una sabe con qué status HTTP responder y su
 * mensaje se devuelve al cliente (no debe contener datos internos).
 */
public abstract class ApiException extends RuntimeException {

    private final HttpStatus status;

    protected ApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
