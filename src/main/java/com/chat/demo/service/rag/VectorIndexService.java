package com.chat.demo.service.rag;

import com.chat.demo.dto.VectorIndexStatusResponse;

public interface VectorIndexService {

	// Compara los chunks de la organización con lo que hay en vector_store para indicar si
	// hace falta reindexar (después de la V4, al pasar a VECTOR o al cambiar de modelo).
	VectorIndexStatusResponse status(Long organizationId);
}
