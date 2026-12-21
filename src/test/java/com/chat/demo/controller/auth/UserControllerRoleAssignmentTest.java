package com.chat.demo.controller.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import com.chat.demo.dto.UserRequest;
import com.chat.demo.mapper.UserMapper;
import com.chat.demo.model.Area;
import com.chat.demo.model.Role;
import com.chat.demo.model.User;
import com.chat.demo.repository.RoleRepository;
import com.chat.demo.security.CurrentUserProvider;
import com.chat.demo.service.auth.UserService;
import com.chat.demo.service.rag.AreaService;

/** Un AREA_ADMIN agrega integrantes solo a su área y con rol USER, sin importar el body. */
class UserControllerRoleAssignmentTest {

    private final RoleRepository roles = mock(RoleRepository.class);
    private final UserController controller = new UserController(mock(UserMapper.class), new CurrentUserProvider(),
            mock(UserService.class), mock(AreaService.class), roles);

    private static User userWith(String... roleNames) {
        Set<Role> set = new HashSet<>();
        for (String name : roleNames) {
            set.add(Role.builder().name(name).build());
        }
        User user = new User();
        user.setRoles(set);
        return user;
    }

    @Test
    void areaAdminAddsMembersToTheirOwnAreaWithUserRoleOnly() {
        when(roles.findByName("USER")).thenReturn(Optional.of(Role.builder().id(1L).name("USER").build()));
        User areaAdmin = userWith("AREA_ADMIN");
        areaAdmin.setArea(Area.builder().id(3L).build());

        UserRequest request = new UserRequest();
        request.setAreaId(99L);              // otra área: se ignora
        request.setRolesId(Set.of(9L));      // p. ej. SUPER_ADMIN: se ignora
        controller.applyAreaAdminScope(request, areaAdmin);

        assertEquals(3L, request.getAreaId());
        assertEquals(Set.of(1L), request.getRolesId());
    }

    @Test
    void areaAdminWithoutAreaCannotAddMembers() {
        assertThrows(AccessDeniedException.class,
                () -> controller.applyAreaAdminScope(new UserRequest(), userWith("AREA_ADMIN")));
    }
}
