package com.chat.demo.service.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.chat.demo.exception.BadRequestException;
import com.chat.demo.model.AuthProvider;
import com.chat.demo.model.User;
import com.chat.demo.repository.UserRepository;

/** El login con Google solo admite emails que un administrador ya dio de alta. */
class GoogleAuthServiceTest {

	private final UserRepository users = mock(UserRepository.class);
	private final GoogleAuthService service = new GoogleAuthService(users, "client-id");

	private User registered(boolean enabled) {
		User user = User.builder().id(5L).userName("ana").email("ana@x.com").enabled(enabled).build();
		when(users.findFirstByEmailIgnoreCaseOrderById("ana@x.com")).thenReturn(Optional.of(user));
		return user;
	}

	@Test
	void unknownEmailIsRejectedAndNotCreated() {
		when(users.findFirstByEmailIgnoreCaseOrderById("otro@x.com")).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.linkRegisteredUser("otro@x.com", "g1"))
				.isInstanceOf(BadRequestException.class).hasMessage("Google account is not registered");
		verify(users, never()).save(any());
	}

	@Test
	void registeredUserIsLinked() {
		User user = registered(true);

		assertThat(service.linkRegisteredUser("ana@x.com", "g1")).isSameAs(user);
		assertThat(user.getAuthProvider()).isEqualTo(AuthProvider.GOOGLE);
		assertThat(user.getGoogleId()).isEqualTo("g1");
		verify(users).save(user);
	}

	@Test
	void disabledUserIsRejectedWithoutLinking() {
		User user = registered(false);

		assertThatThrownBy(() -> service.linkRegisteredUser("ana@x.com", "g1"))
				.hasMessage("User account is disabled");
		assertThat(user.getAuthProvider()).isEqualTo(AuthProvider.LOCAL);
		verify(users, never()).save(any());
	}
}
