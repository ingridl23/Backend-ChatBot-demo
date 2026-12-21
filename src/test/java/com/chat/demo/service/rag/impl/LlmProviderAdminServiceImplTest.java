package com.chat.demo.service.rag.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.prompt.ChatOptions;

import com.chat.demo.dto.GuardrailSettingsRequest;
import com.chat.demo.dto.GuardrailSettingsResponse;
import com.chat.demo.dto.LlmProviderRequest;
import com.chat.demo.dto.LlmProviderResponse;
import com.chat.demo.dto.LlmProviderTestResponse;
import com.chat.demo.exception.BadRequestException;
import com.chat.demo.exception.ConflictException;
import com.chat.demo.guardrail.GuardrailProperties;
import com.chat.demo.guardrail.GuardrailTargets;
import com.chat.demo.guardrail.ModerationProperties;
import com.chat.demo.llm.CredentialCipher;
import com.chat.demo.llm.LlmProperties;
import com.chat.demo.llm.LlmProvider;
import com.chat.demo.llm.LlmProviderRefresher;
import com.chat.demo.llm.LlmProviderRegistry;
import com.chat.demo.llm.StaticLlmProviders;
import com.chat.demo.model.GuardrailSettings;
import com.chat.demo.model.LlmProviderCredential;
import com.chat.demo.model.LlmProviderType;
import com.chat.demo.repository.GuardrailSettingsRepository;
import com.chat.demo.repository.LlmProviderCredentialRepository;

class LlmProviderAdminServiceImplTest {

    private static final String MASTER_KEY = java.util.Base64.getEncoder().encodeToString(new byte[32]);

    private LlmProviderCredentialRepository repository;
    private GuardrailSettingsRepository guardrailRepository;
    private LlmProviderRefresher refresher;
    private LlmProviderRegistry registry;
    private CredentialCipher cipher;
    private LlmProviderAdminServiceImpl service;

    @BeforeEach
    void setUp() {
        repository = mock(LlmProviderCredentialRepository.class);
        guardrailRepository = mock(GuardrailSettingsRepository.class);
        refresher = mock(LlmProviderRefresher.class);
        when(repository.findByProviderId(anyString())).thenReturn(Optional.empty());
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(guardrailRepository.findById(GuardrailSettings.SINGLETON_ID)).thenReturn(Optional.empty());
        registry = new LlmProviderRegistry(List.of(
                new LlmProvider("groq", mock(ChatClient.class), "openai/gpt-oss-120b", Set.of("openai/gpt-oss-120b"), true, 1)));
        cipher = new CredentialCipher(MASTER_KEY);
        service = service(cipher);
    }

    private LlmProviderAdminServiceImpl service(CredentialCipher cipher) {
        LlmProperties.Provider groq = new LlmProperties.Provider();
        groq.setDefaultModel("openai/gpt-oss-120b");
        StaticLlmProviders statics = new StaticLlmProviders(registry.providers(),
                Map.of("groq", new StaticLlmProviders.Defaults(LlmProviderType.OPENAI_COMPATIBLE, groq, 0)));
        GuardrailTargets targets = new GuardrailTargets(registry,
                new GuardrailProperties(2000, 4000, 0, GuardrailProperties.PromptGuard.disabled()),
                ModerationProperties.disabled(), guardrailRepository);
        return new LlmProviderAdminServiceImpl(repository, guardrailRepository, cipher, refresher, registry, statics,
                targets);
    }

    private static LlmProviderRequest openAi() {
        LlmProviderRequest request = new LlmProviderRequest();
        request.setProviderId(" OpenAI ");
        request.setProviderType(LlmProviderType.OPENAI_COMPATIBLE);
        request.setApiKey("sk-proj-abcdefgh1234");
        request.setDefaultModel("gpt-5-mini");
        request.setAllowedModels(List.of("gpt-5", " ", "gpt-5"));
        return request;
    }

