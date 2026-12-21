package com.chat.demo.security;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import com.chat.demo.model.User;
import com.chat.demo.service.auth.CustomUserDetails;

/**
 * Punto único para obtener el usuario autenticado y su alcance multi-tenant
 * (organización, área, roles). Reemplaza los helpers {@code currentUser(...)}
 * que estaban duplicados en cada controller.
 */
@Component
public class CurrentUserProvider {

    public static final String ROLE_ADMIN = "ADMIN";
    public static final String ROLE_AREA_ADMIN = "AREA_ADMIN";
    public static final String ROLE_USER = "USER";
    /** Departamento de Sistemas: incluye todo lo de ADMIN (ver SecurityConfig.roleHierarchy). */
    public static final String ROLE_SUPER_ADMIN = "SUPER_ADMIN";

    /** Usuario autenticado, tenga o no organización asignada. */
    public User getUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof CustomUserDetails details)) {
            throw new AuthenticationCredentialsNotFoundException("No authenticated user");
        }
        return details.getUser();
    }

    /** Usuario autenticado que además pertenece a una organización (caso de casi todos los endpoints). */
    public User requireUser() {
        User user = getUser();
        if (user.getOrganization() == null) {
            throw new AccessDeniedException("Authenticated user has no organization assigned");
        }
        return user;
    }

    public Long organizationId() {
        return requireUser().getOrganization().getId();
    }

    /** Área del usuario, o {@code null} si no tiene una asignada. */
    public Long areaIdOrNull() {
        User user = requireUser();
        return user.getArea() != null ? user.getArea().getId() : null;
    }

    public boolean hasRole(User user, String roleName) {
        return user.getRoles().stream().anyMatch(r -> roleName.equals(r.getName()));
    }

    public boolean hasRole(String roleName) {
        return hasRole(getUser(), roleName);
    }

    // La jerarquía de roles de Spring Security solo aplica a @PreAuthorize y a las reglas de
    // URL; los chequeos hechos en código tienen que usar isAdmin(...) en lugar de
    // hasRole(user, "ADMIN") para que un SUPER_ADMIN cuente como ADMIN.
    public boolean isAdmin(User user) {
        return hasRole(user, ROLE_ADMIN) || isSuperAdmin(user);
    }

    public boolean isAdmin() {
        return isAdmin(getUser());
    }

    public boolean isSuperAdmin(User user) {
        return hasRole(user, ROLE_SUPER_ADMIN);
    }

    /**
     * Para recursos personales (conversaciones, mensajes): acceso solo al dueño, o a un
     * ADMIN (o SUPER_ADMIN) de la misma organización que el dueño. Lanza 403 en cualquier otro caso.
     */
    public void assertOwnerOrOrgAdmin(User owner) {
        User caller = requireUser();
        if (owner != null && owner.getId().equals(caller.getId())) {
            return;
        }
        boolean sameOrg = owner != null && owner.getOrganization() != null
                && owner.getOrganization().getId().equals(caller.getOrganization().getId());
        if (!sameOrg || !isAdmin(caller)) {
            throw new AccessDeniedException("Resource does not belong to the authenticated user");
        }
    }

    /** Lanza 403 si el recurso no pertenece a la organización del usuario autenticado. */
    public void assertSameOrganization(Long resourceOrganizationId) {
        if (resourceOrganizationId == null || !resourceOrganizationId.equals(organizationId())) {
            throw new AccessDeniedException("Resource does not belong to the authenticated user's organization");
        }
    }
}
