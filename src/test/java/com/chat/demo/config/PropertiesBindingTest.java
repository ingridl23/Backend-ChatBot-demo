package com.chat.demo.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import com.chat.demo.guardrail.GuardrailProperties;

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
        assertThat(guard.promptGuard().enabled()).isFalse();
        assertThat(guard.promptGuard().model()).isEqualTo("meta-llama/llama-prompt-guard-2-86m");
        assertThat(guard.promptGuard().threshold()).isEqualTo(0.8);
    }

    @Test
    void bindsConfiguredValuesCaseInsensitively() {
        Binder binder = binder(Map.of(
                "app.rag.retrieval-mode", "vector",
                "app.rag.similarity-threshold", "0.5",
                "app.guardrails.prompt-guard.enabled", "true",
                "app.guardrails.prompt-guard.model", "meta-llama/llama-prompt-guard-2-22m",
                "app.guardrails.prompt-guard.threshold", "0.6"));

        RagProperties rag = binder.bindOrCreate("app.rag", Bindable.of(RagProperties.class));
        GuardrailProperties guard = binder.bindOrCreate("app.guardrails", Bindable.of(GuardrailProperties.class));

        assertThat(rag.vectorEnabled()).isTrue();
        assertThat(rag.similarityThreshold()).isEqualTo(0.5);
        assertThat(guard.promptGuard().enabled()).isTrue();
        assertThat(guard.promptGuard().model()).isEqualTo("meta-llama/llama-prompt-guard-2-22m");
        assertThat(guard.promptGuard().threshold()).isEqualTo(0.6);
    }
}
