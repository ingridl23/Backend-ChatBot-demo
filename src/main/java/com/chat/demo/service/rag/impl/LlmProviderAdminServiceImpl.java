package com.chat.demo.service.rag.impl;

import java.net.URI;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chat.demo.dto.ActiveLlmProviderResponse;
import com.chat.demo.dto.GuardrailSettingsRequest;
import com.chat.demo.dto.GuardrailSettingsResponse;
import com.chat.demo.dto.LlmProviderRequest;
import com.chat.demo.dto.LlmProviderResponse;
import com.chat.demo.dto.LlmProviderTestResponse;
import com.chat.demo.dto.LlmProvidersOverviewResponse;
import com.chat.demo.exception.BadRequestException;
import com.chat.demo.exception.ConflictException;
import com.chat.demo.exception.ResourceNotFoundException;
import com.chat.demo.guardrail.GuardrailTargets;
import com.chat.demo.llm.CredentialCipher;
import com.chat.demo.llm.DynamicChatClientFactory;
import com.chat.demo.llm.LlmErrorClassifier;
import com.chat.demo.llm.LlmProvider;
import com.chat.demo.llm.LlmProviderRefresher;
import com.chat.demo.llm.LlmProviderRegistry;
import com.chat.demo.llm.StaticLlmProviders;
import com.chat.demo.model.GuardrailSettings;
import com.chat.demo.model.LlmProviderCredential;
import com.chat.demo.model.LlmProviderType;
import com.chat.demo.repository.GuardrailSettingsRepository;
import com.chat.demo.repository.LlmProviderCredentialRepository;
import com.chat.demo.service.rag.LlmProviderAdminService;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class LlmProviderAdminServiceImpl implements LlmProviderAdminService {

    private static final Logger log = LoggerFactory.getLogger(LlmProviderAdminServiceImpl.class);

    static final Pattern PROVIDER_ID = Pattern.compile("[a-z0-9][a-z0-9_-]{0,49}");
    static final int MAX_MODEL_LENGTH = 150;
    static final int MAX_PRIORITY = 100_000;
    // Lo suficiente para que un modelo con razonamiento (gpt-oss, Claude) llegue a contestar.
    static final int TEST_MAX_TOKENS = 256;
    static final String TEST_PROMPT = "Respondé únicamente con la palabra OK.";

    private final LlmProviderCredentialRepository repository;
    private final GuardrailSettingsRepository guardrailRepository;
    private final CredentialCipher cipher;
    private final LlmProviderRefresher refresher;
    private final LlmProviderRegistry registry;
    private final StaticLlmProviders staticProviders;
    private final GuardrailTargets guardrailTargets;

    // ===================== Consulta =====================

    @Override
    @Transactional(readOnly = true)
    public LlmProvidersOverviewResponse overview() {
        List<LlmProviderCredential> rows = repository.findAll();
        Map<String, LlmProviderCredential> rowsById = rows.stream()
                .collect(Collectors.toMap(LlmProviderCredential::getProviderId, Function.identity()));

        List<ActiveLlmProviderResponse> chain = registry.providers().stream()
                .map(p -> new ActiveLlmProviderResponse(p.id(), p.defaultModel(), List.copyOf(p.allowedModels()),
                        usesPanel(rowsById.get(p.id())) ? "PANEL" : "PROPERTIES"))
                .toList();
        List<LlmProviderResponse> panel = rows.stream()
                .sorted((a, b) -> a.getProviderId().compareTo(b.getProviderId()))
                .map(this::toResponse)
                .toList();
        return new LlmProvidersOverviewResponse(cipher.isConfigured(), chain, panel,
                new ArrayList<>(staticProviders.ids()));
    }

    @Override
    @Transactional(readOnly = true)
    public LlmProviderResponse findById(Long id) {
        return toResponse(require(id));
    }

    // ===================== Alta, modificación y baja =====================

    @Override
    @Transactional
    public LlmProviderResponse create(LlmProviderRequest request) {
        String providerId = normalizeProviderId(request.getProviderId());
        if (repository.findByProviderId(providerId).isPresent()) {
            throw new ConflictException("Ya existe el proveedor '" + providerId + "' en el panel: modificalo en lugar de crearlo");
        }
        LlmProviderCredential row = LlmProviderCredential.builder()
                .providerId(providerId)
                .enabled(Boolean.TRUE)
                .createdAt(LocalDateTime.now())
                .build();
        apply(row, request);
        validateComplete(row);
        repository.save(row);
        applyChanges("creó", providerId);
        return toResponse(row);
    }

    @Override
    @Transactional
    public LlmProviderResponse update(Long id, LlmProviderRequest request) {
        LlmProviderCredential row = require(id);
        if (request.getProviderId() != null
                && !row.getProviderId().equals(LlmProviderRegistry.normalizeId(request.getProviderId()))) {
            throw new BadRequestException("El id del proveedor no se puede cambiar: borrá la fila y creá otra");
        }
        apply(row, request);
        validateComplete(row);
        repository.save(row);
        applyChanges("modificó", row.getProviderId());
        return toResponse(row);
    }

    @Override
    @Transactional
    public void delete(Long id) {
        LlmProviderCredential row = require(id);
        repository.delete(row);
        applyChanges("borró", row.getProviderId());
    }

    // Guarda y recarga los proveedores en la misma transacción: si el cambio deja el chat
    // sin proveedores, la excepción la deshace y el registry queda como estaba.
    private void applyChanges(String action, String providerId) {
        repository.flush();
        try {
            refresher.refresh();
        } catch (IllegalStateException e) {
            throw new ConflictException("El cambio dejaría el chat sin ningún proveedor habilitado. "
                    + "Habilitá otro proveedor antes de apagar este.");
        }
        log.info("Proveedor de LLM '{}': {} {} desde el panel", providerId, currentUser(), action);
    }

    // Copia lo que vino en la request (null = no cambia; texto vacío = borra el valor del panel).
    private void apply(LlmProviderCredential row, LlmProviderRequest request) {
        if (request.getProviderType() != null) {
            row.setProviderType(request.getProviderType());
        }
        if (Boolean.TRUE.equals(request.getClearApiKey())) {
            row.setApiKeyEncrypted(null);
        }
        if (request.getApiKey() != null && !request.getApiKey().isBlank()) {
            if (!cipher.isConfigured()) {
                throw new ConflictException("El servidor no tiene configurada LLM_CREDENTIALS_KEY: no se pueden "
                        + "guardar API keys desde el panel");
            }
            row.setApiKeyEncrypted(cipher.encrypt(request.getApiKey().trim()));
        }
        if (request.getBaseUrl() != null) {
            row.setBaseUrl(blankToNull(request.getBaseUrl()));
            if (row.getBaseUrl() != null) {
                validateUrl(row.getBaseUrl());
            }
        }
        if (request.getDefaultModel() != null) {
            row.setDefaultModel(validModel(blankToNull(request.getDefaultModel()), "defaultModel"));
        }
        if (request.getAllowedModels() != null) {
            List<String> models = request.getAllowedModels().stream()
                    .filter(m -> m != null && !m.isBlank())
                    .map(m -> validModel(m.trim(), "allowedModels"))
                    .distinct()
                    .toList();
            // Lista vacía = ninguno además del default (distinto de null, que hereda).
            row.setAllowedModels(String.join(",", models));
        }
        if (request.getSupportsTemperature() != null) {
            row.setSupportsTemperature(request.getSupportsTemperature());
        }
        if (request.getMaxTokensFloor() != null) {
            if (request.getMaxTokensFloor() < 1) {
                throw new BadRequestException("maxTokensFloor tiene que ser al menos 1");
            }
            row.setMaxTokensFloor(request.getMaxTokensFloor());
        }
        if (request.getPriority() != null) {
            if (request.getPriority() < 0 || request.getPriority() > MAX_PRIORITY) {
                throw new BadRequestException("priority tiene que estar entre 0 y " + MAX_PRIORITY);
            }
            row.setPriority(request.getPriority());
        }
        if (request.getEnabled() != null) {
            row.setEnabled(request.getEnabled());
        }
        row.setUpdatedAt(LocalDateTime.now());
    }

    // Un proveedor nuevo (o de otro tipo que el de properties) no hereda nada: necesita todo.
    private void validateComplete(LlmProviderCredential row) {
        validateComplete(row, false);
    }

    // hasPlainKey: la prueba trae una key en claro que todavía no se guardó.
    private void validateComplete(LlmProviderCredential row, boolean hasPlainKey) {
        StaticLlmProviders.Defaults defaults = staticProviders.defaults(row.getProviderId()).orElse(null);
        LlmProviderType type = row.getProviderType() != null ? row.getProviderType()
                : defaults != null ? defaults.getType() : null;
        if (type == null) {
            throw new BadRequestException("Indicá el tipo de proveedor: " + Arrays.toString(LlmProviderType.values()));
        }
        if (defaults != null && defaults.getType() == type) {
            return;
        }
        if (row.getApiKeyEncrypted() == null && !hasPlainKey) {
            throw new BadRequestException("Falta la API key del proveedor '" + row.getProviderId() + "'");
        }
        if (row.getDefaultModel() == null) {
            throw new BadRequestException("Falta el modelo por defecto (defaultModel)");
        }
        if (type == LlmProviderType.OPENAI_COMPATIBLE && row.getBaseUrl() == null
                && !DynamicChatClientFactory.hasDefaultBaseUrl(row.getProviderId())) {
            throw new BadRequestException("Falta la URL base del proveedor (por ejemplo https://api.openai.com)");
        }
    }

    // ===================== Prueba =====================

    @Override
    @Transactional(readOnly = true)
    public LlmProviderTestResponse test(LlmProviderRequest request) {
        String providerId = normalizeProviderId(request.getProviderId());
        // Se parte de la fila guardada (si existe) para no tener que reenviar la key.
        LlmProviderCredential existing = repository.findByProviderId(providerId).orElse(null);
        LlmProviderCredential candidate = existing == null
                ? LlmProviderCredential.builder().providerId(providerId).enabled(Boolean.TRUE).build()
                : copyOf(existing);
        // La key a probar no se cifra (no se guarda): la prueba no necesita LLM_CREDENTIALS_KEY.
        String plainKey = blankToNull(request.getApiKey());
        request.setApiKey(null);
        apply(candidate, request);
        validateComplete(candidate, plainKey != null);
        return runTest(candidate, plainKey);
    }

    @Override
    @Transactional(readOnly = true)
    public LlmProviderTestResponse test(Long id) {
        return runTest(require(id), null);
    }

    private LlmProviderTestResponse runTest(LlmProviderCredential candidate, String plainKey) {
        String providerId = candidate.getProviderId();
        LlmProvider provider;
        try {
            provider = refresher.preview(candidate, plainKey);
        } catch (RuntimeException e) {
            return new LlmProviderTestResponse(false, providerId, candidate.getDefaultModel(), null,
                    "No se pudo armar el proveedor: " + e.getMessage());
        }
        long start = System.nanoTime();
        try {
            String content = provider.chatClient().prompt()
                    .options(ChatOptions.builder().model(provider.defaultModel())
                            .maxTokens(Math.max(TEST_MAX_TOKENS, provider.maxTokensFloor())).build())
                    .user(TEST_PROMPT)
                    .call()
                    .content();
            long ms = (System.nanoTime() - start) / 1_000_000;
            if (content == null || content.isBlank()) {
                return new LlmProviderTestResponse(false, providerId, provider.defaultModel(), ms,
                        "El proveedor respondió vacío");
            }
            log.info("Prueba del proveedor de LLM '{}' ({}) por {}: OK en {} ms", providerId,
                    provider.defaultModel(), currentUser(), ms);
            return new LlmProviderTestResponse(true, providerId, provider.defaultModel(), ms, truncate(content.strip(), 200));
        } catch (RuntimeException e) {
            long ms = (System.nanoTime() - start) / 1_000_000;
            return new LlmProviderTestResponse(false, providerId, provider.defaultModel(), ms,
                    describe(e, secretOf(candidate, plainKey)));
        }
    }

    // Mensaje para el panel: qué tipo de falla fue y el detalle del proveedor, sin la key.
    private static String describe(RuntimeException e, String secret) {
        String kind = switch (LlmErrorClassifier.classify(e)) {
            case BLOCKED -> "API key inválida, sin permisos o sin créditos";
            case UNAVAILABLE -> "El proveedor no respondió (caído, límite de uso o timeout)";
            case REQUEST_ERROR -> "El proveedor rechazó el pedido (¿el modelo existe para este proveedor?)";
        };
        String detail = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        if (secret != null && !secret.isBlank()) {
            detail = detail.replace(secret, "••••");
        }
        return kind + ": " + truncate(detail, 300);
    }

    private String secretOf(LlmProviderCredential candidate, String plainKey) {
        if (plainKey != null && !plainKey.isBlank()) {
            return plainKey.trim();
        }
        try {
            return candidate.getApiKeyEncrypted() == null ? null : cipher.decrypt(candidate.getApiKeyEncrypted());
        } catch (RuntimeException e) {
            return null;
        }
    }

    // ===================== Guardrails =====================

    @Override
    @Transactional(readOnly = true)
    public GuardrailSettingsResponse getGuardrails() {
        return toResponse(guardrailRepository.findById(GuardrailSettings.SINGLETON_ID).orElse(null));
    }

    @Override
    @Transactional
    public GuardrailSettingsResponse updateGuardrails(GuardrailSettingsRequest request) {
        GuardrailSettings settings = guardrailRepository.findById(GuardrailSettings.SINGLETON_ID)
                .orElseGet(() -> GuardrailSettings.builder().id(GuardrailSettings.SINGLETON_ID).build());
        settings.setPromptGuardProvider(enabledProviderOrNull(request.getPromptGuardProvider(), "Prompt Guard"));
        settings.setPromptGuardModel(validModel(blankToNull(request.getPromptGuardModel()), "promptGuardModel"));
        settings.setModerationProvider(enabledProviderOrNull(request.getModerationProvider(), "la moderación"));
        settings.setModerationModel(validModel(blankToNull(request.getModerationModel()), "moderationModel"));
        settings.setUpdatedAt(LocalDateTime.now());
        guardrailRepository.saveAndFlush(settings);
        guardrailTargets.reload();
        log.info("Guardrails: {} eligió Prompt Guard {}/{} y moderación {}/{}", currentUser(),
                guardrailTargets.promptGuardProviderId(), guardrailTargets.promptGuardModel(),
                guardrailTargets.moderationProviderId(), guardrailTargets.moderationModel());
        return toResponse(settings);
    }

    private String enabledProviderOrNull(String providerId, String guardrail) {
        String id = blankToNull(LlmProviderRegistry.normalizeId(providerId));
        if (id != null && registry.find(id).isEmpty()) {
            throw new BadRequestException("El proveedor '" + id + "' no está habilitado, no se puede usar para "
                    + guardrail + ". Habilitados: " + registry.ids());
        }
        return id;
    }

    private GuardrailSettingsResponse toResponse(GuardrailSettings settings) {
        GuardrailSettingsResponse response = new GuardrailSettingsResponse();
        if (settings != null) {
            response.setPromptGuardProvider(settings.getPromptGuardProvider());
            response.setPromptGuardModel(settings.getPromptGuardModel());
            response.setModerationProvider(settings.getModerationProvider());
            response.setModerationModel(settings.getModerationModel());
        }
        response.setPromptGuardEnabled(guardrailTargets.promptGuardEnabled());
        response.setEffectivePromptGuardProvider(guardrailTargets.promptGuardProviderId());
        response.setEffectivePromptGuardModel(guardrailTargets.promptGuardModel());
        response.setPromptGuardAvailable(guardrailTargets.promptGuard() != null);
        response.setModerationEnabled(guardrailTargets.moderationEnabled());
        response.setEffectiveModerationProvider(guardrailTargets.moderationProviderId());
        response.setEffectiveModerationModel(guardrailTargets.moderationModel());
        response.setModerationAvailable(guardrailTargets.moderation() != null);
        return response;
    }

    // ===================== Auxiliares =====================

    private LlmProviderCredential require(Long id) {
        return repository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Proveedor no encontrado"));
    }

    // La fila se usa con lo del panel si está habilitada y el último refresh no la descartó.
    private boolean usesPanel(LlmProviderCredential row) {
        return row != null && Boolean.TRUE.equals(row.getEnabled()) && refresher.lastError(row.getProviderId()) == null;
    }

    private LlmProviderResponse toResponse(LlmProviderCredential row) {
        LlmProviderResponse response = new LlmProviderResponse();
        response.setId(row.getId());
        response.setProviderId(row.getProviderId());
        response.setProviderType(row.getProviderType());
        response.setApiKeyMasked(mask(row.getApiKeyEncrypted()));
        response.setBaseUrl(row.getBaseUrl());
        response.setDefaultModel(row.getDefaultModel());
        response.setAllowedModels(row.getAllowedModels() == null ? null
                : Arrays.stream(row.getAllowedModels().split(",")).map(String::trim).filter(m -> !m.isEmpty()).toList());
        response.setSupportsTemperature(row.getSupportsTemperature());
        response.setMaxTokensFloor(row.getMaxTokensFloor());
        response.setPriority(row.getPriority());
        response.setEnabled(row.getEnabled());
        response.setOverridesProperties(staticProviders.defaults(row.getProviderId()).isPresent());
        response.setInUse(usesPanel(row) && registry.find(row.getProviderId()).isPresent());
        response.setError(Boolean.TRUE.equals(row.getEnabled()) ? refresher.lastError(row.getProviderId()) : null);
        response.setUpdatedAt(row.getUpdatedAt());
        return response;
    }

    // Últimos 4 caracteres de la key; si no se puede descifrar, solo se indica que hay una.
    private String mask(String encrypted) {
        if (encrypted == null) {
            return null;
        }
        try {
            String plain = cipher.decrypt(encrypted);
            return plain.length() >= 12 ? "••••" + plain.substring(plain.length() - 4) : "••••";
        } catch (RuntimeException e) {
            return "•••• (no se puede descifrar)";
        }
    }

    private static LlmProviderCredential copyOf(LlmProviderCredential row) {
        return LlmProviderCredential.builder()
                .providerId(row.getProviderId())
                .providerType(row.getProviderType())
                .apiKeyEncrypted(row.getApiKeyEncrypted())
                .baseUrl(row.getBaseUrl())
                .defaultModel(row.getDefaultModel())
                .allowedModels(row.getAllowedModels())
                .supportsTemperature(row.getSupportsTemperature())
                .maxTokensFloor(row.getMaxTokensFloor())
                .priority(row.getPriority())
                .enabled(row.getEnabled())
                .build();
    }

    static String normalizeProviderId(String providerId) {
        String id = LlmProviderRegistry.normalizeId(providerId);
        if (id == null || !PROVIDER_ID.matcher(id).matches()) {
            throw new BadRequestException("providerId inválido: usá minúsculas, números, '-' o '_' (hasta 50), "
                    + "por ejemplo \"openai\"");
        }
        return id;
    }

    private static void validateUrl(String url) {
        try {
            URI uri = URI.create(url);
            if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("baseUrl inválida: tiene que ser una URL http(s), por ejemplo https://api.openai.com");
        }
    }

    private static String validModel(String model, String field) {
        if (model != null && model.length() > MAX_MODEL_LENGTH) {
            throw new BadRequestException(field + " no puede superar " + MAX_MODEL_LENGTH + " caracteres");
        }
        return model;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String truncate(String text, int max) {
        return text.length() > max ? text.substring(0, max) + "…" : text;
    }

    private static String currentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth == null ? "?" : auth.getName();
    }
}
