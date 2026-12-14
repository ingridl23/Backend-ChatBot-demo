package com.chat.demo.service.rag.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.vectorstore.VectorStore;

import com.chat.demo.dto.ChatRequest;
import com.chat.demo.repository.DocumentChunkRepository;
import com.chat.demo.repository.DocumentRepository;
import com.chat.demo.service.rag.AISettingsService;

import reactor.core.publisher.Flux;

/**
 * askStream usa la misma memoria por conversación que ask(): manda el historial previo y,
 * solo si el stream termina bien, guarda la pregunta y la respuesta completa.
 */
class RagServiceImplStreamMemoryTest {

    private static final String KEY = "conversation-5";

    private ChatMemory chatMemory;
    private ChatClient.ChatClientRequestSpec spec;
    private ChatClient.StreamResponseSpec stream;
    private RagServiceImpl service;

    @BeforeEach
    void setUp() {
        chatMemory = MessageWindowChatMemory.builder().maxMessages(10).build();
        ChatClient chatClient = mock(ChatClient.class);
        spec = mock(ChatClient.ChatClientRequestSpec.class);
        stream = mock(ChatClient.StreamResponseSpec.class);
        when(chatClient.prompt()).thenReturn(spec);
        when(spec.system(anyString())).thenReturn(spec);
        when(spec.messages(anyList())).thenReturn(spec);
        when(spec.user(anyString())).thenReturn(spec);
        when(spec.stream()).thenReturn(stream);

        // Repositorios y AISettings mockeados: sin chunks (contexto vacío) y sin config de IA
        // (se usa el prompt por defecto).
        service = new RagServiceImpl(mock(VectorStore.class), chatClient, mock(DocumentRepository.class),
                mock(DocumentChunkRepository.class), mock(AISettingsService.class), chatMemory);
    }

    private ChatRequest request(String question) {
        ChatRequest r = new ChatRequest();
        r.setQuestion(question);
        r.setConversationId(5L);
        r.setOrganizationId(1L);
        r.setUserId(9L);
        return r;
    }

    @Test
    void completedStreamStoresQuestionAndFullAnswerInConversationMemory() {
        when(stream.content()).thenReturn(Flux.just("Hola", ", ", "mundo"));

        List<String> chunks = service.askStream(request("¿Qué tal?")).collectList().block();

        assertThat(chunks).containsExactly("Hola", ", ", "mundo");
        List<Message> memory = chatMemory.get(KEY);
        assertThat(memory).hasSize(2);
        assertThat(memory.get(0)).isInstanceOf(UserMessage.class);
        assertThat(memory.get(0).getText()).isEqualTo("¿Qué tal?");
        assertThat(memory.get(1)).isInstanceOf(AssistantMessage.class);
        assertThat(memory.get(1).getText()).isEqualTo("Hola, mundo");
    }

    @Test
    void previousHistoryOfTheConversationIsSentToTheModel() {
        chatMemory.add(KEY, new UserMessage("pregunta anterior"));
        chatMemory.add(KEY, new AssistantMessage("respuesta anterior"));
        chatMemory.add("conversation-6", new UserMessage("de otra conversación"));
        when(stream.content()).thenReturn(Flux.just("ok"));

        service.askStream(request("nueva")).collectList().block();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Message>> captor = ArgumentCaptor.forClass(List.class);
        verify(spec).messages(captor.capture());
        assertThat(captor.getValue()).extracting(Message::getText)
                .containsExactly("pregunta anterior", "respuesta anterior");
    }

    @Test
    void failedStreamStoresNothing() {
        when(stream.content()).thenReturn(Flux.concat(Flux.just("parcial"),
                Flux.error(new RuntimeException("Groq caído"))));

        assertThatThrownBy(() -> service.askStream(request("¿Qué tal?")).collectList().block())
                .hasMessageContaining("Groq caído");
        assertThat(chatMemory.get(KEY)).isEmpty();
    }
}
