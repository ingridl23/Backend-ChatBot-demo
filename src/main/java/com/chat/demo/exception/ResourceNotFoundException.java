package com.chat.demo.exception;

import org.springframework.http.HttpStatus;

/** 404: el recurso no existe o no pertenece a la organización del usuario. */
public class ResourceNotFoundException extends ApiException {

    public ResourceNotFoundException(String message) {
        super(HttpStatus.NOT_FOUND, message);
    }
}
