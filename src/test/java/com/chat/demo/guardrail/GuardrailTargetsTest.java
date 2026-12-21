package com.chat.demo.guardrail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import com.chat.demo.llm.LlmProvider;
import com.chat.demo.llm.LlmProviderRegistry;
import com.chat.demo.model.GuardrailSettings;
import com.chat.demo.repository.GuardrailSettingsRepository;

class GuardrailTargetsTest {

    private final ChatClient groqClient = mock(ChatClient.class);
    private final ChatClient openAiClient = mock(ChatClient.class);
    private final LlmProviderRegistry registry = new LlmProviderRegistry(List.of(
            new LlmProvider("groq", groqClient, "m", Set.of("m"), true, 1),
            new LlmProvider("openai", openAiClient, "gpt", Set.of("gpt"), true, 1)));
    private final GuardrailProperties guardrails = new GuardrailProperties(2000, 4000, 0,
            new GuardrailProperties.PromptGuard(true, "groq", "meta-llama/llama-prompt-guard-2-86m", 0.8));
    private final ModerationProperties moderation = new ModerationProperties(true, "groq",
            "openai/gpt-oss-safeguard-20b", 8000);

    @Test
    void withoutPanelSettingsPropertiesApply() {
        GuardrailTargets targets = new GuardrailTargets(registry, guardrails, moderation, null);
        targets.reload();

        assertThat(targets.promptGuard().getChatClient()).isSameAs(groqClient);
        assertThat(targets.promptGuard().getModel()).isEqualTo("meta-llama/llama-prompt-guard-2-86m");
        assertThat(targets.moderation().getModel()).isEqualTo("openai/gpt-oss-safeguard-20b");
    }

    @Test
    void thePanelChoiceWinsAndBlankFieldsKeepProperties() {
        GuardrailSettingsRepository repository = mock(GuardrailSettingsRepository.class);
        when(repository.findById(GuardrailSettings.SINGLETON_ID)).thenReturn(Optional.of(GuardrailSettings.builder()
                .id(1L).moderationProvider("openai").moderationModel("gpt-5-mini").promptGuardModel(" ").build()));
        GuardrailTargets targets = new GuardrailTargets(registry, guardrails, moderation, repository);

        targets.reload();

        assertThat(targets.moderation().getChatClient()).isSameAs(openAiClient);
        assertThat(targets.moderation().getProviderId()).isEqualTo("openai");
        assertThat(targets.moderation().getModel()).isEqualTo("gpt-5-mini");
        assertThat(targets.promptGuard().getChatClient()).isSameAs(groqClient);
        assertThat(targets.promptGuard().getModel()).isEqualTo("meta-llama/llama-prompt-guard-2-86m");
    }

    @Test
    void aProviderThatIsNotEnabledGivesNoTarget() {
        GuardrailSettingsRepository repository = mock(GuardrailSettingsRepository.class);
        when(repository.findById(GuardrailSettings.SINGLETON_ID)).thenReturn(Optional.of(GuardrailSettings.builder()
                .id(1L).promptGuardProvider("claude").build()));
        GuardrailTargets targets = new GuardrailTargets(registry, guardrails, moderation, repository);

        targets.reload();

        assertThat(targets.promptGuard()).isNull();
        assertThat(new PromptGuardClassifier(targets, guardrails).enabled()).isFalse();
    }

    @Test
    void theClassifierFollowsTheRegistryWhenProvidersChange() {
        GuardrailTargets targets = new GuardrailTargets(registry, guardrails, moderation, null);
        PromptGuardClassifier classifier = new PromptGuardClassifier(targets, guardrails);
        assertThat(classifier.enabled()).isTrue();

        registry.replace(List.of(new LlmProvider("openai", openAiClient, "gpt", Set.of("gpt"), true, 1)));

        assertThat(classifier.enabled()).isFalse();
    }
}
