package com.chat.demo.service.rag;
import java.util.List;
import java.util.Optional;

import com.chat.demo.dto.ConversationRequest;




public interface ConversationService {

	    ConversationRequest saveConversation(ConversationRequest conversation);

	  //  ConversationRequest createConversation(Long userId, String title);

	    ConversationRequest updateConversation(Long id,ConversationRequest request);

	    Optional<ConversationRequest> findById(Long id);

	    Optional<ConversationRequest> findByTitle(String title, Long userId);

	    List<ConversationRequest> findByUser(Long userId);

	    List<ConversationRequest> findActiveByUser(Long userId);

	    boolean isOwnedBy(Long conversationId, Long userId);

	    boolean belongsToOrganization(Long conversationId, Long organizationId);

	    void closeConversation(Long id);

	    void delete(Long id);
}
