package com.chat.demo.dto;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class TwoFactorSetupResponse {

	/**Secreto en base32 (para ingreso manual en la app) **/
	
	private String secret;
	
	/** URI otpauth:// para generar el QR en el frontend */
	
	private String qrCodeUri;
	
	
}
