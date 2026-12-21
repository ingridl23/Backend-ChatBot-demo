package com.chat.demo.service.rag.impl;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chat.demo.exception.ConflictException;
import com.chat.demo.exception.ResourceNotFoundException;
import com.chat.demo.model.Conversation;
import com.chat.demo.model.Message;
import com.chat.demo.model.SenderType;
import com.chat.demo.model.User;
import com.chat.demo.repository.ConversationRepository;
import com.chat.demo.repository.MessageRepository;
import com.chat.demo.repository.SenderTypeRepository;
import com.chat.demo.repository.UserRepository;
import com.chat.demo.service.rag.ConversationMemoryService;

@Service
public class ConversationMemoryServiceImpl implements ConversationMemoryService {

    public static final String USER_SENDER = "user";
    public static final String ASSISTANT_SENDER = "assistant";
    static final int TITLE_MAX_LENGTH = 60;

    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    private final SenderTypeRepository senderTypeRepository;
    private final UserRepository userRepository;
    private final int maxMessages;

    public ConversationMemoryServiceImpl(ConversationRepository conversationRepository,
                                         MessageRepository messageRepository,
                                         SenderTypeRepository senderTypeRepository,
                                         UserRepository userRepository,
                                         @Value("${app.chat.memory.max-messages:10}") int maxMessages) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
        this.senderTypeRepository = senderTypeRepository;
        this.userRepository = userRepository;
        this.maxMessages = maxMessages;
    }

    @Override
    @Transactional
    public Long resolveConversation(Long conversationId, Long userId, String question) {
        if (conversationId != null) {
            // Ajena o inexistente: mismo 404, para no revelar ids de otros usuarios.
            Conversation conversation = conversationRepository.findByIdAndUserId(conversationId, userId)
                    .orElseThrow(() -> new ResourceNotFoundException("Conversation not found"));
            if (Boolean.FALSE.equals(conversation.getStatus())) {
                throw new ConflictException("Conversation is closed; start a new one");
            }
            return conversation.getId();
        }

        LocalDateTime now = LocalDateTime.now();
        Conversation conversation = Conversation.builder()
                .user(userRepository.getReferenceById(userId))
                .title(title(question))
                .status(true)
                .createdAt(now)
                .updatedAt(now)
                .build();
        return conversationRepository.save(conversation).getId();
    }

    @Override
    @Transactional(readOnly = true)
    public List<org.springframework.ai.chat.messages.Message> history(Long conversationId) {
        if (maxMessages <= 0) {
            return List.of();
        }
        List<Message> latest = new ArrayList<>(messageRepository
                .findByConversationIdOrderByCreatedAtDescIdDesc(conversationId, PageRequest.of(0, maxMessages)));
        Collections.reverse(latest);

        List<org.springframework.ai.chat.messages.Message> history = new ArrayList<>();
        for (Message m : latest) {
            if (m.getContent() == null || m.getContent().isBlank() || m.getSenderType() == null) {
                continue;
            }
            String sender = m.getSenderType().getName().toLowerCase(Locale.ROOT);
            if (USER_SENDER.equals(sender)) {
                history.add(new UserMessage(m.getContent()));
            } else if (ASSISTANT_SENDER.equals(sender) || "bot".equals(sender)) {
                history.add(new AssistantMessage(m.getContent()));
            }
            // Otros tipos (p. ej. "system") no forman parte del historial del modelo.
        }
        return history;
    }

    @Override
    @Transactional
    public void saveExchange(Long conversationId, Long userId, String question, String answer) {
        Conversation conversation = conversationRepository.findById(conversationId)
                .orElseThrow(() -> new ResourceNotFoundException("Conversation not found"));
        User user = userRepository.getReferenceById(userId);
        LocalDateTime now = LocalDateTime.now();

        // Mismo createdAt: el orden lo desempata el id (la pregunta se guarda primero).
        messageRepository.save(Message.builder()
                .conversation(conversation)
                .user(user)
                .senderType(senderType(USER_SENDER))
                .content(question)
                .status(true)
                .createdAt(now)
                .updatedAt(now)
                .build());
        messageRepository.save(Message.builder()
                .conversation(conversation)
                .senderType(senderType(ASSISTANT_SENDER))
                .content(answer)
                .status(true)
                .createdAt(now)
                .updatedAt(now)
                .build());

        conversation.setUpdatedAt(now);
    }

    // Los crea SenderTypeSeedRunner; el orElseGet cubre una base donde se hayan borrado.
    private SenderType senderType(String name) {
        return senderTypeRepository.findFirstByNameIgnoreCase(name)
                .orElseGet(() -> senderTypeRepository.save(SenderType.builder().name(name).build()));
    }

    static String title(String question) {
        String compact = question == null ? "" : question.strip().replaceAll("\\s+", " ");
        if (compact.isEmpty()) {
            return "Nueva conversación";
        }
        return compact.length() <= TITLE_MAX_LENGTH ? compact : compact.substring(0, TITLE_MAX_LENGTH - 1) + "…";
    }
}
