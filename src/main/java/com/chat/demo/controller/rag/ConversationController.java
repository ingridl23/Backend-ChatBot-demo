package com.chat.demo.controller.rag;

import java.util.List;
import java.util.Optional;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.chat.demo.dto.ConversationRequest;
import com.chat.demo.model.User;
import com.chat.demo.service.auth.CustomUserDetails;
import com.chat.demo.service.rag.ConversationService;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/conversation")
@RequiredArgsConstructor
public class ConversationController {

	private final ConversationService conversaServ;

	private User currentUser(Authentication authentication) {
		CustomUserDetails userDetails = (CustomUserDetails) authentication.getPrincipal();
		User user = userDetails.getUser();
		if (user.getOrganization() == null) {
			throw new RuntimeException("Authenticated user has no organization assigned");
		}
		return user;
	}

	// SUPER_ADMIN incluye ADMIN (ver SecurityConfig.roleHierarchy).
	private boolean isAdmin(Authentication authentication) {
		return authentication.getAuthorities().stream()
				.anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()) || "ROLE_SUPER_ADMIN".equals(a.getAuthority()));
	}

	// Un USER solo accede a sus propias conversaciones.
	private void assertOwner(Long conversationId, User user) {
		if (!conversaServ.isOwnedBy(conversationId, user.getId())) {
			throw new AccessDeniedException("Conversation does not belong to the authenticated user");
		}
	}

	// Un ADMIN gestiona conversaciones de usuarios de su organización, no de otras.
	private void assertSameOrganization(Long conversationId, User user) {
		if (!conversaServ.belongsToOrganization(conversationId, user.getOrganization().getId())) {
			throw new AccessDeniedException("Conversation does not belong to the authenticated user's organization");
		}
	}

	private void assertSelf(Long userId, User user) {
		if (!user.getId().equals(userId)) {
			throw new AccessDeniedException("Cannot access conversations of another user");
		}
	}

	// crear, guardar o comenzar conversación: siempre a nombre del usuario autenticado

	// Mismos roles que /api/chat/**: sin conversación propia no se puede usar el chat.
	@PostMapping
	@PreAuthorize("hasAnyRole('USER','ADMIN','AREA_ADMIN')")
	public ConversationRequest saveConversation(@RequestBody ConversationRequest request,
			Authentication authentication) {
		request.setUserId(currentUser(authentication).getId());
		return conversaServ.saveConversation(request);
	}

	// buscar una conversación por su id

	@GetMapping("/{id}")
	@PreAuthorize("hasAnyRole('USER')")
	public Optional<ConversationRequest> getConversationById(@PathVariable Long id,
			Authentication authentication) {
		assertOwner(id, currentUser(authentication));
		return conversaServ.findById(id);
	}

	// buscar conversaciones por usuario relacionado

	@GetMapping("/conversation/user/{id}")
	@PreAuthorize("hasAnyRole('USER')")
	public List<ConversationRequest> getConversationByUserId(@PathVariable Long id,
			Authentication authentication) {
		assertSelf(id, currentUser(authentication));
		return conversaServ.findByUser(id);
	}

	// buscar conversación por su título (solo entre las del usuario autenticado)

	@GetMapping("/title/{title}")
	@PreAuthorize("hasAnyRole('USER')")
	public Optional<ConversationRequest> getConversationByTitle(@PathVariable String title,
			Authentication authentication) {
		return conversaServ.findByTitle(title, currentUser(authentication).getId());
	}

	// buscar conversaciones activas por usuario relacionado

	@GetMapping("/enabled/{id}")
	@PreAuthorize("hasAnyRole('USER','ADMIN')")
	public List<ConversationRequest> getConversationByUserEnabledId(@PathVariable("id") Long userId,
			Authentication authentication) {
		assertSelf(userId, currentUser(authentication));
		return conversaServ.findActiveByUser(userId);
	}

	// modificar conversación obteniendo su id

	@PatchMapping("/{id}")
	@PreAuthorize("hasAnyRole('ADMIN')")
	public ConversationRequest updateConversation(@PathVariable Long id, @RequestBody ConversationRequest request,
			Authentication authentication) {
		assertSameOrganization(id, currentUser(authentication));
		return conversaServ.updateConversation(id, request);
	}

	// eliminar conversación

	@DeleteMapping("/{id}")
	@PreAuthorize("hasAnyRole('ADMIN')")
	public void deleteConversation(@PathVariable Long id, Authentication authentication) {
		assertSameOrganization(id, currentUser(authentication));
		conversaServ.delete(id);
	}

	// cerrar o terminar conversación

	@PatchMapping("close/{id}")
	@PreAuthorize("hasAnyRole('ADMIN','USER','AREA_ADMIN')")
	public void closeConversation(@PathVariable Long id, Authentication authentication) {
		User user = currentUser(authentication);
		if (isAdmin(authentication)) {
			assertSameOrganization(id, user);
		} else {
			assertOwner(id, user);
		}
		conversaServ.closeConversation(id);
	}
}
