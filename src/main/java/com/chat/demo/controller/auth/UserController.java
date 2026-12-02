package com.chat.demo.controller.auth;

import java.util.List;
import java.util.Set;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.chat.demo.dto.AdminUpdateUserRequest;
import com.chat.demo.dto.ChangePasswordRequest;
import com.chat.demo.dto.UpdateProfileRequest;
import com.chat.demo.dto.UserRequest;
import com.chat.demo.dto.UserResponse;
import com.chat.demo.mapper.UserMapper;
import com.chat.demo.model.Area;
import com.chat.demo.model.User;
import com.chat.demo.service.auth.CustomUserDetails;
import com.chat.demo.service.auth.RoleService;
import com.chat.demo.service.auth.UserService;
import com.chat.demo.service.rag.AreaService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserMapper userMapper;
    private final UserService userService;
    private final AreaService areaService;
    private final RoleService roleService;

    private static final String SUPER_ADMIN = "SUPER_ADMIN";

    // Solo un SUPER_ADMIN puede otorgar el rol SUPER_ADMIN; un ADMIN de organización no
    // puede escalar privilegios asignándoselo a un usuario (ni a sí mismo).
    private void assertCanAssignRoles(Set<Long> rolesId, User caller) {
        if (rolesId == null || hasRole(caller, SUPER_ADMIN)) {
            return;
        }
        boolean grantsSuperAdmin = rolesId.stream()
                .map(roleService::getRolesById)
                .anyMatch(r -> r.isPresent() && SUPER_ADMIN.equals(r.get().getName()));
        if (grantsSuperAdmin) {
            throw new AccessDeniedException("Only a SUPER_ADMIN can assign the SUPER_ADMIN role");
        }
    }

    private User currentUser(Authentication authentication) {
        CustomUserDetails userDetails = (CustomUserDetails) authentication.getPrincipal();
        User user = userDetails.getUser();
        if (user.getOrganization() == null) {
            throw new RuntimeException("Authenticated user has no organization assigned");
        }
        return user;
    }

    private boolean hasRole(User user, String roleName) {
        return user.getRoles().stream().anyMatch(r -> roleName.equals(r.getName()));
    }

    // Alta de miembros: el ADMIN de cada organización puede dar de alta usuarios en su
    // propia organización. Editar y borrar usuarios lo administra solo el departamento
    // de Sistemas (SUPER_ADMIN).
    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public UserResponse createUser(@Valid @RequestBody UserRequest request, Authentication authentication) {
        User caller = currentUser(authentication);
        // El organizationId nunca se toma del cliente: el nuevo usuario siempre
        // queda en la misma organización que el admin que lo crea.
        request.setOrganizationId(caller.getOrganization().getId());
        assertCanAssignRoles(request.getRolesId(), caller);
        return userMapper.toResponse(userService.createUser(request));
    }

    // Listar los integrantes de la propia organización. El SUPER_ADMIN puede indicar
    // organizationId para listar los de cualquier organización.
    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN')")
    public List<UserResponse> getOrganizationUsers(
            @RequestParam(value = "organizationId", required = false) Long organizationId,
            Authentication authentication) {
        User caller = currentUser(authentication);
        Long targetOrganizationId = caller.getOrganization().getId();
        if (organizationId != null && !organizationId.equals(targetOrganizationId)) {
            if (!hasRole(caller, SUPER_ADMIN)) {
                throw new AccessDeniedException("Organization does not belong to the authenticated user");
            }
            targetOrganizationId = organizationId;
        }
        return userService.getUsersByOrganization(targetOrganizationId)
                .stream()
                .map(userMapper::toResponse)
                .toList();
    }

    // Listar los integrantes de un área puntual. Un ADMIN puede ver cualquier área de su
    // organización; un AREA_ADMIN solo la propia.
    @GetMapping("/area/{areaId}")
    @PreAuthorize("hasAnyRole('ADMIN','AREA_ADMIN')")
    public List<UserResponse> getAreaUsers(@PathVariable Long areaId, Authentication authentication) {
        User caller = currentUser(authentication);
        Area area = areaService.findById(areaId)
                .orElseThrow(() -> new RuntimeException("Area not found"));

        if (!area.getOrganization().getId().equals(caller.getOrganization().getId())) {
            throw new AccessDeniedException("Area does not belong to the authenticated user's organization");
        }
        if (!hasRole(caller, "ADMIN")) {
            if (caller.getArea() == null || !caller.getArea().getId().equals(areaId)) {
                throw new AccessDeniedException("AREA_ADMIN can only view members of their own area");
            }
        }

        return userService.getUsersByArea(areaId)
                .stream()
                .map(userMapper::toResponse)
                .toList();
    }

    // Editar usuarios: solo el SUPER_ADMIN (Sistemas), en cualquier organización.
    // UserServiceImpl.updateUser valida que el área nueva sea de la organización del usuario.
    @PutMapping("/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public UserResponse updateUser(@PathVariable Long id, @Valid @RequestBody AdminUpdateUserRequest request) {
        userService.updateUser(id, request.getUserName(), request.getEmail(), request.getPassword(),
                request.getAreaId(), request.getRolesId());
        return userMapper.toResponse(userService.getUserById(id)
                .orElseThrow(() -> new RuntimeException("User not found")));
    }

    // Borrar usuarios: solo el SUPER_ADMIN (Sistemas), en cualquier organización.
    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<Void> deleteUser(@PathVariable Long id) {
        userService.deleteUser(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public UserResponse me(Authentication authentication) {
        CustomUserDetails userDetails = (CustomUserDetails) authentication.getPrincipal();
        User user = userDetails.getUser();
        return userMapper.toResponse(user);
    }

    @PutMapping("/me")
    public UserResponse updateProfile(Authentication authentication,
                                       @Valid @RequestBody UpdateProfileRequest request) {
        CustomUserDetails userDetails = (CustomUserDetails) authentication.getPrincipal();
        User updated = userService.updateProfile(userDetails.getUser().getId(), request);
        return userMapper.toResponse(updated);
    }

    @PutMapping("/me/password")
    public ResponseEntity<Void> changePassword(Authentication authentication,
                                                @Valid @RequestBody ChangePasswordRequest request) {
        CustomUserDetails userDetails = (CustomUserDetails) authentication.getPrincipal();
        userService.changePassword(userDetails.getUser().getId(), request);
        return ResponseEntity.noContent().build();
    }
}
