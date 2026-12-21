package com.chat.demo.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

// Estado del índice semántico (vector_store) de una organización, para que el panel de
// Sistemas sepa si hace falta reindexar (POST /api/documents/reindex-vectors).
@Getter
@AllArgsConstructor
public class VectorIndexStatusResponse {

	/** KEYWORD o VECTOR (app.rag.retrieval-mode). En KEYWORD el índice no se usa. */
	private String retrievalMode;

	/** Chunks guardados en document_chunks para la organización. */
	private long chunks;

	/** Filas de vector_store que pertenecen a documentos de la organización. */
	private long indexedChunks;

	/** true si el modo es VECTOR y el índice no coincide con los chunks (vacío o incompleto). */
	private boolean needsReindex;
}
