package com.chat.demo.service.auth;

import com.chat.demo.model.AuthProvider;
import com.chat.demo.model.Role;
import com.chat.demo.model.User;
import com.chat.demo.repository.RoleRepository;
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
import java.util.Optional;
import java.util.Set;

@Service
public class GoogleAuthService {

	
	private static final Logger log = LoggerFactory.getLogger(GoogleAuthService.class);
	
	private final UserRepository userRepository;
	private final RoleRepository roleRepository;
	private final JwtService jwtService;
	private final GoogleIdTokenVerifier verifier;
	
	
	public GoogleAuthService(
			UserRepository userRepository, 
			RoleRepository roleRepository, 
			JwtService jwtService,
		     @Value("${google.client-id}") String googleClientId) {
		super();
		this.userRepository = userRepository;
		this.roleRepository = roleRepository;
		this.jwtService = jwtService;
		  this.verifier = new GoogleIdTokenVerifier.Builder(
	                new NetHttpTransport(), GsonFactory.getDefaultInstance())
	                .setAudience(Collections.singletonList(googleClientId))
	                .build();
	}
	

    /**
     * Verifica el ID token de Google, busca o crea el usuario, y devuelve un JWT.
     *
     * Flujo:
     * 1. Verificar el token con Google (firma + expiración + audience)
     * 2. Extraer email, nombre, googleId del token
     * 3. Buscar usuario por email:
     *    - Si existe y es LOCAL → vincular su cuenta con Google (actualizar googleId)
     *    - Si existe y es GOOGLE → login normal
     *    - Si no existe → crear usuario nuevo
     * 4. Generar y devolver JWT
     */
	
	
	@Transactional
	public String authenticateWithGoogle(String idTokenString) {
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
		String firstName = (String) payload.get("given_name");
		String lastName = (String) payload.get("family_name");
		
		if(email == null || email.isBlank()) {
			throw new BadRequestException("Google account has no email");
			
		}
		
		// Buscar o crear usuario
		
		Optional<User> optionalUser = userRepository.findByEmail(email);
		User user;
		
		if(optionalUser.isPresent()) {
			user = optionalUser.get();
			
			//Si es un usuario LOCAL existente, vinculamos su cuenta con Google
			
			 if (user.getAuthProvider() == AuthProvider.LOCAL) {
	                user.setAuthProvider(AuthProvider.GOOGLE);
	                user.setGoogleId(googleId);
	                user.setUpdatedAt(new Date());
	                userRepository.save(user);
	                log.info("Linked Google account to existing user: {}", user.getUserName());
	            }
			
			//Verificar que este habilitado
			
			if(!Boolean.TRUE.equals(user.getEnabled())) {
				throw new BadRequestException("User account is disabled");
			}
		}else {
			//Crear usuario nuevo
			user = createGoogleUser(email,googleId,firstName, lastName);
			log.info("Created  new user from google login: {}",user.getUserName());
		}
		
		//generar JWT  usando CustomUserDetails
		var userDetails = new com.chat.demo.service.auth.CustomUserDetails(user);
		return jwtService.generateToken(userDetails);
		
		
	}
	
	 /**
     * Crea un usuario nuevo a partir de los datos de Google.
     * Se le asigna el rol USER por defecto (sin organización ni área;
     * un administrador puede asignarlas después).
     */
	
	private User createGoogleUser (String email, String googleId, String firstName, String lastName) {
		
		//Buscar el ROL USER por defecto
		Role defaultRole = roleRepository.findByName("USER")
				.orElseThrow(() -> new RuntimeException(
				"Default  role USER  not found. Please seed the database."));
		
		String displayName = (firstName != null) ? firstName : email.split("@")[0];
		String userLastName  = (lastName != null) ? lastName :"";
		
		User user = User.builder()
				.userName(displayName)
				.lastName(userLastName)
				.email(email)
				.password(null) //no necesita contraseña
				.enabled(true)
				.authProvider(AuthProvider.GOOGLE)
				.googleId(googleId)
				.roles(Set.of(defaultRole))
				.createdAt(new Date())
				.updatedAt(new Date())
				.build();
		
		return userRepository.save(user);
	  }		
		
	
	}
	
