package com.chat.demo.controller.rag;


import java.util.Optional;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.chat.demo.dto.IntegrationRequest;
import com.chat.demo.model.User;
import com.chat.demo.service.auth.CustomUserDetails;
import com.chat.demo.service.rag.IntegrationService;

import lombok.RequiredArgsConstructor;

/**
 * Las integraciones guardan credenciales (apiKey, baseUrl) de cada organización:
 * un ADMIN solo puede ver o tocar las de su propia organización.
 */
@RestController
@RequestMapping("/api/integrations")
@RequiredArgsConstructor
public class IntegrationController {

	private final IntegrationService integraServ;

	private User currentUser(Authentication authentication) {
		CustomUserDetails userDetails = (CustomUserDetails) authentication.getPrincipal();
		User user = userDetails.getUser();
		if (user.getOrganization() == null) {
			throw new RuntimeException("Authenticated user has no organization assigned");
		}
		return user;
	}

	private void assertOwnership(Long id, Authentication authentication) {
		if (!integraServ.belongsToOrganization(id, currentUser(authentication).getOrganization().getId())) {
			throw new AccessDeniedException("Integration does not belong to the authenticated user's organization");
		}
	}

	// crear o guardar una integracion: siempre en la organización del admin que la crea

	  @PostMapping
	  @PreAuthorize("hasAnyRole('ADMIN')")
	  public IntegrationRequest integrationSave(@RequestBody IntegrationRequest integration,
			  Authentication authentication) {
		  integration.setOrganizationId(currentUser(authentication).getOrganization().getId());
		  return integraServ.save(integration);
	  }

	  // modificar una integracion

	  @PutMapping("/{id}")
	  @PreAuthorize("hasAnyRole('ADMIN')")
	  public IntegrationRequest integrationUpdate(@PathVariable Long id , @RequestBody IntegrationRequest integra,
			  Authentication authentication) {
		  assertOwnership(id, authentication);
		  return integraServ.update(id,integra);
	  }

	  // encuentra una integracion mediante su id

	  @GetMapping("/{id}")
	  @PreAuthorize("hasAnyRole('ADMIN')")
	  public Optional <IntegrationRequest> getIntegrationById(@PathVariable Long id, Authentication authentication){
		  assertOwnership(id, authentication);
		  return integraServ.findById(id);
	  }

	  // encuentra una integracion mediante su nombre (dentro de la propia organización)

	  @GetMapping("/name/{name}")
	  @PreAuthorize("hasAnyRole('ADMIN')")
	  public Optional<IntegrationRequest> getIntegrationByName(@PathVariable String name,
			  Authentication authentication){
		  return integraServ.findByName(name, currentUser(authentication).getOrganization().getId());
	  }

	  // encuentra una integracion por su organizacion

	  @GetMapping("/organization/{id}")
	  @PreAuthorize("hasAnyRole('ADMIN')")
	  public Optional<IntegrationRequest> getIntegrationByOrganization(@PathVariable Long id,
			  Authentication authentication){
		  if (!id.equals(currentUser(authentication).getOrganization().getId())) {
			  throw new AccessDeniedException("Organization does not belong to the authenticated user");
		  }
		  return integraServ.findByOrganization(id);
	  }

	  // desactiva una integracion

	  @PatchMapping("/{id}")
	  @PreAuthorize("hasAnyRole('ADMIN')")
	  public void  desactiveIntegration(@PathVariable Long id, Authentication authentication) {
		  assertOwnership(id, authentication);
		  integraServ.deactivate(id);
	  }

	  // elimina una integracion

	  @DeleteMapping("/{id}")
	  @PreAuthorize("hasAnyRole('ADMIN')")
	  public void deleteIntegration(@PathVariable Long id, Authentication authentication) {
		  assertOwnership(id, authentication);
		  integraServ.delete(id);
	  }

}
