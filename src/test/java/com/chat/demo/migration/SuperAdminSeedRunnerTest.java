package com.chat.demo.migration;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.chat.demo.model.Role;
import com.chat.demo.model.User;
import com.chat.demo.repository.RoleRepository;
import com.chat.demo.repository.UserRepository;

class SuperAdminSeedRunnerTest {

    private final RoleRepository roles = mock(RoleRepository.class);
    private final UserRepository users = mock(UserRepository.class);

    @Test
    void createsTheRoleAndGrantsItKeepingOtherRoles() {
        Role superAdmin = Role.builder().id(9L).name("SUPER_ADMIN").build();
        when(roles.findByName("SUPER_ADMIN")).thenReturn(Optional.empty());
        when(roles.save(any(Role.class))).thenReturn(superAdmin);
        User sistemas = new User();
        sistemas.setUserName("sistemas");
        sistemas.setRoles(new HashSet<>(Set.of(Role.builder().id(1L).name("AREA_ADMIN").build())));
        when(users.findByUserName("sistemas")).thenReturn(Optional.of(sistemas));

        new SuperAdminSeedRunner(roles, users, "sistemas").run();

        verify(roles).save(any(Role.class));
        verify(users).save(sistemas);
        assertTrue(sistemas.getRoles().contains(superAdmin));
        assertTrue(sistemas.getRoles().stream().anyMatch(r -> "AREA_ADMIN".equals(r.getName())));
    }

    @Test
    void isIdempotent() {
        Role superAdmin = Role.builder().id(9L).name("SUPER_ADMIN").build();
        when(roles.findByName("SUPER_ADMIN")).thenReturn(Optional.of(superAdmin));
        User sistemas = new User();
        sistemas.setRoles(new HashSet<>(Set.of(superAdmin)));
        when(users.findByUserName("sistemas")).thenReturn(Optional.of(sistemas));

        new SuperAdminSeedRunner(roles, users, "sistemas").run();

        verify(roles, never()).save(any());
        verify(users, never()).save(any());
    }

    @Test
    void withoutUsernameOnlyCreatesTheRole() {
        when(roles.findByName("SUPER_ADMIN")).thenReturn(Optional.empty());
        when(roles.save(any(Role.class))).thenAnswer(inv -> inv.getArgument(0));

        new SuperAdminSeedRunner(roles, users, "").run();

        verify(roles).save(any(Role.class));
        verify(users, never()).findByUserName(any());
    }
}
