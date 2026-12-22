package com.chat.demo.service.rag.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.pgvector.PgVectorFilterExpressionConverter;

import com.chat.demo.config.RagProperties;
import com.chat.demo.exception.ConflictException;
import com.chat.demo.guardrail.GuardrailProperties;
import com.chat.demo.guardrail.Guardrails;
import com.chat.demo.guardrail.PromptGuardClassifier;
import com.chat.demo.llm.LlmExecutor;
import com.chat.demo.llm.LlmOptionsResolver;
import com.chat.demo.repository.DocumentChunkRepository;
import com.chat.demo.repository.DocumentRepository;
import com.chat.demo.service.rag.AISettingsService;
import com.chat.demo.service.rag.ConversationMemoryService;

/**
 * Retrieval en modo VECTOR: el alcance (organización + documentos permitidos por área) sale de
 * la base y viaja como filtro a pgvector; si la búsqueda vectorial falla se cae al keyword.
 */
class RagServiceImplRetrievalTest {

    private final VectorStore vectorStore = mock(VectorStore.class);
    private final DocumentRepository documentRepository = mock(DocumentRepository.class);
    private final DocumentChunkRepository chunkRepository = mock(DocumentChunkRepository.class);

    private RagServiceImpl service(RagProperties.RetrievalMode mode) {
        return new RagServiceImpl(vectorStore, documentRepository, chunkRepository, mock(AISettingsService.class),
                mock(ConversationMemoryService.class), mock(LlmOptionsResolver.class), mock(LlmExecutor.class),
                new Guardrails(new GuardrailProperties(2000, 4000, 0, GuardrailProperties.PromptGuard.disabled()),
                        PromptGuardClassifier.disabled()),
                new RagProperties(mode, 0.3), mock(com.chat.demo.service.rag.QueryLogService.class));
    }

    private static Document chunk(String text, long documentId) {
        return new Document(text, Map.of("documentId", documentId, "organizationId", 1L));
    }

    @Test
    void scopeFilterTranslatesToAPgVectorJsonPathOnOrganizationAndAllowedDocuments() {
        String sql = new PgVectorFilterExpressionConverter()
                .convertExpression(RagServiceImpl.scopeFilter(1L, List.of(10L, 11L)));

        assertThat(sql).isEqualTo(
                "metadata::jsonb @@ '$.\"organizationId\" == 1 && ($.\"documentId\" == 10 || $.\"documentId\" == 11)'::jsonpath");
    }

    @Test
    void vectorSearchOnlyLooksInDocumentsTheUserCanSeeAndCapsChunksPerDocument() {
        when(documentRepository.findIdsByOrganizationAndAreaOrGlobal(1L, 3L)).thenReturn(List.of(10L, 11L));
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(
                chunk("a1", 10), chunk("a2", 10), chunk("a3", 10), chunk("b1", 11)));

        List<Document> result = service(RagProperties.RetrievalMode.VECTOR).searchRelevantChunks("vacaciones", 1L, 3L);

        assertThat(result).extracting(Document::getText).containsExactly("a1", "a2", "b1");
        ArgumentCaptor<SearchRequest> request = ArgumentCaptor.forClass(SearchRequest.class);
        verify(vectorStore).similaritySearch(request.capture());
        assertThat(request.getValue().getQuery()).isEqualTo("vacaciones");
        assertThat(request.getValue().getSimilarityThreshold()).isEqualTo(0.3);
        assertThat(request.getValue().getFilterExpression()).isEqualTo(RagServiceImpl.scopeFilter(1L, List.of(10L, 11L)));
    }

    @Test
    void userWithoutAreaOnlySearchesGlobalDocuments() {
        when(documentRepository.findIdsByOrganizationGlobalOnly(1L)).thenReturn(List.of());

        List<Document> result = service(RagProperties.RetrievalMode.VECTOR).searchRelevantChunks("vacaciones", 1L, null);

        assertThat(result).isEmpty();
        verify(vectorStore, never()).similaritySearch(any(SearchRequest.class));
    }

    @Test
    void fallsBackToKeywordRetrievalWhenTheEmbeddingProviderFails() {
        when(documentRepository.findIdsByOrganizationAndAreaOrGlobal(1L, 3L)).thenReturn(List.of(10L));
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenThrow(new RuntimeException("401 invalid key"));
        when(chunkRepository.findByOrganizationAndAreaOrGlobal(eq(1L), eq(3L), any())).thenReturn(List.of());

        List<Document> result = service(RagProperties.RetrievalMode.VECTOR).searchRelevantChunks("vacaciones", 1L, 3L);

        assertThat(result).isEmpty();
        verify(chunkRepository).findByOrganizationAndAreaOrGlobal(eq(1L), eq(3L), any());
    }

    @Test
    void fallsBackToKeywordRetrievalWhenTheAllowedDocumentsAreNotIndexed() {
        when(documentRepository.findIdsByOrganizationAndAreaOrGlobal(1L, 3L)).thenReturn(List.of(10L, 11L));
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());
        when(documentRepository.countIndexedChunks(List.of(10L, 11L))).thenReturn(0L);
        when(chunkRepository.findByOrganizationAndAreaOrGlobal(eq(1L), eq(3L), any())).thenReturn(List.of());

        service(RagProperties.RetrievalMode.VECTOR).searchRelevantChunks("vacaciones", 1L, 3L);

        verify(chunkRepository).findByOrganizationAndAreaOrGlobal(eq(1L), eq(3L), any());
    }

    @Test
    void noChunkAboveTheThresholdInAnIndexedScopeMeansNoContext() {
        when(documentRepository.findIdsByOrganizationAndAreaOrGlobal(1L, 3L)).thenReturn(List.of(10L, 11L));
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());
        when(documentRepository.countIndexedChunks(List.of(10L, 11L))).thenReturn(42L);

        List<Document> result = service(RagProperties.RetrievalMode.VECTOR).searchRelevantChunks("hola", 1L, 3L);

        assertThat(result).isEmpty();
        verify(chunkRepository, never()).findByOrganizationAndAreaOrGlobal(any(), any(), any());
    }

    @Test
    void keywordModeNeverCallsTheVectorStore() {
        when(chunkRepository.findByOrganizationAndAreaOrGlobal(eq(1L), eq(3L), any())).thenReturn(List.of());

        service(RagProperties.RetrievalMode.KEYWORD).searchRelevantChunks("vacaciones", 1L, 3L);

        verify(vectorStore, never()).similaritySearch(any(SearchRequest.class));
    }

    @Test
    void reindexIsRejectedWith409InKeywordMode() {
        assertThatThrownBy(() -> service(RagProperties.RetrievalMode.KEYWORD).reindexVectors(1L))
                .isInstanceOf(ConflictException.class);
    }
}
