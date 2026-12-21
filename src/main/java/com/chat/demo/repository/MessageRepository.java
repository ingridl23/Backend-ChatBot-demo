package com.chat.demo.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import com.chat.demo.model.Message;

public interface MessageRepository extends JpaRepository<Message, Long>{

	Optional<Message>findByTitle(String title);
	
	List<Message> findByConversationId(Long conversationId);

    List<Message> findByUserId(Long userId);
    Optional<Message> findByIdAndConversationUserOrganizationId(Long id, Long organizationId);
    Optional<Message> findFirstByTitleAndUserId(String title, Long userId);

    List<Message> findByConversationIdOrderByCreatedAtAsc(Long conversationId);// render del chat (historial)

    // Memoria del chat: los últimos N mensajes (se pide al revés y se invierte en el servicio).
    List<Message> findByConversationIdOrderByCreatedAtDescIdDesc(Long conversationId, Pageable pageable);

    Optional<Message>findByStatus(Boolean status);
}
