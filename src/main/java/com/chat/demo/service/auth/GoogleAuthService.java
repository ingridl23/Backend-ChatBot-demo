package com.chat.demo.service.auth;

import com.chat.demo.model.AuthProvider;
import com.chat.demo.model.User;
import com.chat.demo.repository.UserRepository;
import com.chat.demo.exception.BadRequestException;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.Date;

@Service
public class GoogleAuthService {

	
	private static final Logger log = LoggerFactory.getLogger(GoogleAuthService.class);
	
	private final UserRepository userRepository;
	private final GoogleIdTokenVerifier verifier;
	
	
	public GoogleAuthService(
			UserRepository userRepository, 
		     @Value("${google.client-id}") String googleClientId) {
		super();
		this.userRepository = userRepository;
		  this.verifier = new GoogleIdTokenVerifier.Builder(
	                new NetHttpTransport(), GsonFactory.getDefaultInstance())
	                .setAudience(Collections.singletonList(googleClientId))
	                .build();
	}
	

    /**
     * Verifica el ID token de Google, busca al usuario ya dado de alta, y lo devuelve.
     * El token lo genera AuthController, que antes controla si el usuario tiene 2FA activo.
     *
     * Flujo:
     * 1. Verificar el token con Google (firma + expiración + audience)
     * 2. Extraer email y googleId del token
     * 3. Buscar usuario por email:
     *    - Si existe y es LOCAL → vincular su cuenta con Google (actualizar googleId)
     *    - Si existe y es GOOGLE → login normal
     *    - Si no existe → se rechaza (el alta la hace un administrador)
     * 4. Devolver el usuario
     */
	
	
	@Transactional
	public User authenticateWithGoogle(String idTokenString) {
		//Verificar el token con google
		GoogleIdToken idToken;
		try {
			idToken = verifier.verify(idTokenString);
			
		}catch(Exception e){
			log.error("Error veryfying Google  ID token", e);
			throw new BadRequestException("Invalid Google token");
		}
		
		if(idToken == null) {
			throw new BadRequestException("Invalid Google token");
			
		}
		
		//Extraer datos del token
		GoogleIdToken.Payload payload = idToken.getPayload();
		String email = payload.getEmail();
		String googleId = payload.getSubject();
		
		if(email == null || email.isBlank()) {
			throw new BadRequestException("Google account has no email");
			
		}
		
		// Se vincula por email: tiene que ser uno que Google haya verificado, si no alguien podría
		// entrar a la cuenta de otra persona declarando su dirección.
		if(!Boolean.TRUE.equals(payload.getEmailVerified())) {
			throw new BadRequestException("Google account email is not verified");
		}
		
		return linkRegisteredUser(email, googleId);
	}
	
	/**
	 * Busca al usuario dado de alta con ese email y, si era LOCAL, vincula su cuenta de Google.
	 * Nunca crea usuarios: el alta la hace un administrador, que asigna organización, área y rol.
	 */
	User linkRegisteredUser(String email, String googleId) {
		User user = userRepository.findFirstByEmailIgnoreCaseOrderById(email)
				.orElseThrow(() -> new BadRequestException("Google account is not registered"));
		
		if(!Boolean.TRUE.equals(user.getEnabled())) {
			throw new BadRequestException("User account is disabled");
		}
		
		if (user.getAuthProvider() == AuthProvider.LOCAL) {
			user.setAuthProvider(AuthProvider.GOOGLE);
			user.setGoogleId(googleId);
			user.setUpdatedAt(new Date());
			userRepository.save(user);
			log.info("Linked Google account to existing user: {}", user.getUserName());
		}
		return user;
	}
}
