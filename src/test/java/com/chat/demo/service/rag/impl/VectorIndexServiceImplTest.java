package com.chat.demo.service.rag.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.chat.demo.config.RagProperties;
import com.chat.demo.config.RagProperties.RetrievalMode;
import com.chat.demo.dto.VectorIndexStatusResponse;

class VectorIndexServiceImplTest {

	private static final Long ORG = 7L;

	private VectorIndexStatusResponse status(RetrievalMode mode, long chunks, long indexed) {
		JdbcTemplate jdbc = mock(JdbcTemplate.class);
		when(jdbc.queryForObject(eq(VectorIndexServiceImpl.COUNT_CHUNKS_SQL), eq(Long.class), eq(ORG)))
				.thenReturn(chunks);
		when(jdbc.queryForObject(eq(VectorIndexServiceImpl.COUNT_INDEXED_SQL), eq(Long.class), eq(ORG)))
				.thenReturn(indexed);
		return new VectorIndexServiceImpl(jdbc, new RagProperties(mode, 0.3)).status(ORG);
	}

	@Test
	void emptyIndexInVectorModeNeedsReindex() {
		VectorIndexStatusResponse s = status(RetrievalMode.VECTOR, 120, 0);
		assertEquals("VECTOR", s.getRetrievalMode());
		assertEquals(120, s.getChunks());
		assertEquals(0, s.getIndexedChunks());
		assertTrue(s.isNeedsReindex());
	}

	@Test
	void incompleteIndexInVectorModeNeedsReindex() {
		assertTrue(status(RetrievalMode.VECTOR, 120, 80).isNeedsReindex());
	}

	@Test
	void completeIndexInVectorModeIsFine() {
		assertFalse(status(RetrievalMode.VECTOR, 120, 120).isNeedsReindex());
	}

	@Test
	void noDocumentsInVectorModeIsFine() {
		assertFalse(status(RetrievalMode.VECTOR, 0, 0).isNeedsReindex());
	}

	@Test
	void keywordModeNeverNeedsReindex() {
		VectorIndexStatusResponse s = status(RetrievalMode.KEYWORD, 120, 0);
		assertEquals("KEYWORD", s.getRetrievalMode());
		assertFalse(s.isNeedsReindex());
	}
}
