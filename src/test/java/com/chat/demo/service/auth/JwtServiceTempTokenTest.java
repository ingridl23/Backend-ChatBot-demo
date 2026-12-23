package com.chat.demo.service.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;

import org.junit.jupiter.api.Test;

import com.chat.demo.exception.BadRequestException;
import com.chat.demo.model.User;

/** El token temporal del login con 2FA no puede usarse como sesión, ni al revés. */
class JwtServiceTempTokenTest {

	private final JwtService service = new JwtService(Base64.getEncoder().encodeToString(new byte[32]));
	private final CustomUserDetails ana = new CustomUserDetails(User.builder().userName("ana").build());

	@Test
	void tempTokenIsNotAValidSession() {
		assertThat(service.isTokenValid(service.generateTempToken("ana"), ana)).isFalse();
	}

	@Test
	void sessionTokenIsValid() {
		assertThat(service.isTokenValid(service.generateToken(ana), ana)).isTrue();
	}

	@Test
	void onlyTheTempTokenPassesTheSecondStep() {
		assertThat(service.validateTempToken(service.generateTempToken("ana"))).isEqualTo("ana");
		assertThatThrownBy(() -> service.validateTempToken(service.generateToken(ana)))
				.isInstanceOf(BadRequestException.class);
	}
}
