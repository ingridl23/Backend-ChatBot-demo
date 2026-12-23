package com.chat.demo.service.auth.impl;

import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import com.chat.demo.dto.AdminUpdateUserRequest;
import com.chat.demo.dto.ChangePasswordRequest;
import com.chat.demo.dto.UpdateProfileRequest;
import com.chat.demo.dto.UserRequest;
import com.chat.demo.model.Area;
import com.chat.demo.model.Organization;
import com.chat.demo.model.Role;
import com.chat.demo.model.User;
import com.chat.demo.repository.AreaRepository;
import com.chat.demo.repository.OrganizationRepository;
import com.chat.demo.repository.RoleRepository;
import com.chat.demo.repository.UserRepository;
import com.chat.demo.service.auth.UserService;

import lombok.RequiredArgsConstructor;
import com.chat.demo.exception.ResourceNotFoundException;
import com.chat.demo.exception.BadRequestException;
import com.chat.demo.exception.ConflictException;

@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final OrganizationRepository organizationRepository;
    private final AreaRepository areaRepository;
    private final RoleRepository roleRepository;

    @Override
    public User createUser(UserRequest request) {
        Organization organization = organizationRepository.findById(request.getOrganizationId())
                .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));

        Area area = areaRepository.findById(request.getAreaId())
                .orElseThrow(() -> new ResourceNotFoundException("Area not found"));

        if (!area.getOrganization().getId().equals(organization.getId())) {
            throw new BadRequestException("Area does not belong to the specified organization");
        }

        assertUnique(request.getUserName(), request.getEmail(), null);

        Set<Role> roles = new HashSet<>();
        for (Long roleId : request.getRolesId()) {
            Role role = roleRepository.findById(roleId)
                    .orElseThrow(() -> new ResourceNotFoundException("Role not found: " + roleId));
            roles.add(role);
        }

        User user = User.builder()
                .userName(request.getUserName())
                .lastName(request.getLastName())
                .email(request.getEmail())
                .password(passwordEncoder.encode(request.getPassword()))
                .enabled(request.getEnabled())
                .organization(organization)
                .area(area)
                .roles(roles)
                .createdAt(new Date())
                .updatedAt(new Date())
                .build();

        return userRepository.save(user);
    }

    // El usuario y el email son únicos en la base (constraints únicos). Se controla antes de
    // guardar para devolver un 409 que diga cuál se repite, en lugar del genérico
    // "The request conflicts with existing data". currentId: el usuario que se edita (null en el alta).
    private void assertUnique(String userName, String email, Long currentId) {
        userRepository.findByUserName(userName)
                .filter(other -> !other.getId().equals(currentId))
                .ifPresent(other -> {
                    throw new ConflictException("Ya existe un integrante con el usuario '" + userName + "'.");
                });
        userRepository.findByEmail(email)
                .filter(other -> !other.getId().equals(currentId))
                .ifPresent(other -> {
                    throw new ConflictException("Ya existe un integrante con el email '" + email + "'.");
                });
    }

    @Override
    public List<User> getAllUsers() {
        return userRepository.findAll();
    }

    @Override
    public List<User> getUsersByOrganization(Long organizationId) {
        return userRepository.findByOrganizationId(organizationId);
    }

    @Override
    public List<User> getUsersByArea(Long areaId) {
        return userRepository.findByAreaId(areaId);
    }

    @Override
    public Optional<User> getUserById(Long id) {
        return userRepository.findById(id);
    }

    @Override
    public void deleteUser(Long id) {
        userRepository.deleteById(id);
    }

    @Override
    public void updateUser(Long id, AdminUpdateUserRequest request) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        assertUnique(request.getUserName(), request.getEmail(), user.getId());

        user.setUserName(request.getUserName());
        user.setEmail(request.getEmail());
        if (request.getLastName() != null) {
            user.setLastName(request.getLastName());
        }
        if (request.getEnabled() != null) {
            user.setEnabled(request.getEnabled());
        }
        String pass = request.getPassword();
        if (pass != null && !pass.isBlank()) {
            user.setPassword(passwordEncoder.encode(pass));
        }

        Long areaId = request.getAreaId();
        Set<Long> rolesId = request.getRolesId();

        if (areaId != null) {
            Area area = areaRepository.findById(areaId)
                    .orElseThrow(() -> new ResourceNotFoundException("Area not found"));
            if (!area.getOrganization().getId().equals(user.getOrganization().getId())) {
                throw new BadRequestException("Area does not belong to the user's organization");
            }
            user.setArea(area);
        }

        if (rolesId != null) {
            Set<Role> roles = new HashSet<>();
            for (Long roleId : rolesId) {
                Role role = roleRepository.findById(roleId)
                        .orElseThrow(() -> new ResourceNotFoundException("Role not found: " + roleId));
                roles.add(role);
            }
            user.setRoles(roles);
        }

        user.setUpdatedAt(new Date());

        userRepository.save(user);
    }

    @Override
    public User setEnabled(Long id, boolean enabled) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        user.setEnabled(enabled);
        user.setUpdatedAt(new Date());
        return userRepository.save(user);
    }

    @Override
    public User updateProfile(Long id, UpdateProfileRequest request) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        user.setUserName(request.getUserName());
        user.setLastName(request.getLastName());
        user.setEmail(request.getEmail());
        user.setUpdatedAt(new Date());

        return userRepository.save(user);
    }

    @Override
    public void changePassword(Long id, ChangePasswordRequest request) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        if (!passwordEncoder.matches(request.getCurrentPassword(), user.getPassword())) {
            throw new BadCredentialsException("Current password is incorrect");
        }

        user.setPassword(passwordEncoder.encode(request.getNewPassword()));
        user.setUpdatedAt(new Date());

        userRepository.save(user);
    }
}
