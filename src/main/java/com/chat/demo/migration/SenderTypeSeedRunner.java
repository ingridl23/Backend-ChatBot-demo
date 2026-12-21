package com.chat.demo.migration;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import com.chat.demo.model.SenderType;
import com.chat.demo.repository.SenderTypeRepository;
import com.chat.demo.service.rag.impl.ConversationMemoryServiceImpl;

import lombok.RequiredArgsConstructor;

/**
 * Garantiza que existan los tipos de emisor "user" y "assistant" en sender_types:
 * MessageServiceImpl.save() asigna "user" a todo mensaje creado por la API, y la memoria del
 * chat (ConversationMemoryServiceImpl) guarda cada pregunta como "user" y cada respuesta
 * como "assistant".
 * Es idempotente: si ya hay una fila con ese nombre (sin importar mayúsculas) no hace nada,
 * así que es seguro en entornos donde la tabla ya tiene datos.
 * Corre en todos los perfiles porque el proyecto no usa Flyway/Liquibase.
 */
@Component
@RequiredArgsConstructor
public class SenderTypeSeedRunner implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(SenderTypeSeedRunner.class);

    static final List<String> REQUIRED_SENDER_TYPES = List.of(
            ConversationMemoryServiceImpl.USER_SENDER,
            ConversationMemoryServiceImpl.ASSISTANT_SENDER);

    private final SenderTypeRepository senderTypeRepository;

    @Override
    public void run(String... args) {
        for (String name : REQUIRED_SENDER_TYPES) {
            if (senderTypeRepository.findFirstByNameIgnoreCase(name).isPresent()) {
                continue;
            }
            senderTypeRepository.save(SenderType.builder().name(name).build());
            log.info("sender_types: se creó el tipo de emisor '{}'", name);
        }
    }
}
