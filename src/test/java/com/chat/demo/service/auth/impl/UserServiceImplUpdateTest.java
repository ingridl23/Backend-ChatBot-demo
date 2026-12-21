package com.chat.demo.service.auth.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.chat.demo.dto.AdminUpdateUserRequest;
import com.chat.demo.exception.ConflictException;
import com.chat.demo.model.User;
import com.chat.demo.repository.AreaRepository;
import com.chat.demo.repository.OrganizationRepository;
import com.chat.demo.repository.RoleRepository;
import com.chat.demo.repository.UserRepository;

/** Edición de un integrante desde el panel (PUT /api/users/{id}). */
@ExtendWith(MockitoExtension.class)
class UserServiceImplUpdateTest {

	@Mock private UserRepository userRepository;
	@Mock private RoleRepository roleRepository;
	@Mock private AreaRepository areaRepository;
	@Mock private OrganizationRepository organizationRepository;
	@Mock private PasswordEncoder passwordEncoder;
	@InjectMocks private UserServiceImpl service;

	private User existing() {
		return User.builder().id(5L).userName("ana").lastName("perez").email("ana@x.com")
				.password("hash").enabled(true).build();
	}

	private AdminUpdateUserRequest request(String lastName, Boolean enabled) {
		AdminUpdateUserRequest r = new AdminUpdateUserRequest();
		r.setUserName("ana2");
		r.setEmail("ana2@x.com");
		r.setLastName(lastName);
		r.setEnabled(enabled);
		return r;
	}

	@Test
	void savesLastNameAndEnabled() {
		User user = existing();
		when(userRepository.findById(5L)).thenReturn(Optional.of(user));

		service.updateUser(5L, request("gomez", false));

		verify(userRepository).save(user);
		assertThat(user.getUserName()).isEqualTo("ana2");
		assertThat(user.getEmail()).isEqualTo("ana2@x.com");
		assertThat(user.getLastName()).isEqualTo("gomez");
		assertThat(user.getEnabled()).isFalse();
		assertThat(user.getPassword()).isEqualTo("hash");
	}

	@Test
	void nullOptionalFieldsKeepTheCurrentValues() {
		User user = existing();
		when(userRepository.findById(5L)).thenReturn(Optional.of(user));

		service.updateUser(5L, request(null, null));

		assertThat(user.getLastName()).isEqualTo("perez");
		assertThat(user.getEnabled()).isTrue();
	}

	@Test
	void userNameOfAnotherMemberIsAConflictWithAClearMessage() {
		when(userRepository.findById(5L)).thenReturn(Optional.of(existing()));
		when(userRepository.findByUserName("ana2"))
				.thenReturn(Optional.of(User.builder().id(9L).userName("ana2").build()));

		assertThatThrownBy(() -> service.updateUser(5L, request("gomez", true)))
				.isInstanceOf(ConflictException.class)
				.hasMessageContaining("usuario 'ana2'");
		verify(userRepository, never()).save(any());
	}

	@Test
	void emailOfAnotherMemberIsAConflictWithAClearMessage() {
		when(userRepository.findById(5L)).thenReturn(Optional.of(existing()));
		when(userRepository.findByEmail("ana2@x.com"))
				.thenReturn(Optional.of(User.builder().id(9L).email("ana2@x.com").build()));

		assertThatThrownBy(() -> service.updateUser(5L, request("gomez", true)))
				.isInstanceOf(ConflictException.class)
				.hasMessageContaining("email 'ana2@x.com'");
	}

	@Test
	void keepingTheirOwnUserNameAndEmailIsNotAConflict() {
		User user = existing();
		when(userRepository.findById(5L)).thenReturn(Optional.of(user));
		when(userRepository.findByUserName("ana2")).thenReturn(Optional.of(user));
		when(userRepository.findByEmail("ana2@x.com")).thenReturn(Optional.of(user));

		service.updateUser(5L, request("gomez", true));

		verify(userRepository).save(user);
	}
}