    @Test
    void createsAProviderWithTheKeyEncryptedAndAppliesItRightAway() {
        LlmProviderResponse response = service.create(openAi());

        ArgumentCaptor<LlmProviderCredential> saved = ArgumentCaptor.forClass(LlmProviderCredential.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getProviderId()).isEqualTo("openai");
        assertThat(saved.getValue().getApiKeyEncrypted()).startsWith("v1:").doesNotContain("sk-proj");
        assertThat(cipher.decrypt(saved.getValue().getApiKeyEncrypted())).isEqualTo("sk-proj-abcdefgh1234");
        assertThat(saved.getValue().getAllowedModels()).isEqualTo("gpt-5");
        verify(refresher).refresh();
        assertThat(response.getApiKeyMasked()).isEqualTo("••••1234");
        assertThat(response.isOverridesProperties()).isFalse();
    }

    @Test
    void aNewProviderNeedsKeyModelAndBaseUrl() {
        LlmProviderRequest noKey = openAi();
        noKey.setApiKey(null);
        assertThatThrownBy(() -> service.create(noKey)).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("API key");

        LlmProviderRequest noModel = openAi();
        noModel.setDefaultModel(" ");
        assertThatThrownBy(() -> service.create(noModel)).hasMessageContaining("modelo");

        LlmProviderRequest unknownWithoutUrl = openAi();
        unknownWithoutUrl.setProviderId("openrouter");
        assertThatThrownBy(() -> service.create(unknownWithoutUrl)).hasMessageContaining("URL base");

        LlmProviderRequest noType = openAi();
        noType.setProviderType(null);
        assertThatThrownBy(() -> service.create(noType)).hasMessageContaining("tipo");
        verify(refresher, never()).refresh();
    }

    @Test
    void overridingAPropertiesProviderOnlyNeedsWhatChanges() {
        LlmProviderRequest request = new LlmProviderRequest();
        request.setProviderId("groq");
        request.setApiKey("gsk_nueva_key_1234");

        LlmProviderResponse response = service.create(request);

        assertThat(response.isOverridesProperties()).isTrue();
        assertThat(response.getDefaultModel()).isNull();
        verify(refresher).refresh();
    }

    @Test
    void rejectsInvalidInput() {
        LlmProviderRequest badId = openAi();
        badId.setProviderId("Open AI!");
        assertThatThrownBy(() -> service.create(badId)).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("providerId");

        LlmProviderRequest badUrl = openAi();
        badUrl.setBaseUrl("ftp://algo");
        assertThatThrownBy(() -> service.create(badUrl)).hasMessageContaining("baseUrl");

        LlmProviderRequest badPriority = openAi();
        badPriority.setPriority(-1);
        assertThatThrownBy(() -> service.create(badPriority)).hasMessageContaining("priority");
    }

