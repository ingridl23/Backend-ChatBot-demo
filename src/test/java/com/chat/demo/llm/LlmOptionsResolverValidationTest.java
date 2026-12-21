package com.chat.demo.llm;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import com.chat.demo.dto.AISettingsRequest;
import com.chat.demo.exception.BadRequestException;

/** AISettings.provider acepta los proveedores cargados desde el panel. */
class LlmOptionsResolverValidationTest {

    private final LlmProviderRegistry registry = new LlmProviderRegistry(List.of(
            new LlmProvider("groq", mock(ChatClient.class), "openai/gpt-oss-120b", Set.of("openai/gpt-oss-120b"), true, 1),
            new LlmProvider("openai", mock(ChatClient.class), "gpt-5-mini", Set.of("gpt-5-mini", "gpt-5"), true, 1)));

    private final LlmOptionsResolver resolver = new LlmOptionsResolver(registry, properties());

    private static LlmProperties properties() {
        LlmProperties properties = new LlmProperties();
        LlmProperties.Provider groq = new LlmProperties.Provider();
        groq.setDefaultModel("openai/gpt-oss-120b");
        LlmProperties.Provider claude = new LlmProperties.Provider();
        claude.setEnabled(false);
        claude.setDefaultModel("claude-opus-5-5");
        properties.getProviders().put("groq", groq);
        properties.getProviders().put("claude", claude);
        return properties;
    }

    private static AISettingsRequest settings(String provider, String model) {
        AISettingsRequest settings = new AISettingsRequest();
        settings.setProvider(provider);
        settings.setModelName(model);
        return settings;
    }

    @Test
    void acceptsAPanelProviderAndItsModels() {
        assertThatCode(() -> resolver.validate(settings("OpenAI", "gpt-5"))).doesNotThrowAnyException();
        assertThatThrownBy(() -> resolver.validate(settings("openai", "gpt-4o")))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("gpt-5-mini");
    }

    @Test
    void stillAcceptsADisabledPropertiesProviderAndRejectsUnknownOnes() {
        assertThatCode(() -> resolver.validate(settings("claude", "claude-opus-5-5"))).doesNotThrowAnyException();
        assertThatThrownBy(() -> resolver.validate(settings("mistral", null)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("openai");
    }
}
