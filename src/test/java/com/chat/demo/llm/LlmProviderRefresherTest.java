package com.chat.demo.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.context.ApplicationEventPublisher;

import com.chat.demo.model.LlmProviderCredential;
import com.chat.demo.model.LlmProviderType;
import com.chat.demo.repository.LlmProviderCredentialRepository;

class LlmProviderRefresherTest {

    private final ChatClient groqClient = mock(ChatClient.class);
    private final ChatClient claudeClient = mock(ChatClient.class);
    private LlmProviderCredentialRepository repository;
    private DynamicChatClientFactory factory;
    private CredentialCipher cipher;
    private LlmProviderRegistry registry;
    private LlmCircuitBreaker breaker;
    private ApplicationEventPublisher events;
    private LlmProviderRefresher refresher;

    @BeforeEach
    void setUp() {
        LlmProperties.Provider groq = new LlmProperties.Provider();
        groq.setApiKey("groq-env-key");
        groq.setBaseUrl("https://api.groq.com/openai");
        groq.setDefaultModel("openai/gpt-oss-120b");

        LlmProperties.Provider claude = new LlmProperties.Provider();
        claude.setApiKey("claude-env-key");
        claude.setDefaultModel("claude-opus-5-5");
        claude.setSupportsTemperature(false);
        claude.setMaxTokensFloor(4096);

        LlmProvider claudeProvider = new LlmProvider("claude", claudeClient, "claude-opus-5-5",
                Set.of("claude-opus-5-5"), false, 4096);
        LlmProvider groqProvider = new LlmProvider("groq", groqClient, "openai/gpt-oss-120b",
                Set.of("openai/gpt-oss-120b"), true, 1);
        // app.llm.chain=claude,groq
        StaticLlmProviders statics = new StaticLlmProviders(List.of(claudeProvider, groqProvider), Map.of(
                "claude", new StaticLlmProviders.Defaults(LlmProviderType.ANTHROPIC, claude, 0),
                "groq", new StaticLlmProviders.Defaults(LlmProviderType.OPENAI_COMPATIBLE, groq, 1)));

        repository = mock(LlmProviderCredentialRepository.class);
        factory = mock(DynamicChatClientFactory.class);
        when(factory.create(anyString(), any(), any())).thenAnswer(inv -> mock(ChatModel.class));
        cipher = new CredentialCipher(CredentialCipherTest.randomKey());
        registry = new LlmProviderRegistry(statics.enabled());
        breaker = new LlmCircuitBreaker(3, Duration.ofSeconds(60), Duration.ofMinutes(30), Clock.systemUTC());
        events = mock(ApplicationEventPublisher.class);
        refresher = new LlmProviderRefresher(statics, repository, cipher, factory, registry, breaker, events);
    }

    private List<String> chain() {
        return registry.providers().stream().map(LlmProvider::id).toList();
    }

    private void rows(LlmProviderCredential... rows) {
        when(repository.findAll()).thenReturn(List.of(rows));
    }

    @Test
    void withoutRowsTheProvidersOfPropertiesStayAsTheyAre() {
        rows();

        refresher.refresh();

        assertThat(chain()).containsExactly("claude", "groq");
        assertThat(registry.find("groq").orElseThrow().chatClient()).isSameAs(groqClient);
        verify(factory, never()).create(anyString(), any(), any());
        verify(events).publishEvent(any(LlmProvidersRefreshedEvent.class));
    }

    @Test
    void aDisabledRowTurnsOffAProviderOfProperties() {
        rows(LlmProviderCredential.builder().providerId("claude").enabled(false).build());

        refresher.refresh();

        assertThat(chain()).containsExactly("groq");
    }

    @Test
    void aNewKeyReplacesTheOneOfPropertiesAndInheritsTheRest() {
        rows(LlmProviderCredential.builder().providerId("groq")
                .apiKeyEncrypted(cipher.encrypt("groq-panel-key")).build());

        refresher.refresh();

        ArgumentCaptor<LlmProperties.Provider> config = ArgumentCaptor.forClass(LlmProperties.Provider.class);
        verify(factory).create(eq("groq"), eq(LlmProviderType.OPENAI_COMPATIBLE), config.capture());
        assertThat(config.getValue().getApiKey()).isEqualTo("groq-panel-key");
        assertThat(config.getValue().getDefaultModel()).isEqualTo("openai/gpt-oss-120b");
        assertThat(config.getValue().getBaseUrl()).isEqualTo("https://api.groq.com/openai");
        assertThat(registry.find("groq").orElseThrow().chatClient()).isNotSameAs(groqClient);
        assertThat(chain()).containsExactly("claude", "groq");
    }

