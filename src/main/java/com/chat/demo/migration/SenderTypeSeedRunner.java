package com.chat.demo.migration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import com.chat.demo.model.SenderType;
import com.chat.demo.repository.SenderTypeRepository;
import com.chat.demo.service.rag.impl.MessageServiceImpl;

import lombok.RequiredArgsConstructor;

/**
 * Garantiza que exista el tipo de emisor "user" en sender_types, que
 * MessageServiceImpl.save() asigna a todo mensaje creado por la API.
 * Es idempotente: si ya hay una fila con ese nombre (sin importar mayúsculas)
 * no hace nada, así que es seguro en entornos donde la tabla ya tiene datos.
 * Corre en todos los perfiles porque el proyecto no usa Flyway/Liquibase.
 */
@Component
@RequiredArgsConstructor
public class SenderTypeSeedRunner implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(SenderTypeSeedRunner.class);

    private static final String USER_SENDER_TYPE = MessageServiceImpl.USER_SENDER_TYPE;

    private final SenderTypeRepository senderTypeRepository;

    @Override
    public void run(String... args) {
        if (senderTypeRepository.findByNameIgnoreCase(USER_SENDER_TYPE).isPresent()) {
            return;
        }
        senderTypeRepository.save(SenderType.builder().name(USER_SENDER_TYPE).build());
        log.info("sender_types: se creó el tipo de emisor '{}'", USER_SENDER_TYPE);
    }
}
