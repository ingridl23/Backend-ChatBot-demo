package com.chat.demo.service.rag.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.chat.demo.mapper.ConversationMapper;
import com.chat.demo.model.Conversation;
import com.chat.demo.repository.ConversationRepository;
import com.chat.demo.repository.UserRepository;
import com.chat.demo.service.rag.RagService;

@ExtendWith(MockitoExtension.class)
class ConversationServiceImplTest {

    @Mock ConversationRepository conversationRepository;
    @Mock UserRepository userRepository;
    @Mock ConversationMapper mapper;
    @Mock RagService ragService;
    @InjectMocks ConversationServiceImpl service;

    @Test
    void closingAConversationDeactivatesItAndClearsItsChatMemory() {
        Conversation conversation = Conversation.builder().id(7L).status(true).build();
        when(conversationRepository.findById(7L)).thenReturn(Optional.of(conversation));
        when(conversationRepository.save(any(Conversation.class))).thenAnswer(inv -> inv.getArgument(0));

        service.closeConversation(7L);

        assertThat(conversation.getStatus()).isFalse();
        verify(ragService).clearConversationMemory(7L);
    }

    @Test
    void deletingAConversationClearsItsChatMemory() {
        service.delete(7L);

        verify(conversationRepository).deleteById(7L);
        verify(ragService).clearConversationMemory(7L);
    }
}
