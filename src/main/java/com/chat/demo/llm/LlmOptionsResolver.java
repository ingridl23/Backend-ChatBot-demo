package com.chat.demo.llm;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.stereotype.Component;

import com.chat.demo.dto.AISettingsRequest;
import com.chat.demo.exception.BadRequestException;

/**
 * Decide con qué proveedor y opciones (modelo, temperature, maxTokens) se responde una
 * pregunta, a partir de la configuración de IA de la organización/área (AISettings).
 *
 * - AISettings.provider elige el proveedor preferido; vacío = el primero de app.llm.chain.
 * - AISettings.modelName solo se aplica si el proveedor que responde es el elegido y el
 *   modelo está permitido para él; si no, rige el default de ese proveedor. Así una fila
 *   con un modelo dado de baja (o de otro proveedor) no rompe el chat.
 * - temperature y maxTokens se aplican si están en rango.
 */
@Component
public class LlmOptionsResolver {

    private static final Logger log = LoggerFactory.getLogger(LlmOptionsResolver.class);

    static final double MIN_TEMPERATURE = 0.0;
    static final double MAX_TEMPERATURE = 2.0;
    static final int MIN_MAX_TOKENS = 1;

    private final LlmProviderRegistry registry;
    private final LlmProperties properties;

    public LlmOptionsResolver(LlmProviderRegistry registry, LlmProperties properties) {
        this.registry = registry;
        this.properties = properties;
    }

    /** Proveedores a intentar, en orden, para esta configuración. */
    public List<LlmProvider> chainFor(AISettingsRequest settings) {
        return registry.chainFor(settings != null ? settings.getProvider() : null);
    }

    /** Validación al guardar/actualizar AISettings: valores inválidos -> 400. */
    public void validate(AISettingsRequest settings) {
        String providerId = LlmProviderRegistry.normalizeId(settings.getProvider());
        if (providerId == null || providerId.isEmpty()) {
            providerId = registry.primary().id();
        } else if (!properties.getProviders().containsKey(providerId) && registry.find(providerId).isEmpty()) {
            // Se aceptan los de properties (aunque estén apagados) y los activos del panel.
            Set<String> available = new LinkedHashSet<>(properties.getProviders().keySet());
            available.addAll(registry.ids());
            throw new BadRequestException("Unknown provider: " + settings.getProvider()
                    + ". Available: " + available);
        }

        String model = settings.getModelName();
        if (model != null && !model.isBlank()) {
            Set<String> allowed = configuredModels(providerId);
            if (!allowed.contains(model.trim())) {
                throw new BadRequestException("Model not allowed for provider " + providerId + ": " + model
                        + ". Allowed: " + allowed);
            }
        }
        Double temperature = settings.getTemperature();
        if (temperature != null && (temperature < MIN_TEMPERATURE || temperature > MAX_TEMPERATURE)) {
            throw new BadRequestException("temperature must be between " + MIN_TEMPERATURE + " and " + MAX_TEMPERATURE);
        }
        Integer maxTokens = settings.getMaxTokens();
        int limit = properties.getMaxTokensLimit();
        if (maxTokens != null && (maxTokens < MIN_MAX_TOKENS || maxTokens > limit)) {
            throw new BadRequestException("maxTokens must be between " + MIN_MAX_TOKENS + " and " + limit);
        }
    }

    /**
     * Opciones para una request contra {@code provider}. Valores nulos o inválidos (p. ej.
     * filas guardadas antes de existir la validación) se omiten y rige el default.
     */
    public ChatOptions resolve(LlmProvider provider, AISettingsRequest settings) {
        ChatOptions.Builder builder = ChatOptions.builder().model(provider.defaultModel());
        if (settings == null) {
            return builder.build();
        }

        String model = settings.getModelName() != null ? settings.getModelName().trim() : "";
        if (!model.isEmpty() && isPreferredProvider(provider, settings)) {
            if (provider.allowsModel(model)) {
                builder.model(model);
            } else {
                log.warn("AISettings model '{}' is not allowed for provider '{}', using default '{}'",
                        model, provider.id(), provider.defaultModel());
            }
        }

        Double temperature = settings.getTemperature();
        if (temperature != null && !provider.supportsTemperature()) {
            log.debug("Provider '{}' does not accept temperature; ignoring AISettings value {}", provider.id(), temperature);
        } else if (temperature != null && temperature >= MIN_TEMPERATURE && temperature <= MAX_TEMPERATURE) {
            builder.temperature(temperature);
        } else if (temperature != null) {
            log.warn("AISettings temperature {} out of range, using default", temperature);
        }

        Integer maxTokens = settings.getMaxTokens();
        if (maxTokens != null && maxTokens >= MIN_MAX_TOKENS && maxTokens <= properties.getMaxTokensLimit()) {
            // Piso por proveedor: en Claude el thinking consume max_tokens.
            builder.maxTokens(Math.max(maxTokens, provider.maxTokensFloor()));
        } else if (maxTokens != null) {
            log.warn("AISettings maxTokens {} out of range, using default", maxTokens);
        }

        return builder.build();
    }

    // El modelo de AISettings pertenece a su proveedor (o al principal si no indica uno).
    private boolean isPreferredProvider(LlmProvider provider, AISettingsRequest settings) {
        String preferred = LlmProviderRegistry.normalizeId(settings.getProvider());
        if (preferred == null || preferred.isEmpty() || registry.find(preferred).isEmpty()) {
            preferred = registry.primary().id();
        }
        return provider.id().equals(preferred);
    }

    // Modelos de un proveedor: los activos (panel o properties) o, si está apagado, los de properties.
    private Set<String> configuredModels(String providerId) {
        LlmProvider active = registry.find(providerId).orElse(null);
        if (active != null) {
            return new LinkedHashSet<>(active.allowedModels());
        }
        LlmProperties.Provider config = properties.getProviders().get(providerId);
        Set<String> models = new LinkedHashSet<>();
        if (config.getDefaultModel() != null) {
            models.add(config.getDefaultModel().trim());
        }
        config.getAllowedModels().stream().map(String::trim).filter(m -> !m.isEmpty()).forEach(models::add);
        return models;
    }
}
