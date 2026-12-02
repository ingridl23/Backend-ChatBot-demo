package com.chat.demo.controller.rag;

import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.chat.demo.dto.ChatRequest;
import com.chat.demo.dto.ChatResponse;
import com.chat.demo.model.User;
import com.chat.demo.service.auth.CustomUserDetails;
import com.chat.demo.service.rag.ChatService;
import com.chat.demo.service.rag.ConversationService;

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
    private final ConversationService conversationService;
    private static final Logger log = LoggerFactory.getLogger(ChatController.class);
    @PostMapping("/ask")
    public ChatResponse ask(@Valid @RequestBody ChatRequest request, Authentication authentication) {
        applyAuthenticatedScope(request, authentication);
        try {
            return chatService.ask(request);
        } catch (Exception e) {
            log.error("Error en /ask: {}", e.getMessage(), e);
            throw e;
        }
    }

    @PostMapping(value = "/ask/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize("hasAnyRole('ADMIN','USER','AREA_ADMIN')")
    public Flux<String> askStream(@Valid @RequestBody ChatRequest request, Authentication authentication) {
        applyAuthenticatedScope(request, authentication);
        return chatService.askStream(request);
    }

    /**
     * Reemplaza userId, organizationId y areaId del body por los del usuario autenticado
     * (token JWT). Nunca se confía en los valores enviados por el cliente: de lo contrario
     * cualquier usuario logueado podría consultar la documentación de otra organización/área.
     */
    private void applyAuthenticatedScope(ChatRequest request, Authentication authentication) {
        CustomUserDetails userDetails = (CustomUserDetails) authentication.getPrincipal();
        User user = userDetails.getUser();

        if (user.getOrganization() == null) {
            throw new RuntimeException("Authenticated user has no organization assigned");
        }

        // conversationId es obligatorio (@Valid → 400 si falta) y debe pertenecer al usuario
        // autenticado; si no existe o es de otro usuario se responde 403 (sin distinguir
        // ambos casos para no filtrar IDs ajenos).
        if (!conversationService.isOwnedBy(request.getConversationId(), user.getId())) {
            throw new AccessDeniedException("Conversation does not belong to the authenticated user");
        }

        request.setUserId(user.getId());
        request.setOrganizationId(user.getOrganization().getId());
        request.setAreaId(user.getArea() != null ? user.getArea().getId() : null);
    }
}