    @Test
    void changingCredentialsResetsTheCircuitBreakerOfThatProviderOnly() {
        rows();
        refresher.refresh();
        breaker.recordFailure("groq", LlmErrorClassifier.Kind.BLOCKED);
        breaker.recordFailure("claude", LlmErrorClassifier.Kind.BLOCKED);

        rows(LlmProviderCredential.builder().providerId("groq")
                .apiKeyEncrypted(cipher.encrypt("groq-panel-key")).build());
        refresher.refresh();

        assertThat(breaker.isAvailable("groq")).isTrue();
        assertThat(breaker.isAvailable("claude")).isFalse();
    }

    @Test
    void aNewProviderFromThePanelGoesWhereItsPrioritySays() {
        rows(LlmProviderCredential.builder().providerId("OpenAI").providerType(LlmProviderType.OPENAI_COMPATIBLE)
                .apiKeyEncrypted(cipher.encrypt("sk-openai")).defaultModel("gpt-5-mini")
                .allowedModels("gpt-5, ,gpt-5-nano").priority(5).build());

        refresher.refresh();

        assertThat(chain()).containsExactly("openai", "claude", "groq");
        LlmProvider openai = registry.primary();
        assertThat(openai.defaultModel()).isEqualTo("gpt-5-mini");
        assertThat(openai.allowedModels()).containsExactlyInAnyOrder("gpt-5-mini", "gpt-5", "gpt-5-nano");
        assertThat(openai.supportsTemperature()).isTrue();
    }

    @Test
    void aNewProviderWithoutPriorityGoesLast() {
        rows(LlmProviderCredential.builder().providerId("openai").providerType(LlmProviderType.OPENAI_COMPATIBLE)
                .apiKeyEncrypted(cipher.encrypt("sk-openai")).defaultModel("gpt-5-mini").build());

        refresher.refresh();

        assertThat(chain()).containsExactly("claude", "groq", "openai");
    }

    @Test
    void aNewAnthropicProviderTakesClaudeSettingsButNotItsKey() {
        rows(LlmProviderCredential.builder().providerId("claude-backup").providerType(LlmProviderType.ANTHROPIC)
                .apiKeyEncrypted(cipher.encrypt("sk-ant-2")).defaultModel("claude-haiku-5-5").build());

        refresher.refresh();

        ArgumentCaptor<LlmProperties.Provider> config = ArgumentCaptor.forClass(LlmProperties.Provider.class);
        verify(factory).create(eq("claude-backup"), eq(LlmProviderType.ANTHROPIC), config.capture());
        assertThat(config.getValue().getApiKey()).isEqualTo("sk-ant-2");
        LlmProvider backup = registry.find("claude-backup").orElseThrow();
        assertThat(backup.supportsTemperature()).isFalse();
        assertThat(backup.maxTokensFloor()).isEqualTo(4096);
    }

    @Test
    void onlyChangingThePriorityReusesTheClientOfProperties() {
        rows(LlmProviderCredential.builder().providerId("groq").priority(1).build());

        refresher.refresh();

        assertThat(chain()).containsExactly("groq", "claude");
        assertThat(registry.primary().chatClient()).isSameAs(groqClient);
        verify(factory, never()).create(anyString(), any(), any());
    }

    @Test
    void anUnusableRowFallsBackToPropertiesOrIsSkipped() {
        String otherMasterKeyValue = new CredentialCipher(CredentialCipherTest.randomKey()).encrypt("sk");
        rows(LlmProviderCredential.builder().providerId("groq").apiKeyEncrypted(otherMasterKeyValue).build(),
                LlmProviderCredential.builder().providerId("openai").providerType(LlmProviderType.OPENAI_COMPATIBLE)
                        .defaultModel("gpt-5-mini").build());
        when(factory.create(eq("openai"), any(), any())).thenThrow(new IllegalArgumentException("Falta la API key"));

        refresher.refresh();

        assertThat(chain()).containsExactly("claude", "groq");
        assertThat(registry.find("groq").orElseThrow().chatClient()).isSameAs(groqClient);
    }

    @Test
    void clientsAreNotRebuiltWhenNothingChanged() {
        rows(LlmProviderCredential.builder().providerId("openai").providerType(LlmProviderType.OPENAI_COMPATIBLE)
                .apiKeyEncrypted(cipher.encrypt("sk-openai")).defaultModel("gpt-5-mini").build());

        refresher.refresh();
        ChatClient first = registry.find("openai").orElseThrow().chatClient();
        refresher.refresh();

        assertThat(registry.find("openai").orElseThrow().chatClient()).isSameAs(first);
        verify(factory, times(1)).create(anyString(), any(), any());
    }

    @Test
    void turningEverythingOffIsRejectedAndKeepsThePreviousProviders() {
        rows(LlmProviderCredential.builder().providerId("claude").enabled(false).build(),
                LlmProviderCredential.builder().providerId("groq").enabled(false).build());

        assertThatThrownBy(() -> refresher.refresh()).isInstanceOf(IllegalStateException.class);

        assertThat(chain()).containsExactly("claude", "groq");
        verify(events).publishEvent(any(LlmProvidersRefreshedEvent.class));
    }
}
