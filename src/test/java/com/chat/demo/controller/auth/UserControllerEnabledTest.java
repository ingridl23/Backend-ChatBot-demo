package com.chat.demo.controller.auth;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import com.chat.demo.exception.BadRequestException;
import com.chat.demo.mapper.UserMapper;
import com.chat.demo.model.Area;
import com.chat.demo.model.Role;
import com.chat.demo.model.User;
import com.chat.demo.repository.RoleRepository;
import com.chat.demo.security.CurrentUserProvider;
import com.chat.demo.service.auth.UserService;
import com.chat.demo.service.rag.AreaService;

/** Quién puede deshabilitar a quién. */
class UserControllerEnabledTest {

    private final UserController controller = new UserController(mock(UserMapper.class), new CurrentUserProvider(),
            mock(UserService.class), mock(AreaService.class), mock(RoleRepository.class));

    private static User user(long id, Long areaId, String... roleNames) {
        Set<Role> roles = new HashSet<>();
        for (String name : roleNames) {
            roles.add(Role.builder().name(name).build());
        }
        User user = new User();
        user.setId(id);
        user.setRoles(roles);
        user.setArea(areaId == null ? null : Area.builder().id(areaId).build());
        return user;
    }

    private final User areaAdmin = user(1, 3L, "AREA_ADMIN");
    private final User superAdmin = user(2, 1L, "SUPER_ADMIN");

    @Test
    void areaAdminCanDisableUsersOfTheirArea() {
        assertDoesNotThrow(() -> controller.assertCanChangeEnabled(user(9, 3L, "USER"), areaAdmin));
    }

    @Test
    void areaAdminCannotReachOtherAreasOrPrivilegedMembers() {
        for (User target : new User[] { user(9, 4L, "USER"), user(9, null, "USER"), user(9, 3L, "AREA_ADMIN"),
                user(9, 3L, "USER", "ADMIN"), user(9, 3L, "SUPER_ADMIN") }) {
            assertThrows(AccessDeniedException.class, () -> controller.assertCanChangeEnabled(target, areaAdmin));
        }
    }

    @Test
    void superAdminCanDisableAnyoneElse() {
        assertDoesNotThrow(() -> controller.assertCanChangeEnabled(user(9, 4L, "ADMIN"), superAdmin));
    }

    @Test
    void nobodyCanDisableThemselves() {
        assertThrows(BadRequestException.class, () -> controller.assertCanChangeEnabled(superAdmin, superAdmin));
        assertThrows(BadRequestException.class, () -> controller.assertCanChangeEnabled(areaAdmin, areaAdmin));
    }
}
