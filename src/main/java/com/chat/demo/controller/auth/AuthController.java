package com.chat.demo.controller.auth;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetails;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.chat.demo.dto.LoginRequest;
import com.chat.demo.service.auth.JwtService;
import lombok.RequiredArgsConstructor;

//--- Imports nuevos ---
import com.chat.demo.dto.ForgotPasswordRequest;
import com.chat.demo.dto.ResetPasswordRequest;
import com.chat.demo.service.auth.PasswordResetService;
import jakarta.validation.Valid;

import com.chat.demo.dto.GoogleAuthRequest;
import com.chat.demo.service.auth.GoogleAuthService;

//--- Imports nuevos para factor de autenticacion
import com.chat.demo.dto.TwoFactorLoginRequest;
import com.chat.demo.service.auth.TwoFactorService;
import com.chat.demo.service.auth.CustomUserDetails;
import com.chat.demo.model.User;
import com.chat.demo.repository.UserRepository;
import com.chat.demo.exception.BadRequestException;



@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);

    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final PasswordResetService passwordResetService;
    private final GoogleAuthService googleAuthService;
    private final TwoFactorService twoFactorService;
   
    private final UserRepository userRepository;

    /*
    @PostMapping("/login")
    public Map<String, String> login(@RequestBody LoginRequest request) {
        Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(
                        request.getUserName(),
                        request.getPassword()
                )
        );

        UserDetails user = (UserDetails) authentication.getPrincipal();
        log.info("Login successful for user: {}", request.getUserName());
        String token = jwtService.generateToken(user);
        return Map.of("token", token);
    }
    */
    
    
    //metodo nuevo para login para que soporte factor de autenticacion con sistema google
    
    
    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> login(@RequestBody LoginRequest request) {
        Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(
                        request.getUserName(),
                        request.getPassword()
                )
        );

        UserDetails userDetails = (UserDetails) authentication.getPrincipal();

        // Obtener el User real para verificar si tiene 2FA
        CustomUserDetails customDetails = (CustomUserDetails) userDetails;
        User user = customDetails.getUser();

        if (Boolean.TRUE.equals(user.getTwoFactorEnabled())) {
            // 2FA activo: devolver token temporal (5 min) en vez del JWT real
            String tempToken = jwtService.generateTempToken(user.getUserName());
            log.info("2FA required for user: {}", request.getUserName());
            return ResponseEntity.ok(Map.of(
                    "requiresTwoFactor", true,
                    "tempToken", tempToken
            ));
        }

        log.info("Login successful for user: {}", request.getUserName());
        String token = jwtService.generateToken(userDetails);
        return ResponseEntity.ok(Map.of(
                "token", token
        ));
    }

    /**
     * Segundo paso del login cuando 2FA está activo.
     * Recibe el token temporal + código TOTP → devuelve el JWT real.
     */
    @PostMapping("/verify-2fa")
    public ResponseEntity<Map<String, String>> verify2fa(
            @Valid @RequestBody TwoFactorLoginRequest request) {

        String username = jwtService.validateTempToken(request.getTempToken());
        User user = userRepository.findByUserName(username)
                .orElseThrow(() -> new BadRequestException("User not found"));

        if (!twoFactorService.verifyCode(user, request.getCode())) {
            throw new BadRequestException("Invalid 2FA code");
        }

        var userDetails = new CustomUserDetails(user);
        String token = jwtService.generateToken(userDetails);

        log.info("2FA verification successful for user: {}", username);
        return ResponseEntity.ok(Map.of("token", token));
    }
    
    
    
    
    

 // --- Endpoints nuevos ---

     /**
      * Paso 1: el usuario pone su email. Siempre responde 200 para no
      * revelar si el email existe (protección contra enumeración de usuarios).
      */
     @PostMapping("/forgot-password")
     public ResponseEntity<Map<String, String>> forgotPassword(
             @Valid @RequestBody ForgotPasswordRequest request) {
         passwordResetService.requestPasswordReset(request.getEmail());
         return ResponseEntity.ok(Map.of(
                 "message", "If the email is registered, you will receive a password reset link"
         ));
     }

     /**
      * Paso 2: el usuario hace clic en el link del email y manda el token
      * junto con la nueva contraseña.
      */
     @PostMapping("/reset-password")
     public ResponseEntity<Map<String, String>> resetPassword(
             @Valid @RequestBody ResetPasswordRequest request) {
         passwordResetService.resetPassword(request.getToken(), request.getNewPassword());
         return ResponseEntity.ok(Map.of(
                 "message", "Password has been reset successfully"
         ));
    }
     
     
     //endpoint para autenticarse con cuenta de google
     @PostMapping("/google")
     public Map<String, String> googleLogin(
             @Valid @RequestBody GoogleAuthRequest request) {
         String token = googleAuthService.authenticateWithGoogle(request.getIdToken());
         return Map.of("token", token);
     }
}
