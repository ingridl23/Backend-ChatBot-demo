package com.chat.demo.model;

import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;

/**
 * Token de un solo uso para recuperación de contraseña.
 * Se borra después de usarse o cuando expira (ver PasswordResetService).
 */
@Entity
@Table(name = "password_reset_tokens")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PasswordResetToken {

@Id
@GeneratedValue(strategy = GenerationType.IDENTITY)
private Long id;

/** Token opaco (UUID): viaja en el link que recibe el usuario por email. */
@Column(nullable = false, unique = true)
private String token;

@ManyToOne(fetch = FetchType.LAZY)
@JoinColumn(name = "user_id", nullable = false)
private User user;

/** Momento exacto en que el token deja de ser válido. */

@Column(nullable = false)
private Instant expiresAt;

@Column (nullable = false)
private Boolean used = false;

public boolean isExpired() {
	return Instant.now().isAfter(expiresAt);
}

	
}
