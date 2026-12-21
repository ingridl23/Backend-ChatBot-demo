package com.chat.demo.llm;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.chat.demo.model.LlmProviderType;

/**
 * Arma el {@link LlmProviderRegistry} a partir de app.llm.* y de los ChatModel que
 * autoconfiguran los starters de Spring AI presentes en el pom.
 *
 * Para sumar un proveedor: agregar su starter al pom, registrarlo en
 * {@link #chatModelSuppliers} con su id y configurar app.llm.providers.&lt;id&gt;.*.
 * Sin tocar código, desde el panel: ver {@link LlmProviderRefresher}.
 */
@Configuration
@EnableConfigurationProperties(LlmProperties.class)
public class LlmConfig {

    private static final Logger log = LoggerFactory.getLogger(LlmConfig.class);

    // Cada supplier se invoca solo si el proveedor está en la cadena y habilitado: así Claude
    // no se instancia (ni exige API key) mientras esté apagado.
    private Map<String, Supplier<ChatModel>> chatModelSuppliers(LlmProperties properties,
                                                                ObjectProvider<OpenAiChatModel> openAiCompatible) {
        return Map.of(
                // Groq expone una API compatible con OpenAI: se usa el starter de OpenAI
                // apuntado a https://api.groq.com/openai (spring.ai.openai.base-url).
                "groq", openAiCompatible::getIfAvailable,
                // Claude: SDK oficial de Anthropic adaptado a ChatModel.
                "claude", () -> anthropicChatModel(properties.getProviders().get("claude"))
        );
    }

    static ChatModel anthropicChatModel(LlmProperties.Provider config) {
        if (config.getApiKey() == null || config.getApiKey().isBlank()) {
            throw new IllegalStateException("LLM provider 'claude' is enabled but app.llm.providers.claude.api-key "
                    + "is empty (set ANTHROPIC_API_KEY or CLAUDE_ENABLED=false)");
        }
        AnthropicOkHttpClient.Builder client = AnthropicOkHttpClient.builder()
                .apiKey(config.getApiKey())
                .timeout(config.getTimeout())
                .maxRetries(Math.max(0, config.getMaxRetries()));
        if (config.getBaseUrl() != null && !config.getBaseUrl().isBlank()) {
            client.baseUrl(config.getBaseUrl());
        }
        return new AnthropicSdkChatModel(client.build(), config.getDefaultModel(), config.getDefaultMaxTokens(),
                config.getEffort());
    }

    @Bean
    public LlmCircuitBreaker llmCircuitBreaker(LlmProperties properties) {
        LlmProperties.CircuitBreaker cb = properties.getCircuitBreaker();
        return new LlmCircuitBreaker(cb.getFailureThreshold(), cb.getOpenDuration(), cb.getBlockedOpenDuration(),
                Clock.systemUTC());
    }

    @Bean
    public LlmExecutor llmExecutor(LlmCircuitBreaker circuitBreaker) {
        return new LlmExecutor(circuitBreaker);
    }

    /** Tipo de los proveedores que se pueden definir en application.properties. */
    static final Map<String, LlmProviderType> STATIC_PROVIDER_TYPES = Map.of(
            "groq", LlmProviderType.OPENAI_COMPATIBLE,
            "claude", LlmProviderType.ANTHROPIC);

    @Bean
    public LlmProviderRegistry llmProviderRegistry(StaticLlmProviders staticProviders) {
        return new LlmProviderRegistry(staticProviders.enabled());
    }

    @Bean
    public StaticLlmProviders staticLlmProviders(LlmProperties properties,
                                                 ObjectProvider<OpenAiChatModel> openAiCompatible,
                                                 Environment environment) {
        List<String> chainIds = properties.getChain().stream().map(LlmProviderRegistry::normalizeId).toList();

        // Configuración de properties de cada proveedor (habilitado o no): lo que el panel
        // no indica se hereda de acá.
        Map<String, StaticLlmProviders.Defaults> defaults = new LinkedHashMap<>();
        properties.getProviders().forEach((rawId, providerConfig) -> {
            String id = LlmProviderRegistry.normalizeId(rawId);
            LlmProviderType type = STATIC_PROVIDER_TYPES.get(id);
            if (type == null) {
                return;
            }
            LlmProperties.Provider config = providerConfig.copy();
            if ("groq".equals(id)) {
                // La conexión de Groq está en spring.ai.openai.* (starter de OpenAI).
                config.setApiKey(environment.getProperty("spring.ai.openai.api-key"));
                config.setBaseUrl(environment.getProperty("spring.ai.openai.base-url"));
            }
            int index = chainIds.indexOf(id);
            defaults.put(id, new StaticLlmProviders.Defaults(type, config, index >= 0 ? index : null));
        });

        return new StaticLlmProviders(enabledProviders(properties, openAiCompatible), defaults);
    }

    private List<LlmProvider> enabledProviders(LlmProperties properties,
                                               ObjectProvider<OpenAiChatModel> openAiCompatible) {
        Map<String, Supplier<ChatModel>> suppliers = chatModelSuppliers(properties, openAiCompatible);
        List<LlmProvider> providers = new ArrayList<>();

        for (String rawId : properties.getChain()) {
            String id = LlmProviderRegistry.normalizeId(rawId);
            LlmProperties.Provider config = properties.getProviders().get(id);
            if (config == null) {
                throw new IllegalStateException("app.llm.chain references '" + id
                        + "' but app.llm.providers." + id + ".* is not configured");
            }
            if (!config.isEnabled()) {
                log.info("LLM provider '{}' is disabled (app.llm.providers.{}.enabled=false)", id, id);
                continue;
            }
            Supplier<ChatModel> supplier = suppliers.get(id);
            if (supplier == null) {
                throw new IllegalStateException("Unknown LLM provider '" + id + "'. Known: " + suppliers.keySet());
            }
            ChatModel chatModel = supplier.get();
            if (chatModel == null) {
                throw new IllegalStateException("LLM provider '" + id + "' is enabled but its ChatModel bean "
                        + "is not available (missing starter or connection properties)");
            }
            if (config.getDefaultModel() == null || config.getDefaultModel().isBlank()) {
                throw new IllegalStateException("app.llm.providers." + id + ".default-model is required");
            }

            Set<String> allowed = new LinkedHashSet<>();
            allowed.add(config.getDefaultModel().trim());
            config.getAllowedModels().stream()
                    .map(String::trim)
                    .filter(m -> !m.isEmpty())
                    .forEach(allowed::add);

            providers.add(new LlmProvider(id, ChatClient.create(chatModel), config.getDefaultModel().trim(),
                    Set.copyOf(allowed), config.isSupportsTemperature(), Math.max(1, config.getMaxTokensFloor())));
            log.info("LLM provider '{}' enabled: default model '{}', allowed {}", id, config.getDefaultModel(), allowed);
        }

        return providers;
    }
}
