package com.chat.demo.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;

import com.chat.demo.model.LlmProviderType;

/** Arma los modelos sin llamar a ninguna API. */
class DynamicChatClientFactoryTest {

    private final DynamicChatClientFactory factory = new DynamicChatClientFactory(RestClient::builder, WebClient::builder);

    private static LlmProperties.Provider config(String apiKey, String model, String baseUrl) {
        LlmProperties.Provider config = new LlmProperties.Provider();
        config.setApiKey(apiKey);
        config.setDefaultModel(model);
        config.setBaseUrl(baseUrl);
        return config;
    }

    @Test
    void buildsOpenAiCompatibleAndAnthropicModels() {
        assertThat(factory.create("openai", LlmProviderType.OPENAI_COMPATIBLE, config("sk-1", "gpt-x", null)))
                .isInstanceOf(OpenAiChatModel.class);
        assertThat(factory.create("otro", LlmProviderType.OPENAI_COMPATIBLE,
                config("k", "m", "https://openrouter.ai/api"))).isInstanceOf(OpenAiChatModel.class);
        assertThat(factory.create("claude2", LlmProviderType.ANTHROPIC, config("sk-ant", "claude-haiku-5-5", null)))
                .isInstanceOf(AnthropicSdkChatModel.class);
    }

    @Test
    void knownProvidersHaveADefaultBaseUrl() {
        assertThat(DynamicChatClientFactory.baseUrlFor("groq", config("k", "m", null)))
                .isEqualTo("https://api.groq.com/openai");
        assertThat(DynamicChatClientFactory.baseUrlFor("OpenAI", config("k", "m", null)))
                .isEqualTo("https://api.openai.com");
        assertThat(DynamicChatClientFactory.baseUrlFor("groq", config("k", "m", " https://proxy.local ")))
                .isEqualTo("https://proxy.local");
    }

    @Test
    void rejectsMissingData() {
        assertThatThrownBy(() -> factory.create("openai", LlmProviderType.OPENAI_COMPATIBLE, config(" ", "m", null)))
                .hasMessageContaining("API key");
        assertThatThrownBy(() -> factory.create("openai", LlmProviderType.OPENAI_COMPATIBLE, config("k", null, null)))
                .hasMessageContaining("modelo");
        assertThatThrownBy(() -> factory.create("nuevo", LlmProviderType.OPENAI_COMPATIBLE, config("k", "m", null)))
                .hasMessageContaining("URL base");
        assertThatThrownBy(() -> factory.create("x", null, config("k", "m", null)))
                .hasMessageContaining("tipo");
    }
}
