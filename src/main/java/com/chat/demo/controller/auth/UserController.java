package com.chat.demo.controller.auth;

import java.util.List;
import java.util.Set;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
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
import com.chat.demo.dto.UserEnabledRequest;
import com.chat.demo.dto.UserRequest;
import com.chat.demo.dto.UserResponse;
import com.chat.demo.exception.BadRequestException;
import com.chat.demo.exception.ResourceNotFoundException;
import com.chat.demo.mapper.UserMapper;
import com.chat.demo.model.Area;
import com.chat.demo.model.User;
import com.chat.demo.repository.RoleRepository;
import com.chat.demo.security.CurrentUserProvider;
import com.chat.demo.service.auth.UserService;
import com.chat.demo.service.rag.AreaService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserMapper userMapper;
    private final CurrentUserProvider currentUserProvider;
    private final UserService userService;
    private final AreaService areaService;
    private final RoleRepository roleRepository;

    // Solo un SUPER_ADMIN puede otorgar el rol SUPER_ADMIN; un ADMIN de organización no
    // puede escalar privilegios asignándoselo a un usuario (ni a sí mismo).
    void assertCanAssignRoles(Set<Long> rolesId, User caller) {
        if (rolesId == null || rolesId.isEmpty() || currentUserProvider.isSuperAdmin(caller)) {
            return;
        }
        boolean grantsSuperAdmin = rolesId.stream()
                .map(roleRepository::findById)
                .anyMatch(r -> r.isPresent() && CurrentUserProvider.ROLE_SUPER_ADMIN.equals(r.get().getName()));
        if (grantsSuperAdmin) {
            throw new AccessDeniedException("Only a SUPER_ADMIN can assign the SUPER_ADMIN role");
        }
    }

    // Un AREA_ADMIN agrega integrantes a su propia área y siempre con rol USER: el área y los
    // roles del body se ignoran (tampoco puede listar roles para elegir otro).
    void applyAreaAdminScope(UserRequest request, User caller) {
        if (caller.getArea() == null) {
            throw new AccessDeniedException("AREA_ADMIN user has no area assigned");
        }
        Long userRoleId = roleRepository.findByName(CurrentUserProvider.ROLE_USER)
                .orElseThrow(() -> new ResourceNotFoundException("Role not found: " + CurrentUserProvider.ROLE_USER))
                .getId();
        request.setAreaId(caller.getArea().getId());
        request.setRolesId(Set.of(userRoleId));
    }

    // Alta de miembros: el ADMIN de cada organización da de alta usuarios en su propia
    // organización (nunca con SUPER_ADMIN); un AREA_ADMIN solo en su propia área y con rol
    // USER. Editar y borrar usuarios lo administra solo Sistemas (SUPER_ADMIN).
    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN','AREA_ADMIN')")
    public UserResponse createUser(@Valid @RequestBody UserRequest request) {
        User caller = currentUserProvider.requireUser();
        if (!currentUserProvider.isAdmin(caller)) {
            applyAreaAdminScope(request, caller);
        } else if (request.getAreaId() == null || request.getRolesId() == null || request.getRolesId().isEmpty()) {
            throw new BadRequestException("areaId and at least one role (rolesId) are required");
        }
        assertCanAssignRoles(request.getRolesId(), caller);
        // El organizationId nunca se toma del cliente: el nuevo usuario siempre
        // queda en la misma organización que el admin que lo crea.
        request.setOrganizationId(caller.getOrganization().getId());
        return userMapper.toResponse(userService.createUser(request));
    }

    // Listar los integrantes de la propia organización. El SUPER_ADMIN puede indicar
    // organizationId para listar los de cualquier organización.
    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public List<UserResponse> getOrganizationUsers(
            @RequestParam(value = "organizationId", required = false) Long organizationId) {
        User caller = currentUserProvider.requireUser();
        Long targetOrganizationId = caller.getOrganization().getId();
        if (organizationId != null && !organizationId.equals(targetOrganizationId)) {
            if (!currentUserProvider.isSuperAdmin(caller)) {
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
    public List<UserResponse> getAreaUsers(@PathVariable Long areaId) {
        User caller = currentUserProvider.requireUser();
        Area area = areaService.findById(areaId)
                .orElseThrow(() -> new ResourceNotFoundException("Area not found"));

        if (!area.getOrganization().getId().equals(caller.getOrganization().getId())) {
            throw new AccessDeniedException("Area does not belong to the authenticated user's organization");
        }
        if (!currentUserProvider.isAdmin(caller)) {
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
        userService.updateUser(id, request);
        return userMapper.toResponse(userService.getUserById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found")));
    }

    // Habilitar o deshabilitar a un integrante (p. ej. un empleado que ya no trabaja): conserva
    // sus conversaciones y se puede revertir. SUPER_ADMIN a cualquiera; AREA_ADMIN en su área.
    @PatchMapping("/{id}/enabled")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','AREA_ADMIN')")
    public UserResponse setEnabled(@PathVariable Long id, @Valid @RequestBody UserEnabledRequest request) {
        User target = userService.getUserById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        assertCanChangeEnabled(target, currentUserProvider.requireUser());
        return userMapper.toResponse(userService.setEnabled(id, request.enabled()));
    }

    // Nadie se deshabilita a sí mismo (quedaría afuera sin poder volver). Un AREA_ADMIN solo
    // alcanza a los integrantes de su área que no tienen otro rol además de USER.
    void assertCanChangeEnabled(User target, User caller) {
        if (target.getId().equals(caller.getId())) {
            throw new BadRequestException("You cannot change your own access");
        }
        if (currentUserProvider.isSuperAdmin(caller)) {
            return;
        }
        boolean sameArea = caller.getArea() != null && target.getArea() != null
                && caller.getArea().getId().equals(target.getArea().getId());
        boolean onlyUser = target.getRoles().stream()
                .allMatch(r -> CurrentUserProvider.ROLE_USER.equals(r.getName()));
        if (!sameArea || !onlyUser) {
            throw new AccessDeniedException("AREA_ADMIN can only change the access of USER members of their own area");
        }
    }

    // Borrar usuarios: solo el SUPER_ADMIN (Sistemas), en cualquier organización.
    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<Void> deleteUser(@PathVariable Long id) {
        userService.getUserById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        userService.deleteUser(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public UserResponse me() {
        User user = currentUserProvider.getUser();
        return userMapper.toResponse(user);
    }

    @PutMapping("/me")
    public UserResponse updateProfile(@Valid @RequestBody UpdateProfileRequest request) {
        User updated = userService.updateProfile(currentUserProvider.getUser().getId(), request);
        return userMapper.toResponse(updated);
    }

    @PutMapping("/me/password")
    public ResponseEntity<Void> changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        userService.changePassword(currentUserProvider.getUser().getId(), request);
        return ResponseEntity.noContent().build();
    }
}
