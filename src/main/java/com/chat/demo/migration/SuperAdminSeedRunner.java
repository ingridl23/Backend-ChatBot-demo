package com.chat.demo.migration;

import java.util.HashSet;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.chat.demo.model.Role;
import com.chat.demo.repository.RoleRepository;
import com.chat.demo.repository.UserRepository;

import lombok.RequiredArgsConstructor;

/**
 * Crea el rol SUPER_ADMIN (admin de Sistemas/cómputos: gestiona roles, permisos,
 * organizaciones y es el único que modifica documentos de cualquier organización).
 *
 * Si se define app.super-admin.username (variable SUPER_ADMIN_USERNAME), además le
 * agrega ese rol a ese usuario, conservando los que ya tenga. Es la forma de dar de
 * alta al primer SUPER_ADMIN, ya que un ADMIN de organización no puede asignar ese rol.
 * Idempotente: no hace nada si el rol y la asignación ya existen.
 */
@Component
@RequiredArgsConstructor
public class SuperAdminSeedRunner implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(SuperAdminSeedRunner.class);

    static final String SUPER_ADMIN = "SUPER_ADMIN";

    private final RoleRepository roleRepository;
    private final UserRepository userRepository;

    @Value("${app.super-admin.username:}")
    private String superAdminUsername;

    @Override
    @Transactional
    public void run(String... args) {
        Role superAdmin = roleRepository.findByName(SUPER_ADMIN).orElseGet(() -> {
            log.info("Rol {} creado", SUPER_ADMIN);
            return roleRepository.save(Role.builder().name(SUPER_ADMIN).build());
        });

        if (superAdminUsername == null || superAdminUsername.isBlank()) {
            return;
        }

        userRepository.findByUserName(superAdminUsername).ifPresentOrElse(user -> {
            boolean alreadyHasIt = user.getRoles() != null
                    && user.getRoles().stream().anyMatch(r -> SUPER_ADMIN.equals(r.getName()));
            if (alreadyHasIt) {
                return;
            }
            Set<Role> roles = user.getRoles() == null ? new HashSet<>() : new HashSet<>(user.getRoles());
            roles.add(superAdmin);
            user.setRoles(roles);
            userRepository.save(user);
            log.info("Rol {} asignado al usuario '{}'", SUPER_ADMIN, superAdminUsername);
        }, () -> log.warn("app.super-admin.username='{}' no existe; no se asignó el rol {}",
                superAdminUsername, SUPER_ADMIN));
    }
}
