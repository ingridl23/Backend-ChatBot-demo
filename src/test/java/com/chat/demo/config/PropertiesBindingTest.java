package com.chat.demo.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import com.chat.demo.guardrail.GuardrailProperties;
import com.chat.demo.guardrail.ModerationProperties;

/** app.rag.* y app.guardrails.* se arman bien con y sin valores (sin levantar el contexto). */
class PropertiesBindingTest {

    private static Binder binder(Map<String, String> values) {
        return new Binder(new MapConfigurationPropertySource(values));
    }

    @Test
    void defaultsWhenNothingIsConfigured() {
        Binder binder = binder(Map.of());

        RagProperties rag = binder.bindOrCreate("app.rag", Bindable.of(RagProperties.class));
        GuardrailProperties guard = binder.bindOrCreate("app.guardrails", Bindable.of(GuardrailProperties.class));

        assertThat(rag.retrievalMode()).isEqualTo(RagProperties.RetrievalMode.KEYWORD);
        assertThat(rag.similarityThreshold()).isEqualTo(0.3);
        assertThat(guard.maxQuestionLength()).isEqualTo(2000);
        assertThat(guard.maxNonLatinLetters()).isZero();
        assertThat(guard.promptGuard().enabled()).isFalse();
        assertThat(guard.promptGuard().provider()).isEqualTo("groq");
        assertThat(guard.promptGuard().model()).isEqualTo("meta-llama/llama-prompt-guard-2-86m");
        assertThat(guard.promptGuard().threshold()).isEqualTo(0.8);
    }

    @Test
    void moderationDefaultsAndConfiguredValues() {
        ModerationProperties defaults = binder(Map.of())
                .bindOrCreate("app.guardrails.moderation", Bindable.of(ModerationProperties.class));
        assertThat(defaults.enabled()).isFalse();
        assertThat(defaults.provider()).isEqualTo("groq");
        assertThat(defaults.model()).isEqualTo("openai/gpt-oss-20b");
        assertThat(defaults.maxAnswerChars()).isEqualTo(8000);

        ModerationProperties configured = binder(Map.of(
                "app.guardrails.moderation.enabled", "true",
                "app.guardrails.moderation.provider", "claude",
                "app.guardrails.moderation.max-answer-chars", "500"))
                .bindOrCreate("app.guardrails.moderation", Bindable.of(ModerationProperties.class));
        assertThat(configured.enabled()).isTrue();
        assertThat(configured.provider()).isEqualTo("claude");
        assertThat(configured.maxAnswerChars()).isEqualTo(500);
    }

    @Test
    void bindsConfiguredValuesCaseInsensitively() {
        Binder binder = binder(Map.of(
                "app.rag.retrieval-mode", "vector",
                "app.rag.similarity-threshold", "0.5",
                "app.guardrails.prompt-guard.enabled", "true",
                "app.guardrails.prompt-guard.provider", "openai",
                "app.guardrails.prompt-guard.model", "meta-llama/llama-prompt-guard-2-22m",
                "app.guardrails.prompt-guard.threshold", "0.6"));

        RagProperties rag = binder.bindOrCreate("app.rag", Bindable.of(RagProperties.class));
        GuardrailProperties guard = binder.bindOrCreate("app.guardrails", Bindable.of(GuardrailProperties.class));

        assertThat(rag.vectorEnabled()).isTrue();
        assertThat(rag.similarityThreshold()).isEqualTo(0.5);
        assertThat(guard.promptGuard().enabled()).isTrue();
        assertThat(guard.promptGuard().provider()).isEqualTo("openai");
        assertThat(guard.promptGuard().model()).isEqualTo("meta-llama/llama-prompt-guard-2-22m");
        assertThat(guard.promptGuard().threshold()).isEqualTo(0.6);
    }
}
