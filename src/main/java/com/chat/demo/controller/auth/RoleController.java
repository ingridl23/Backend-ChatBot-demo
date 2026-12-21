package com.chat.demo.controller.auth;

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

import com.chat.demo.dto.RoleRequest;
import com.chat.demo.exception.ResourceNotFoundException;
import com.chat.demo.model.Role;
import com.chat.demo.service.auth.impl.RoleServiceImpl;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/roles")
@RequiredArgsConstructor
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class RoleController {

	private final RoleServiceImpl roleService;

   
	 // Los roles son globales y definen permisos: crearlos, renombrarlos o borrarlos es solo
	 // de Sistemas (SUPER_ADMIN). Un ADMIN los puede leer (los necesita para dar de alta usuarios).
	 @PostMapping
	 @PreAuthorize("hasRole('SUPER_ADMIN')")
	    public Role createRole(@RequestBody RoleRequest request) {
	        return roleService.createRole(request);
	    }

	    @GetMapping
	    @PreAuthorize("hasRole('ADMIN')")
	    public List<Role> getAllRoles() {
	        return roleService.getAllRoles();
	    }

	    @GetMapping("/{id}")
	    @PreAuthorize("hasRole('ADMIN')")
	    public Role getRolById(@PathVariable Long id) {
	        return roleService.getRolesById(id)
	                .orElseThrow(() -> new ResourceNotFoundException("Role not found"));
	    }

	    @DeleteMapping("/{id}")
	    @PreAuthorize("hasRole('SUPER_ADMIN')")
	    public void deleteRole(@PathVariable Long id) {
	    	roleService.deleteRole(id);
	    }

	    @PatchMapping("/{id}")
		  @PreAuthorize("hasRole('SUPER_ADMIN')")
	      public void updateRole(@PathVariable Long id,String nombre) {
		   roleService.updateRole(id,nombre);
	   }
}
