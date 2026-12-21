package com.chat.demo.model;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Sin @Builder.Default, Lombok ignora el valor inicial del campo y User.builder() deja null en
 * columnas NOT NULL: el insert falla (DataInitializer, alta de usuarios, login con Google).
 */
class UserBuilderDefaultsTest {

	@Test
	void builderKeepsTheDefaultsOfTheNotNullFlags() {
		User user = User.builder().userName("x").build();

		assertThat(user.getAccountNonLocked()).isTrue();
		assertThat(user.getAccountNonExpired()).isTrue();
		assertThat(user.getCredentialsNonExpired()).isTrue();
		assertThat(user.getTwoFactorEnabled()).isFalse();
		assertThat(user.getAuthProvider()).isEqualTo(AuthProvider.LOCAL);
	}
}
