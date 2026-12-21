package com.chat.demo.controller.auth;

import com.chat.demo.dto.TwoFactorSetupResponse;
import com.chat.demo.dto.TwoFactorVerifyRequest;
import com.chat.demo.model.User;
import com.chat.demo.security.CurrentUserProvider;
import com.chat.demo.service.auth.TwoFactorService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/2fa")
@RequiredArgsConstructor
public class TwoFactorController {

private final TwoFactorService twoFactorService;
private final CurrentUserProvider currentUserProvider;


/**
 * Paso 1: inicia la configuración de 2FA.
 * Devuelve el secreto y la URI otpauth:// para generar el QR.
 * Requiere estar autenticado.
 */

@PostMapping("/setup")
public ResponseEntity<TwoFactorSetupResponse> setup(){
	User user = currentUserProvider.getUser();
	TwoFactorSetupResponse response =  twoFactorService.generateSetup(user);
	return ResponseEntity.ok(response);
}
	

/**
 * Paso 2: confirma la activación de 2FA con un código TOTP válido.
 * El usuario ya escaneó el QR y pone el código de 6 dígitos.
 */

@PostMapping("/confirm")
public ResponseEntity<Map<String, String>> confirm(
        @Valid @RequestBody TwoFactorVerifyRequest request) {
	
	User user = currentUserProvider.getUser();
	twoFactorService.confirmSetup(user, request.getCode());
	return ResponseEntity.ok(Map.of(
			   "message", "Two-factor authentication has been enabled successfully"	
			));
}
	
/**
 * Desactiva 2FA. Requiere un código válido como confirmación.
 */

@PostMapping("/disable")
public ResponseEntity<Map<String, String>> disable(
        @Valid @RequestBody TwoFactorVerifyRequest request){
	  User user = currentUserProvider.getUser();
      twoFactorService.disable(user, request.getCode());
      return ResponseEntity.ok(Map.of(
              "message", "Two-factor authentication has been disabled"
      ));
	
}

/**
 * Consulta si el usuario actual tiene 2FA activado.
 */
@GetMapping("/status")
public ResponseEntity<Map<String, Boolean>> status() {
	  User user = currentUserProvider.getUser();
      return ResponseEntity.ok(Map.of(
              "twoFactorEnabled", Boolean.TRUE.equals(user.getTwoFactorEnabled())
      ));
}

	
}
