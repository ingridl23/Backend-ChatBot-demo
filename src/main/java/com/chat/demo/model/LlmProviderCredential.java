package com.chat.demo.model;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Proveedor de LLM cargado desde el panel. Global: no depende de la organización.
 * Los campos null se heredan del proveedor de application.properties con el mismo
 * providerId, si existe (ver LlmProviderRefresher).
 */
@Entity
@Table(name = "llm_provider_credentials")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LlmProviderCredential {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Id usado en la cadena y en AISettings.provider ("groq", "openai"...), en minúsculas. */
    @Column(name = "provider_id", nullable = false, unique = true, length = 50)
    private String providerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "provider_type", length = 30)
    private LlmProviderType providerType;

    /** API key cifrada con CredentialCipher; nunca en claro. */
    @Column(name = "api_key_encrypted", columnDefinition = "TEXT")
    private String apiKeyEncrypted;

    private String baseUrl;

    @Column(length = 150)
    private String defaultModel;

    /** Modelos permitidos además del default, separados por coma. */
    @Column(columnDefinition = "TEXT")
    private String allowedModels;

    private Boolean supportsTemperature;

    private Integer maxTokensFloor;

    /** Menor = se intenta primero. */
    private Integer priority;

    @Builder.Default
    @Column(nullable = false)
    private Boolean enabled = Boolean.TRUE;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
