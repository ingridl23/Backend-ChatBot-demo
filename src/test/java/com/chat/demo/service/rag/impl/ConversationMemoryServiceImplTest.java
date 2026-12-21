package com.chat.demo.service.rag.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.data.domain.Pageable;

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

class ConversationMemoryServiceImplTest {

    private final ConversationRepository conversations = mock(ConversationRepository.class);
    private final MessageRepository messages = mock(MessageRepository.class);
    private final SenderTypeRepository senderTypes = mock(SenderTypeRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final ConversationMemoryServiceImpl service =
            new ConversationMemoryServiceImpl(conversations, messages, senderTypes, users, 10);

    private final SenderType userSender = SenderType.builder().id(1L).name("USER").build();
    private final SenderType assistantSender = SenderType.builder().id(2L).name("assistant").build();

    @Test
    void usesTheCallersOpenConversation() {
        when(conversations.findByIdAndUserId(5L, 7L))
                .thenReturn(Optional.of(Conversation.builder().id(5L).status(true).build()));
        assertEquals(5L, service.resolveConversation(5L, 7L, "hola"));
    }

    @Test
    void foreignOrMissingConversationIs404() {
        when(conversations.findByIdAndUserId(5L, 7L)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> service.resolveConversation(5L, 7L, "hola"));
    }

    @Test
    void closedConversationIs409() {
        when(conversations.findByIdAndUserId(5L, 7L))
                .thenReturn(Optional.of(Conversation.builder().id(5L).status(false).build()));
        assertThrows(ConflictException.class, () -> service.resolveConversation(5L, 7L, "hola"));
    }

    @Test
    void createsAConversationWhenNoneIsGiven() {
        User owner = User.builder().id(7L).build();
        when(users.getReferenceById(7L)).thenReturn(owner);
        when(conversations.save(any(Conversation.class))).thenAnswer(inv -> {
            Conversation c = inv.getArgument(0);
            c.setId(42L);
            return c;
        });

        Long id = service.resolveConversation(null, 7L, "  ¿Cuál es el horario   de atención al público? ");

        assertEquals(42L, id);
        ArgumentCaptor<Conversation> saved = ArgumentCaptor.forClass(Conversation.class);
        verify(conversations).save(saved.capture());
        assertSame(owner, saved.getValue().getUser());
        assertEquals("¿Cuál es el horario de atención al público?", saved.getValue().getTitle());
        assertTrue(saved.getValue().getStatus());
    }

    @Test
    void longQuestionsAreTruncatedForTheTitle() {
        String title = ConversationMemoryServiceImpl.title("a".repeat(200));
        assertEquals(ConversationMemoryServiceImpl.TITLE_MAX_LENGTH, title.length());
    }

    @Test
    void historyIsOldestFirstAndMapsSenders() {
        LocalDateTime t = LocalDateTime.now();
        // El repositorio devuelve del más nuevo al más viejo.
        when(messages.findByConversationIdOrderByCreatedAtDescIdDesc(eq(5L), any(Pageable.class))).thenReturn(List.of(
                Message.builder().id(4L).content("respuesta 2").senderType(assistantSender).createdAt(t).build(),
                Message.builder().id(3L).content("pregunta 2").senderType(userSender).createdAt(t).build(),
                Message.builder().id(2L).content("respuesta 1").senderType(SenderType.builder().name("BOT").build()).createdAt(t).build(),
                Message.builder().id(1L).content("pregunta 1").senderType(userSender).createdAt(t).build()));

        var history = service.history(5L);

        assertEquals(4, history.size());
        assertInstanceOf(UserMessage.class, history.get(0));
        assertEquals("pregunta 1", history.get(0).getText());
        assertInstanceOf(AssistantMessage.class, history.get(1));
        assertEquals("respuesta 2", history.get(3).getText());
    }

    @Test
    void saveExchangeStoresQuestionThenAnswer() {
        Conversation conversation = Conversation.builder().id(5L).status(true).build();
        when(conversations.findById(5L)).thenReturn(Optional.of(conversation));
        when(users.getReferenceById(7L)).thenReturn(User.builder().id(7L).build());
        when(senderTypes.findFirstByNameIgnoreCase("user")).thenReturn(Optional.of(userSender));
        when(senderTypes.findFirstByNameIgnoreCase("assistant")).thenReturn(Optional.of(assistantSender));

        service.saveExchange(5L, 7L, "pregunta", "respuesta");

        ArgumentCaptor<Message> saved = ArgumentCaptor.forClass(Message.class);
        verify(messages, times(2)).save(saved.capture());
        assertEquals("pregunta", saved.getAllValues().get(0).getContent());
        assertSame(userSender, saved.getAllValues().get(0).getSenderType());
        assertEquals("respuesta", saved.getAllValues().get(1).getContent());
        assertSame(assistantSender, saved.getAllValues().get(1).getSenderType());
        assertSame(conversation, saved.getAllValues().get(1).getConversation());
    }
}