    @Test
    void duplicatesAndRenamesAreRejected() {
        LlmProviderCredential existing = LlmProviderCredential.builder().id(7L).providerId("openai").enabled(true).build();
        when(repository.findByProviderId("openai")).thenReturn(Optional.of(existing));
        when(repository.findById(7L)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.create(openAi())).isInstanceOf(ConflictException.class);

        LlmProviderRequest rename = new LlmProviderRequest();
        rename.setProviderId("otro");
        assertThatThrownBy(() -> service.update(7L, rename)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void withoutMasterKeyTheKeyCannotBeSaved() {
        LlmProviderAdminServiceImpl noKeyService = service(new CredentialCipher(""));

        assertThatThrownBy(() -> noKeyService.create(openAi())).isInstanceOf(ConflictException.class)
                .hasMessageContaining("LLM_CREDENTIALS_KEY");
    }

    @Test
    void aChangeThatLeavesNoProviderIsRejected() {
        doThrow(new IllegalStateException("No LLM provider enabled")).when(refresher).refresh();
        LlmProviderRequest turnOffGroq = new LlmProviderRequest();
        turnOffGroq.setProviderId("groq");
        turnOffGroq.setEnabled(false);

        assertThatThrownBy(() -> service.create(turnOffGroq)).isInstanceOf(ConflictException.class)
                .hasMessageContaining("sin ningún proveedor");
    }

    @Test
    void testReportsSuccessAndLatency() {
        ChatClient client = chatClientAnswering("OK");
        when(refresher.preview(any(), any())).thenReturn(new LlmProvider("openai", client, "gpt-5-mini", Set.of("gpt-5-mini"), true, 1));

        LlmProviderTestResponse result = service.test(openAi());

        assertThat(result.isOk()).isTrue();
        assertThat(result.getModel()).isEqualTo("gpt-5-mini");
        assertThat(result.getMessage()).isEqualTo("OK");
        assertThat(result.getLatencyMs()).isNotNull();
        verify(repository, never()).save(any());
        verify(refresher, never()).refresh();
    }

    @Test
    void testingAKeyDoesNotNeedTheMasterKeyNorEncryptsIt() {
        LlmProviderAdminServiceImpl noKeyService = service(new CredentialCipher(""));
        ChatClient client = chatClientAnswering("OK");
        when(refresher.preview(any(), any())).thenReturn(new LlmProvider("openai", client, "gpt-5-mini", Set.of("gpt-5-mini"), true, 1));

        LlmProviderTestResponse result = noKeyService.test(openAi());

        assertThat(result.isOk()).isTrue();
        ArgumentCaptor<LlmProviderCredential> candidate = ArgumentCaptor.forClass(LlmProviderCredential.class);
        verify(refresher).preview(candidate.capture(), org.mockito.ArgumentMatchers.eq("sk-proj-abcdefgh1234"));
        assertThat(candidate.getValue().getApiKeyEncrypted()).isNull();
    }

    @Test
    void aFailedTestNeverShowsTheKey() {
        ChatClient client = mock(ChatClient.class);
        when(client.prompt()).thenThrow(new RuntimeException("401 - Incorrect API key provided: sk-proj-abcdefgh1234"));
        when(refresher.preview(any(), any())).thenReturn(new LlmProvider("openai", client, "gpt-5-mini", Set.of("gpt-5-mini"), true, 1));

        LlmProviderTestResponse result = service.test(openAi());

        assertThat(result.isOk()).isFalse();
        assertThat(result.getMessage()).doesNotContain("sk-proj-abcdefgh1234").contains("••••");
    }

    @Test
    void guardrailsOnlyAcceptEnabledProviders() {
        GuardrailSettingsRequest request = new GuardrailSettingsRequest();
        request.setModerationProvider("claude");
        assertThatThrownBy(() -> service.updateGuardrails(request)).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("no está habilitado");

        request.setModerationProvider(" GROQ ");
        request.setModerationModel("openai/gpt-oss-20b");
        when(guardrailRepository.saveAndFlush(any())).thenAnswer(inv -> {
            GuardrailSettings saved = inv.getArgument(0);
            when(guardrailRepository.findById(GuardrailSettings.SINGLETON_ID)).thenReturn(Optional.of(saved));
            return saved;
        });

        GuardrailSettingsResponse response = service.updateGuardrails(request);

        assertThat(response.getModerationProvider()).isEqualTo("groq");
        assertThat(response.getEffectiveModerationModel()).isEqualTo("openai/gpt-oss-20b");
        assertThat(response.isModerationAvailable()).isTrue();
    }

    private static ChatClient chatClientAnswering(String content) {
        ChatClient client = mock(ChatClient.class);
        ChatClient.ChatClientRequestSpec spec = mock(ChatClient.ChatClientRequestSpec.class);
        ChatClient.CallResponseSpec call = mock(ChatClient.CallResponseSpec.class);
        when(client.prompt()).thenReturn(spec);
        when(spec.options(any(ChatOptions.class))).thenReturn(spec);
        when(spec.user(anyString())).thenReturn(spec);
        when(spec.call()).thenReturn(call);
        when(call.content()).thenReturn(content);
        return client;
    }
}
