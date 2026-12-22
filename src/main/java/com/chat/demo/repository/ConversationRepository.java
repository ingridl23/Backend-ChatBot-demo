package com.chat.demo.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.chat.demo.model.Conversation;

public interface ConversationRepository extends JpaRepository<Conversation, Long>{

	Optional<Conversation>findByTitle(String title);
	List<Conversation> findByUserId(Long userId);

    List<Conversation> findByUserIdAndStatusTrue(Long userId);
    Optional<Conversation> findByIdAndUserOrganizationId(Long id, Long organizationId);
    Optional<Conversation> findFirstByTitleAndUserId(String title, Long userId);
    // Chat: solo el dueño puede preguntar dentro de una conversación (ni siquiera un ADMIN).
    Optional<Conversation> findByIdAndUserId(Long id, Long userId);
    // Mantenimiento: conversaciones que la próxima corrida archivaría.
    long countByCreatedAtBefore(LocalDateTime cutoff);
}