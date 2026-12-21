package com.chat.demo.service.rag;

import org.springframework.stereotype.Service;

import com.chat.demo.dto.ChatRequest;
import com.chat.demo.dto.ChatResponse;
import com.chat.demo.dto.ChatStreamEvent;

import reactor.core.publisher.Flux;

@Service
public interface ChatService {
	ChatResponse ask(ChatRequest request);
	// Respuesta en streaming como eventos tipados (meta, delta, done / error).
	Flux<ChatStreamEvent> askStream(ChatRequest request);
}
