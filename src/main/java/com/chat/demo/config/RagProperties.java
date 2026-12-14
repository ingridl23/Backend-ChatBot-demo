package com.chat.demo.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuración del retrieval del RAG ({@code app.rag.*}).
 *
 * @param retrievalMode       KEYWORD (por defecto, no necesita embeddings) o VECTOR (pgvector +
 *                            el EmbeddingModel configurado en spring.ai.openai.embedding.*).
 * @param similarityThreshold similitud coseno mínima (0..1) para que un chunk entre al contexto
 *                            en modo VECTOR.
 */
@ConfigurationProperties(prefix = "app.rag")
public record RagProperties(
        @DefaultValue("KEYWORD") RetrievalMode retrievalMode,
        @DefaultValue("0.3") double similarityThreshold) {

    public enum RetrievalMode {
        KEYWORD, VECTOR
    }

    public boolean vectorEnabled() {
        return retrievalMode == RetrievalMode.VECTOR;
    }
}
