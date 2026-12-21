package com.chat.demo.exception;

import org.springframework.http.HttpStatus;

/** 409: la operación choca con el estado actual del recurso (p. ej. conversación cerrada). */
public class ConflictException extends ApiException {

    public ConflictException(String message) {
        super(HttpStatus.CONFLICT, message);
    }
}
