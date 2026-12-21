package com.chat.demo.service.rag;

import java.util.List;

import org.springframework.ai.chat.messages.Message;

/**
 * Memoria del chat por conversación, persistida en las tablas conversations/messages
 * (sobrevive a reinicios y se comparte entre instancias). Es también el historial que se
 * muestra en el front: no hay una segunda copia en memoria ni en otra tabla.
 */
public interface ConversationMemoryService {

    /**
     * Conversación en la que se responde la pregunta: la indicada (tiene que ser del usuario
     * y estar abierta: 404 / 409 si no) o, si {@code conversationId} es null, una nueva con
     * la pregunta como título.
     */
    Long resolveConversation(Long conversationId, Long userId, String question);

    /** Últimos mensajes de la conversación, del más viejo al más nuevo, listos para el prompt. */
    List<Message> history(Long conversationId);

    /** Guarda la pregunta y la respuesta (solo se llama si el modelo respondió). */
    void saveExchange(Long conversationId, Long userId, String question, String answer);
}
