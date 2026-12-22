package com.chat.demo.llm;

import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;

import com.chat.demo.model.LlmProviderType;

/**
 * Arma el ChatModel de un proveedor a partir de su tipo, API key, URL base y modelo, sin
 * depender de las propiedades de Spring AI: así se pueden crear proveedores en caliente
 * con lo que se carga desde el panel.
 * <p>
 * Para sumar un tipo: agregarlo a {@link LlmProviderType} y su caso en {@link #create}.
 */
@Component
public class DynamicChatClientFactory {

    /** URL base por defecto de los proveedores conocidos (si el panel no indica una). */
    static final Map<String, String> DEFAULT_BASE_URLS = Map.of(
            "groq", "https://api.groq.com/openai",
            "openai", "https://api.openai.com");

    private final Supplier<RestClient.Builder> restClientBuilder;
    private final Supplier<WebClient.Builder> webClientBuilder;

    // Los builders de Spring Boot traen los timeouts de spring.http.client.* y
    // spring.http.reactiveclient.*, como el cliente de Groq autoconfigurado.
    @Autowired
    public DynamicChatClientFactory(ObjectProvider<RestClient.Builder> restClientBuilders,
                                    ObjectProvider<WebClient.Builder> webClientBuilders) {
        this(() -> restClientBuilders.getIfAvailable(RestClient::builder),
                () -> webClientBuilders.getIfAvailable(WebClient::builder));
    }

    DynamicChatClientFactory(Supplier<RestClient.Builder> restClientBuilder,
                             Supplier<WebClient.Builder> webClientBuilder) {
        this.restClientBuilder = restClientBuilder;
        this.webClientBuilder = webClientBuilder;
    }

    /**
     * @throws IllegalArgumentException si falta la API key, el modelo o la URL base.
     */
    public ChatModel create(String providerId, LlmProviderType type, LlmProperties.Provider config) {
        if (type == null) {
            throw new IllegalArgumentException("Falta el tipo del proveedor '" + providerId + "'");
        }
        if (isBlank(config.getApiKey())) {
            throw new IllegalArgumentException("Falta la API key del proveedor '" + providerId + "'");
        }
        if (isBlank(config.getDefaultModel())) {
            throw new IllegalArgumentException("Falta el modelo por defecto del proveedor '" + providerId + "'");
        }
        return switch (type) {
            case OPENAI_COMPATIBLE -> openAiCompatible(providerId, config);
            case ANTHROPIC -> LlmConfig.anthropicChatModel(config);
        };
    }

    /** true si el proveedor tiene una URL base por defecto (openai, groq). */
    public static boolean hasDefaultBaseUrl(String providerId) {
        return providerId != null && DEFAULT_BASE_URLS.containsKey(providerId.toLowerCase(Locale.ROOT));
    }

    static String baseUrlFor(String providerId, LlmProperties.Provider config) {
        if (!isBlank(config.getBaseUrl())) {
            return config.getBaseUrl().trim();
        }
        return DEFAULT_BASE_URLS.get(providerId == null ? null : providerId.toLowerCase(Locale.ROOT));
    }

    private ChatModel openAiCompatible(String providerId, LlmProperties.Provider config) {
        String baseUrl = baseUrlFor(providerId, config);
        if (baseUrl == null) {
            throw new IllegalArgumentException("Falta la URL base del proveedor '" + providerId
                    + "' (por ejemplo https://api.openai.com)");
        }
        OpenAiApi api = OpenAiApi.builder()
                .baseUrl(baseUrl)
                .apiKey(config.getApiKey())
                .restClientBuilder(restClientBuilder.get())
                .webClientBuilder(webClientBuilder.get())
                .build();
        return OpenAiChatModel.builder()
                .openAiApi(api)
                // streamUsage: en streaming el uso de tokens llega en el último fragmento (query_logs).
                .defaultOptions(OpenAiChatOptions.builder().model(config.getDefaultModel().trim())
                        .streamUsage(true).build())
                .retryTemplate(retryTemplate(config.getMaxRetries()))
                .build();
    }

    // Pocos reintentos, como el resto: si el proveedor falla conviene pasar rápido al siguiente.
    private static RetryTemplate retryTemplate(int maxRetries) {
        return RetryTemplate.builder()
                .maxAttempts(1 + Math.max(0, maxRetries))
                .exponentialBackoff(1000, 2, 4000)
                .retryOn(TransientAiException.class)
                .build();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
