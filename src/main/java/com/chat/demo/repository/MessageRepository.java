package com.chat.demo.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.chat.demo.model.Message;

public interface MessageRepository extends JpaRepository<Message, Long>{

	Optional<Message> findFirstByTitleAndConversationUserId(String title, Long userId);

	Optional<Message> findFirstByTitleAndConversationUserOrganizationId(String title, Long organizationId);

	List<Message> findByConversationId(Long conversationId);

    List<Message> findByUserId(Long userId);

    List<Message> findByUserIdAndUserOrganizationId(Long userId, Long organizationId);

    boolean existsByIdAndConversationUserId(Long id, Long userId);

    boolean existsByIdAndConversationUserOrganizationId(Long id, Long organizationId);

    List<Message> findByConversationIdOrderByCreatedAtAsc(Long conversationId);// render del chat (historial)

    Optional<Message>findByStatus(Boolean status);
}
