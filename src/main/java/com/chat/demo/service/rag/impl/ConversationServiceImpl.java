package com.chat.demo.service.rag.impl;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

import com.chat.demo.dto.ConversationRequest;
import com.chat.demo.mapper.ConversationMapper;

import com.chat.demo.model.Conversation;
import com.chat.demo.model.User;
import com.chat.demo.repository.ConversationRepository;
import com.chat.demo.repository.UserRepository;
import com.chat.demo.security.CurrentUserProvider;
import com.chat.demo.service.rag.ConversationService;
import lombok.RequiredArgsConstructor;
import com.chat.demo.exception.ResourceNotFoundException;

/**
 * Las conversaciones son personales: solo las ve/modifica su dueño o un ADMIN de la
 * misma organización. Nunca se confía en el userId que manda el cliente.
 */
@Service
@RequiredArgsConstructor
public class ConversationServiceImpl implements ConversationService{

	private final ConversationRepository conversationRepository;
    private final UserRepository userRepository;
	private final ConversationMapper mapper;
	private final CurrentUserProvider currentUserProvider;

	// Busca la conversación dentro de la organización del caller y valida que pueda acceder.
	private Conversation loadAccessible(Long id) {
		Conversation conversation = conversationRepository
				.findByIdAndUserOrganizationId(id, currentUserProvider.organizationId())
				.orElseThrow(() -> new ResourceNotFoundException("Conversation not found"));
		currentUserProvider.assertOwnerOrOrgAdmin(conversation.getUser());
		return conversation;
	}

	// Un usuario puede listar sus propias conversaciones; un ADMIN, las de su organización.
	private void assertCanViewUser(Long userId) {
		User target = userRepository.findById(userId)
				.orElseThrow(() -> new ResourceNotFoundException("User not found"));
		currentUserProvider.assertOwnerOrOrgAdmin(target);
	}

	@Override
	public ConversationRequest saveConversation (ConversationRequest conversation) {

		Conversation entity = mapper.toEntity(conversation);
		// La conversación siempre queda a nombre del usuario autenticado.
	    User user = currentUserProvider.requireUser();

	    entity.setUser(user);
	    entity.setCreatedAt(LocalDateTime.now());
        entity.setUpdatedAt(LocalDateTime.now());

        Conversation saved =
                conversationRepository.save(entity);

        return mapper.toResponse(saved);
	}

	@Override
	public ConversationRequest updateConversation (Long id,ConversationRequest conversation) {

		Conversation entity = loadAccessible(id);

		if (conversation.getUserId() != null) {

		    User user = userRepository.findById(conversation.getUserId())
		            .orElseThrow(() -> new ResourceNotFoundException("User not found"));
		    // No se puede reasignar la conversación a un usuario de otra organización.
		    currentUserProvider.assertSameOrganization(
		            user.getOrganization() != null ? user.getOrganization().getId() : null);

		    entity.setUser(user);
		}

		entity.setTitle(conversation.getTitle());
		entity.setStatus(conversation.getStatus());
		entity.setUpdatedAt(LocalDateTime.now());

		  Conversation saved =
	                conversationRepository.save(entity);

	        return mapper.toResponse(saved);
	}


	@Override
	public Optional<ConversationRequest> findById(Long id) {
		return Optional.of(mapper.toResponse(loadAccessible(id)));
	}

	@Override
	public Optional<ConversationRequest> findByTitle(String title) {
		// Solo entre las conversaciones del propio usuario.
		return conversationRepository
				.findFirstByTitleAndUserId(title, currentUserProvider.requireUser().getId())
				.map(mapper::toResponse);
	}

	@Override
	public List<ConversationRequest> findByUser(Long userId) {
		assertCanViewUser(userId);
		return conversationRepository.findByUserId(userId).stream()
				.map(mapper::toResponse)
				.toList();
	}

	@Override
	public List<ConversationRequest> findActiveByUser(Long userId) {
		assertCanViewUser(userId);
		return conversationRepository.findByUserIdAndStatusTrue(userId).stream()
				.map(mapper::toResponse)
				.toList();
	}

	@Override
	public void closeConversation(Long id) {
		Conversation conversation = loadAccessible(id);

		conversation.setStatus(false);
		conversation.setUpdatedAt(LocalDateTime.now());

		conversationRepository.save(conversation);
	}

	@Override
	public void delete(Long id) {
		conversationRepository.delete(loadAccessible(id));
	}

}
