package com.chat.demo.dto;



import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class TwoFactorLoginRequest {

    /** Token temporal que se devolvió en el login cuando 2FA está activo. */
    @NotBlank(message = "Temp token is required")
    private String tempToken;

    /** Código TOTP de 6 dígitos. */
    @NotBlank(message = "Code is required")
    private String code;
}
