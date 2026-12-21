package com.chat.demo.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class TwoFactorVerifyRequest {

	/** Codigo de 6 digitos de google authenticator / Authy **/
	
	@NotBlank(message = "Code is required")
	private String code;
}
