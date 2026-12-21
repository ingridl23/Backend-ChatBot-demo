package com.chat.demo.controller.rag;

import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.chat.demo.dto.ChatRequest;
import com.chat.demo.dto.ChatResponse;
import com.chat.demo.dto.ChatStreamEvent;
import com.chat.demo.model.User;
import com.chat.demo.security.CurrentUserProvider;
import com.chat.demo.service.rag.ChatService;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;
import reactor.core.publisher.Flux;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@RestController
@RequestMapping("/api/chat")
@RequiredArgsConstructor
public class ChatController {

    private final ChatService chatService;
    private final CurrentUserProvider currentUserProvider;
    private static final Logger log = LoggerFactory.getLogger(ChatController.class);
    @PostMapping("/ask")
    public ChatResponse ask(@Valid @RequestBody ChatRequest request) {
        applyAuthenticatedScope(request);
        try {
            return chatService.ask(request);
        } catch (Exception e) {
            log.error("Error en /ask: {}", e.getMessage(), e);
            throw e;
        }
       // return chatService.ask(request);
    }
    
    /**
     * Respuesta en streaming (SSE). Cada evento llega como:
     * <pre>
     * event:meta    data:{"conversationId":42}
     * event:delta   data:{"text":"De 8 "}            (uno por fragmento)
     * event:done    data:{"conversationId":42,"provider":"claude","model":"..."}
     * event:error   data:{"code":"LLM_UNAVAILABLE","message":"...","partial":false}   (en lugar de done)
     * </pre>
     * El front siempre recibe done o error al final.
     */
    @PostMapping(value = "/ask/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize("hasAnyRole('ADMIN','USER','AREA_ADMIN')")
    public Flux<ServerSentEvent<ChatStreamEvent>> askStream(@Valid @RequestBody ChatRequest request,
                                                            HttpServletResponse response) {
        applyAuthenticatedScope(request);
        Flux<ChatStreamEvent> events = chatService.askStream(request);
        // askStream resuelve la conversación (o crea una) antes de empezar a emitir. El id va
        // también en el evento "meta"; el header se mantiene por compatibilidad con el front.
        response.setHeader(CONVERSATION_ID_HEADER, String.valueOf(request.getConversationId()));
        return events.map(event -> ServerSentEvent.builder(event)
                .event(event.getType())
                .build());
    }

    public static final String CONVERSATION_ID_HEADER = "X-Conversation-Id";

    /**
     * Pisa userId/organizationId/areaId del body con los datos del usuario autenticado,
     * para que un cliente no pueda consultar documentos de otra organización o área.
     */
    private void applyAuthenticatedScope(ChatRequest request) {
        User user = currentUserProvider.requireUser();
        request.setUserId(user.getId());
        request.setOrganizationId(user.getOrganization().getId());
        request.setAreaId(user.getArea() != null ? user.getArea().getId() : null);
    }
}
