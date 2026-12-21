package com.chat.demo.controller.rag;

import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.chat.demo.dto.ConversationRequest;

import com.chat.demo.model.Conversation;
import com.chat.demo.service.rag.ConversationService;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import com.chat.demo.exception.ResourceNotFoundException;

@RestController
@RequestMapping("/api/conversation")
@RequiredArgsConstructor
public class ConversationController {

	private final ConversationService conversaServ;
	

	//crear , guardar o comenzar conversacion
	// Crear y cerrar las usa el chat: van los mismos roles que /api/chat (también AREA_ADMIN).
	// El servicio deja la conversación a nombre del usuario autenticado y solo cierra las propias.

	@PostMapping
	  @PreAuthorize("hasAnyRole('USER','ADMIN','AREA_ADMIN')")
	    public ConversationRequest saveConversation(@RequestBody ConversationRequest request) {
	        return conversaServ.saveConversation(request);
	    }
	
	
	
	//buscar una conversacion por su id
	
	@GetMapping("/{id}")
	  @PreAuthorize("hasAnyRole('USER')")
	    public ConversationRequest getConversationById(@PathVariable Long id) {
	        return conversaServ.findById(id)
	                .orElseThrow(() -> new ResourceNotFoundException("Conversation not found"));
	    }
	
	//buscar conversacion por usuario relacionado
	@GetMapping("/conversation/user/{id}")
	  @PreAuthorize("hasAnyRole('USER')")
	    public List<ConversationRequest> getConversationByUserId(@PathVariable Long id) {
	        return conversaServ.findByUser(id);
	    }
	
	
	// buscar conversacion por su titulo
	
	@GetMapping("/title/{id}")
	  @PreAuthorize("hasAnyRole('USER')")
	    public ConversationRequest getConversationByTitleId(@PathVariable("id") String title) {
	        return conversaServ.findByTitle(title)
	                .orElseThrow(() -> new ResourceNotFoundException("Conversation not found"));
	    }
	
	
	
	// buscar conversacion por usuario relacionado activo
	

	@GetMapping("/enabled/{id}")
	  @PreAuthorize("hasAnyRole('USER','ADMIN')")
	    public List<ConversationRequest> getConversationByUserEnabledId(@PathVariable("id") Long userId) {
	        return conversaServ.findActiveByUser(userId);
	    }
	
	/**
	// ver conversaciones
	
	  @GetMapping
	  @PreAuthorize("hasAnyRole('ADMIN','USER')")
	    public List<Conversation> getAllConversatios() {
	        return conversaServ.getAllConversations();
	    }
	*/

	// modificar conversacion obteniendo su id 
	
	  @PatchMapping("/{id}")
	  @PreAuthorize("hasAnyRole('ADMIN')")
     public ConversationRequest updateConversation(@PathVariable Long id, @RequestBody ConversationRequest request) {
	   return conversaServ.updateConversation(id,request);
  }
	
	
	//eliminar conversacion
	 
	  @DeleteMapping("/{id}")
	  @PreAuthorize("hasAnyRole('ADMIN')")
	  public void deleteConversation(@PathVariable Long id) {
		  conversaServ.delete(id);
	  }
	
	//cerrar o terminar conversacion
	 
	  @PatchMapping("close/{id}")
	  @PreAuthorize("hasAnyRole('ADMIN','USER','AREA_ADMIN')")
	  public void closeConversation(@PathVariable Long id) {
		  conversaServ.closeConversation(id);
	  }
	
}
