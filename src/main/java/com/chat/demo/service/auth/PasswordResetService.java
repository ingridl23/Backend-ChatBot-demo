package com.chat.demo.service.auth;
import com.chat.demo.exception.BadRequestException;
import com.chat.demo.model.PasswordResetToken;
import com.chat.demo.model.User;
import com.chat.demo.repository.PasswordResetTokenRepository;
import com.chat.demo.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;

@Service

public class PasswordResetService {
	
private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);

private final UserRepository userRepository;
private final PasswordResetTokenRepository tokenRepository;
private final PasswordEncoder passwordEncoder;
private final EmailService emailService;


@Value("${app.password-reset.token-expiry-minutes:30}")
private int tokenExpiryMinutes;

@Value("${app.frontend.base-url:http://localhost:4200}")
private String frontendBasedUrl;


public PasswordResetService(
        UserRepository userRepository,
        PasswordResetTokenRepository tokenRepository,
        PasswordEncoder passwordEncoder,
        EmailService emailService,
        @Value("${app.password-reset.token-expiry-minutes:30}") int tokenExpiryMinutes,
        @Value("${app.frontend.base-url:http://localhost:4200}") String frontendBaseUrl) {
    this.userRepository = userRepository;
    this.tokenRepository = tokenRepository;
    this.passwordEncoder = passwordEncoder;
    this.emailService = emailService;
    this.tokenExpiryMinutes = tokenExpiryMinutes;
    this.frontendBasedUrl = frontendBaseUrl;
}



/**
 * Genera un token de recuperación y manda el email.
 * IMPORTANTE: siempre responde 200 aunque el email no exista, para no revelar
 * qué cuentas están registradas (enumeración de usuarios).
 */


@Transactional
public void requestPasswordReset(String email) {
	Optional<User>optionalUser = userRepository.findByEmail(email);
	
	 if (optionalUser.isEmpty()) {
		 
		 //No se revela si el email no existe: logueamos y respondemos igual
		 
		 log.debug("Password reset request for unknown email:{}, email");
		 return; 
	 }
	 
	 User user =optionalUser.get();
	 
	 //Si el usuario esta deshabilitado, tampoco revelamos nada.
	 
	 if(!Boolean.TRUE.equals(user.getEnabled())) {
		 log.debug("Password reset requested for disabled user: {}", user.getUserName());
		 return;
		 
	 }
	 
	 String token = UUID.randomUUID().toString();
	 
	 Instant expiresAt =Instant.now().plus(tokenExpiryMinutes, ChronoUnit.MINUTES);
	 
	 
	 PasswordResetToken resetToken = PasswordResetToken.builder()
			 .token(token)
			 .user(user)
			 .expiresAt(expiresAt)
			 .used(false)
			 .build();
	 
	 tokenRepository.save(resetToken);
	 
	 String resetLink = frontendBasedUrl + "/reset-password?token=" + token;
	 
	 emailService.sendPasswordResetEmail(user.getEmail(), user.getUserName(), resetLink);
	 
	 log.info("Password reset token generated for user: {}",user.getUserName());
	 
}
/**
 * Valida el token y cambia la contraseña. El token se marca como usado para
 * que no se pueda reutilizar.
 */

@Transactional

public void resetPassword(String token, String newPassword) {
	
	
	// Busqueda del token 
	PasswordResetToken resetToken = tokenRepository.findByTokenAndUsedFalse(token).orElseThrow(() -> new BadRequestException("Invalid or expired reset token"));
	
    if(resetToken.isExpired()) {
	    throw new BadRequestException("Reset token has expired");
	
      }
    
    
    // Cambia la contraseña del usuario
    User user = resetToken.getUser();
    user.setPassword(passwordEncoder.encode(newPassword));
    user.setUpdatedAt(new Date());
    userRepository.save(user);
    
    
    //Marcar como usado para que no se pueda reusar
    
    resetToken.setUsed(true);
    tokenRepository.save(resetToken);
    
    log.info("Password reset completed for user: {} ", user.getUserName());
    
}

/** Limpieza de tokens vencidos o usados (llamar desde un @Scheduled o al arrancar). */

@Transactional
public int  cleanupExpiredTokens() {
	
	return tokenRepository.deleteExpiredOrUsed(Instant.now());
	
}



}
