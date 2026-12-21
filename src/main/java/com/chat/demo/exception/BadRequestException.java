package com.chat.demo.exception;

import org.springframework.http.HttpStatus;

/** 400: datos de entrada inválidos (archivo no permitido, relación inconsistente, etc.). */
public class BadRequestException extends ApiException {

    public BadRequestException(String message) {
        super(HttpStatus.BAD_REQUEST, message);
    }
}
