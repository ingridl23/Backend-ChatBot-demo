package com.chat.demo.service.rag.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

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

@ExtendWith(MockitoExtension.class)
class MessageServiceImplTest {

    @Mock MessageRepository messageRepository;
    @Mock UserRepository userRepository;
    @Mock ConversationRepository conversationRepository;
    @Mock SenderTypeRepository senderTypeRepository;
    @Mock CurrentUserProvider currentUserProvider;

    MessageServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new MessageServiceImpl(messageRepository, new MessageMapper(), userRepository,
                conversationRepository, senderTypeRepository, currentUserProvider);
    }

    // Usuario autenticado (id 1, organización 5) dueño de la conversación 10.
    private void givenOwnConversation() {
        User user = User.builder().id(1L).build();
        when(currentUserProvider.requireUser()).thenReturn(user);
        when(currentUserProvider.organizationId()).thenReturn(5L);
        when(conversationRepository.findByIdAndUserOrganizationId(10L, 5L))
                .thenReturn(Optional.of(Conversation.builder().id(10L).user(user).build()));
    }

    private MessageRequest request(Long senderTypeId) {
        return new MessageRequest(1L, "titulo", "contenido", null, senderTypeId, 10L, true);
    }

    @Test
    void saveIgnoresSenderTypeFromBodyAndUsesUserType() {
        SenderType userType = SenderType.builder().id(1L).name("USER").build();
        givenOwnConversation();
        when(senderTypeRepository.findFirstByNameIgnoreCase(MessageServiceImpl.USER_SENDER_TYPE))
                .thenReturn(Optional.of(userType));
        when(messageRepository.save(any(Message.class))).thenAnswer(inv -> inv.getArgument(0));

        // El cliente intenta guardar el mensaje como si fuera del bot (id 2)
        MessageRequest saved = service.save(request(2L));

        ArgumentCaptor<Message> captor = ArgumentCaptor.forClass(Message.class);
        verify(messageRepository).save(captor.capture());
        assertThat(captor.getValue().getSenderType()).isSameAs(userType);
        assertThat(saved.getSenderTypeId()).isEqualTo(1L);
        verify(senderTypeRepository, never()).findById(anyLong());
    }

    @Test
    void saveFailsClearlyWhenUserSenderTypeIsMissing() {
        givenOwnConversation();
        when(senderTypeRepository.findFirstByNameIgnoreCase(MessageServiceImpl.USER_SENDER_TYPE))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.save(request(null)))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("sender_types");
        verify(messageRepository, never()).save(any());
    }
}
