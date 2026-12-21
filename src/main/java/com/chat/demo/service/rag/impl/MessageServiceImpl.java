package com.chat.demo.service.rag.impl;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

import com.chat.demo.dto.MessageRequest;
import com.chat.demo.mapper.MessageMapper;
import com.chat.demo.model.Conversation;
import com.chat.demo.model.Message;
import com.chat.demo.model.SenderType;
import com.chat.demo.model.User;
import com.chat.demo.repository.ConversationRepository;
import com.chat.demo.repository.MessageRepository;
import com.chat.demo.repository.SenderTypeRepository;
import com.chat.demo.repository.UserRepository;
import com.chat.demo.security.CurrentUserProvider;
import com.chat.demo.service.rag.MessageService;
import lombok.RequiredArgsConstructor;
import com.chat.demo.exception.ResourceNotFoundException;

/**
 * Los mensajes heredan el alcance de su conversación: solo el dueño de la conversación
 * o un ADMIN de la misma organización puede leerlos o modificarlos.
 */
@Service
@RequiredArgsConstructor
public class MessageServiceImpl implements MessageService {

    public static final String USER_SENDER_TYPE = ConversationMemoryServiceImpl.USER_SENDER;

    private final MessageRepository mensajeRepo;
    private final MessageMapper mapper;
    private final UserRepository userRepository;
    private final ConversationRepository conversationRepository;
    private final SenderTypeRepository senderTypeRepository;
    private final CurrentUserProvider currentUserProvider;

    private Conversation loadAccessibleConversation(Long conversationId) {
        Conversation conversation = conversationRepository
                .findByIdAndUserOrganizationId(conversationId, currentUserProvider.organizationId())
                .orElseThrow(() -> new ResourceNotFoundException("Conversation not found"));
        currentUserProvider.assertOwnerOrOrgAdmin(conversation.getUser());
        return conversation;
    }

    private Message loadAccessible(Long id) {
        Message message = mensajeRepo
                .findByIdAndConversationUserOrganizationId(id, currentUserProvider.organizationId())
                .orElseThrow(() -> new ResourceNotFoundException("Message not found"));
        currentUserProvider.assertOwnerOrOrgAdmin(message.getConversation().getUser());
        return message;
    }

    @Override
    public MessageRequest save(MessageRequest message) {
        // El autor siempre es el usuario autenticado, no el userId del body.
        User user = currentUserProvider.requireUser();

        Conversation conversation = loadAccessibleConversation(message.getConversationId());

        // El tipo de emisor lo decide el servidor: los mensajes creados por la API siempre
        // son del usuario. Se ignora senderTypeId del body para que un cliente no pueda
        // guardar mensajes haciéndose pasar por el bot/sistema (SenderTypeSeedRunner crea la fila).
        SenderType senderType = senderTypeRepository.findFirstByNameIgnoreCase(USER_SENDER_TYPE)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "SenderType '" + USER_SENDER_TYPE + "' not found in sender_types"));

        Message entity = mapper.toEntity(message);
        entity.setUser(user);
        entity.setConversation(conversation);
        entity.setSenderType(senderType);
        entity.setCreatedAt(LocalDateTime.now());
        entity.setUpdatedAt(LocalDateTime.now());

        return mapper.toResponse(mensajeRepo.save(entity));
    }

    @Override
    public MessageRequest update(Long id, MessageRequest message) {
        Message entity = loadAccessible(id);

        entity.setTitle(message.getTitle());
        entity.setContent(message.getContent());
        entity.setMetadata(message.getMetadata());
        entity.setUpdatedAt(LocalDateTime.now());

        if (message.getStatus() != null) {
            entity.setStatus(message.getStatus());
        }

        return mapper.toResponse(mensajeRepo.save(entity));
    }

    @Override
    public Optional<MessageRequest> findById(Long id) {
        return Optional.of(mapper.toResponse(loadAccessible(id)));
    }

    @Override
    public Optional<MessageRequest> findByTitle(String title) {
        // Solo entre los mensajes del propio usuario.
        return mensajeRepo.findFirstByTitleAndUserId(title, currentUserProvider.requireUser().getId())
                .map(mapper::toResponse);
    }

    @Override
    public List<MessageRequest> findByConversation(Long conversationId) {
        loadAccessibleConversation(conversationId);
        return mensajeRepo.findByConversationId(conversationId).stream()
                .map(mapper::toResponse)
                .toList();
    }

    @Override
    public List<MessageRequest> findByUser(Long userId) {
        User target = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        currentUserProvider.assertOwnerOrOrgAdmin(target);
        return mensajeRepo.findByUserId(userId).stream()
                .map(mapper::toResponse)
                .toList();
    }

    @Override
    public void delete(Long id) {
        mensajeRepo.delete(loadAccessible(id));
    }
}
