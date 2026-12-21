package com.chat.demo.service.rag.impl;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.chat.demo.config.RagProperties;
import com.chat.demo.dto.VectorIndexStatusResponse;
import com.chat.demo.service.rag.VectorIndexService;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class VectorIndexServiceImpl implements VectorIndexService {

	static final String COUNT_CHUNKS_SQL = """
			SELECT count(*) FROM document_chunks c
			JOIN documents d ON d.id = c.document_id
			WHERE d.organization_id = ?
			""";

	// Se cuenta por documentId (cruzando con documents) y no por el organizationId de los
	// metadatos: así no entran filas huérfanas de documentos ya borrados.
	static final String COUNT_INDEXED_SQL = """
			SELECT count(*) FROM vector_store v
			JOIN documents d ON d.id = (v.metadata->>'documentId')::bigint
			WHERE d.organization_id = ?
			""";

	private final JdbcTemplate jdbcTemplate;
	private final RagProperties ragProperties;

	@Override
	public VectorIndexStatusResponse status(Long organizationId) {
		long chunks = count(COUNT_CHUNKS_SQL, organizationId);
		long indexed = count(COUNT_INDEXED_SQL, organizationId);
		boolean needsReindex = ragProperties.vectorEnabled() && chunks != indexed;
		return new VectorIndexStatusResponse(ragProperties.retrievalMode().name(), chunks, indexed, needsReindex);
	}

	private long count(String sql, Long organizationId) {
		Long value = jdbcTemplate.queryForObject(sql, Long.class, organizationId);
		return value == null ? 0 : value;
	}
}
