package com.chat.demo.controller.rag;

import java.util.List;
import java.util.Optional;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.chat.demo.dto.MessageRequest;
import com.chat.demo.model.User;
import com.chat.demo.service.auth.CustomUserDetails;
import com.chat.demo.service.rag.ConversationService;
import com.chat.demo.service.rag.MessageService;

import lombok.RequiredArgsConstructor;

/**
 * El acceso a los mensajes se determina por la conversación a la que pertenecen:
 * un USER solo accede a mensajes de sus propias conversaciones y un ADMIN a los de
 * conversaciones de usuarios de su organización.
 */
@RestController
@RequestMapping("/api/messages")
@RequiredArgsConstructor
public class MessageController {

	private final MessageService mensa;
	private final ConversationService conversationService;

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

	private void assertConversationAccess(Long conversationId, Authentication authentication) {
		User user = currentUser(authentication);
		boolean allowed = conversationId != null && (isAdmin(authentication)
				? conversationService.belongsToOrganization(conversationId, user.getOrganization().getId())
				: conversationService.isOwnedBy(conversationId, user.getId()));
		if (!allowed) {
			throw new AccessDeniedException("Conversation is not accessible for the authenticated user");
		}
	}

	private void assertMessageAccess(Long messageId, Authentication authentication) {
		User user = currentUser(authentication);
		boolean allowed = isAdmin(authentication)
				? mensa.belongsToOrganization(messageId, user.getOrganization().getId())
				: mensa.isOwnedBy(messageId, user.getId());
		if (!allowed) {
			throw new AccessDeniedException("Message is not accessible for the authenticated user");
		}
	}

	// crear o guardar un mensaje: siempre a nombre del usuario autenticado

	@PostMapping
	@PreAuthorize("hasAnyRole('ADMIN','USER')")
	public MessageRequest saveMessage(@RequestBody MessageRequest men, Authentication authentication) {
		assertConversationAccess(men.getConversationId(), authentication);
		men.setUserId(currentUser(authentication).getId());
		return mensa.save(men);
	}

	// modificar un mensaje

	@PutMapping("/{id}")
	@PreAuthorize("hasAnyRole('ADMIN','USER')")
	public MessageRequest updateMessage(@PathVariable long id, @RequestBody MessageRequest men,
			Authentication authentication) {
		assertMessageAccess(id, authentication);
		return mensa.update(id, men);
	}

	// encuentra un mensaje por id

	@GetMapping("/{id}")
	@PreAuthorize("hasAnyRole('ADMIN','USER')")
	public Optional<MessageRequest> findMessageById(@PathVariable Long id, Authentication authentication) {
		assertMessageAccess(id, authentication);
		return mensa.findById(id);
	}

	// encuentra un mensaje por su título (solo dentro del alcance del usuario)

	@GetMapping("/title/{title}")
	@PreAuthorize("hasAnyRole('ADMIN','USER')")
	public Optional<MessageRequest> findMessageByTitle(@PathVariable String title,
			Authentication authentication) {
		User user = currentUser(authentication);
		return isAdmin(authentication)
				? mensa.findByTitleInOrganization(title, user.getOrganization().getId())
				: mensa.findByTitle(title, user.getId());
	}

	// encuentra los mensajes de una conversación

	@GetMapping("/conversation/{id}")
	@PreAuthorize("hasAnyRole('ADMIN','USER')")
	public List<MessageRequest> findMessageByConversationById(@PathVariable Long id,
			Authentication authentication) {
		assertConversationAccess(id, authentication);
		return mensa.findByConversation(id);
	}

	// encuentra los mensajes de un usuario

	@GetMapping("/user/{id}")
	@PreAuthorize("hasAnyRole('ADMIN','USER')")
	public List<MessageRequest> findMessageByUser(@PathVariable Long id, Authentication authentication) {
		User user = currentUser(authentication);
		if (isAdmin(authentication)) {
			return mensa.findByUserInOrganization(id, user.getOrganization().getId());
		}
		if (!user.getId().equals(id)) {
			throw new AccessDeniedException("Cannot access messages of another user");
		}
		return mensa.findByUser(id);
	}

	// elimina un mensaje

	@DeleteMapping("/{id}")
	@PreAuthorize("hasAnyRole('ADMIN')")
	public void deleteMessage(@PathVariable Long id, Authentication authentication) {
		assertMessageAccess(id, authentication);
		mensa.delete(id);
	}
}
