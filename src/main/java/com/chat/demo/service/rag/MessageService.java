package com.chat.demo.service.rag;
import java.util.List;
import java.util.Optional;

import com.chat.demo.dto.MessageRequest;


public interface MessageService {

	
	    MessageRequest save(MessageRequest message);

	    MessageRequest update(Long id, MessageRequest message);

	    Optional<MessageRequest> findById(Long id);

	    Optional<MessageRequest> findByTitle(String title, Long userId);

	    Optional<MessageRequest> findByTitleInOrganization(String title, Long organizationId);

	    List<MessageRequest> findByConversation(Long conversationId);

	    List<MessageRequest> findByUser(Long userId);

	    List<MessageRequest> findByUserInOrganization(Long userId, Long organizationId);

	    boolean isOwnedBy(Long messageId, Long userId);

	    boolean belongsToOrganization(Long messageId, Long organizationId);

	    void delete(Long id);
	
}
