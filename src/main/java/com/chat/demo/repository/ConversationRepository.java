package com.chat.demo.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.chat.demo.model.Conversation;

public interface ConversationRepository extends JpaRepository<Conversation, Long>{

	Optional<Conversation> findFirstByTitleAndUserId(String title, Long userId);
	List<Conversation> findByUserId(Long userId);

    List<Conversation> findByUserIdAndStatusTrue(Long userId);

    boolean existsByIdAndUserId(Long id, Long userId);

    boolean existsByIdAndUserOrganizationId(Long id, Long organizationId);
}