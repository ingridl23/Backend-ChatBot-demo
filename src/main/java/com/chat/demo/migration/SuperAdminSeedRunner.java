package com.chat.demo.migration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.chat.demo.model.Role;
import com.chat.demo.model.User;
import com.chat.demo.repository.RoleRepository;
import com.chat.demo.repository.UserRepository;
import com.chat.demo.security.CurrentUserProvider;

/**
 * Crea el rol SUPER_ADMIN (Sistemas) si no existe y se lo agrega al usuario indicado en
 * app.super-admin.username (variable SUPER_ADMIN_USERNAME), conservando sus otros roles.
 * Idempotente y en todos los perfiles (no hay Flyway/Liquibase en el proyecto).
 *
 * Es la única forma de otorgar el primer SUPER_ADMIN: un ADMIN de organización no puede asignar
 * ese rol (UserController.assertCanAssignRoles), un AREA_ADMIN solo da de alta con rol USER
 * y solo un SUPER_ADMIN puede editar usuarios.
 */
@Component
public class SuperAdminSeedRunner implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(SuperAdminSeedRunner.class);

    private final RoleRepository roleRepository;
    private final UserRepository userRepository;
    private final String superAdminUsername;

    public SuperAdminSeedRunner(RoleRepository roleRepository, UserRepository userRepository,
                                @Value("${app.super-admin.username:}") String superAdminUsername) {
        this.roleRepository = roleRepository;
        this.userRepository = userRepository;
        this.superAdminUsername = superAdminUsername;
    }

    @Override
    @Transactional
    public void run(String... args) {
        Role superAdmin = roleRepository.findByName(CurrentUserProvider.ROLE_SUPER_ADMIN)
                .orElseGet(() -> {
                    log.info("Creating role {}", CurrentUserProvider.ROLE_SUPER_ADMIN);
                    return roleRepository.save(Role.builder().name(CurrentUserProvider.ROLE_SUPER_ADMIN).build());
                });

        if (superAdminUsername == null || superAdminUsername.isBlank()) {
            log.info("app.super-admin.username is empty: no user is granted {} on startup",
                    CurrentUserProvider.ROLE_SUPER_ADMIN);
            return;
        }

        User user = userRepository.findByUserName(superAdminUsername.trim()).orElse(null);
        if (user == null) {
            log.warn("app.super-admin.username='{}' does not match any user: {} not granted",
                    superAdminUsername, CurrentUserProvider.ROLE_SUPER_ADMIN);
            return;
        }
        boolean alreadyGranted = user.getRoles().stream()
                .anyMatch(r -> CurrentUserProvider.ROLE_SUPER_ADMIN.equals(r.getName()));
        if (!alreadyGranted) {
            user.getRoles().add(superAdmin);
            userRepository.save(user);
            log.info("Granted {} to user '{}'", CurrentUserProvider.ROLE_SUPER_ADMIN, user.getUserName());
        }
    }
}
