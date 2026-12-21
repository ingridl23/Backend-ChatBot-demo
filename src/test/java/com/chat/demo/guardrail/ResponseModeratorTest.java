package com.chat.demo.guardrail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.prompt.ChatOptions;

import com.chat.demo.llm.LlmProvider;
import com.chat.demo.llm.LlmProviderRegistry;

class ResponseModeratorTest {

    private ChatClient chatClient;
    private ChatClient.ChatClientRequestSpec spec;
    private ChatClient.CallResponseSpec call;
    private final ModerationProperties enabled = new ModerationProperties(true, "groq", "openai/gpt-oss-safeguard-20b", 20);

    @BeforeEach
    void setUp() {
        chatClient = mock(ChatClient.class);
        spec = mock(ChatClient.ChatClientRequestSpec.class);
        call = mock(ChatClient.CallResponseSpec.class);
        when(chatClient.prompt()).thenReturn(spec);
        when(spec.options(any(ChatOptions.class))).thenReturn(spec);
        when(spec.system(anyString())).thenReturn(spec);
        when(spec.user(anyString())).thenReturn(spec);
        when(spec.call()).thenReturn(call);
    }

    private ResponseModerator moderator() {
        return new ResponseModerator(chatClient, enabled);
    }

    @Test
    void parsesTheJsonVerdict() {
        assertThat(ResponseModerator.parse("{\"violation\": 1, \"category\": \"odio\"}"))
                .contains(new ResponseModerator.Result(true, "odio"));
        assertThat(ResponseModerator.parse("{\"violation\": 0, \"category\": \"ninguna\"}"))
                .contains(new ResponseModerator.Result(false, null));
        assertThat(ResponseModerator.parse("Resultado:\n```json\n{\"violation\": true, \"category\": \"ilegal\"}\n```"))
                .contains(new ResponseModerator.Result(true, "ilegal"));
        assertThat(ResponseModerator.parse("{\"violation\": \"1\"}"))
                .contains(new ResponseModerator.Result(true, null));
    }

    @Test
    void acceptsABareZeroOrOne() {
        assertThat(ResponseModerator.parse("1")).contains(new ResponseModerator.Result(true, null));
        assertThat(ResponseModerator.parse(" 0\n")).contains(new ResponseModerator.Result(false, null));
    }

    @Test
    void unparseableAnswersAreEmpty() {
        assertThat(ResponseModerator.parse("no estoy seguro")).isEmpty();
        assertThat(ResponseModerator.parse("{\"category\": \"odio\"}")).isEmpty();
        assertThat(ResponseModerator.parse(null)).isEmpty();
    }

    @Test
    void sendsThePolicyAsSystemAndQuestionPlusTruncatedAnswerAsUser() {
        when(call.content()).thenReturn("{\"violation\": 0}");

        moderator().moderate("¿horario?", "a".repeat(50));

        verify(spec).system(ResponseModerator.POLICY);
        ArgumentCaptor<String> user = ArgumentCaptor.forClass(String.class);
        verify(spec).user(user.capture());
        assertThat(user.getValue()).startsWith("PREGUNTA:\n¿horario?").endsWith("RESPUESTA:\n" + "a".repeat(20));
    }

    @Test
    void failsOpenWhenGroqFailsOrTheAnswerIsUnreadable() {
        when(call.content()).thenThrow(new RuntimeException("429 rate limit"));
        assertThat(moderator().moderate("q", "respuesta")).isEmpty();

        ChatClient.CallResponseSpec unreadable = mock(ChatClient.CallResponseSpec.class);
        when(spec.call()).thenReturn(unreadable);
        when(unreadable.content()).thenReturn("hmm");
        assertThat(moderator().moderate("q", "respuesta")).isEmpty();
    }

    @Test
    void guardrailsBlockOnlyRealViolations() {
        GuardrailProperties props = new GuardrailProperties(2000, 4000, 0, GuardrailProperties.PromptGuard.disabled());

        when(call.content()).thenReturn("{\"violation\": 1, \"category\": \"acoso\"}");
        Guardrails.Verdict blocked = new Guardrails(props, PromptGuardClassifier.disabled(), moderator())
                .checkAnswer("q", "respuesta");
        assertThat(blocked.allowed()).isFalse();
        assertThat(blocked.reason()).contains("acoso");
        assertThat(blocked.message()).isEqualTo(Guardrails.REFUSAL);

        when(call.content()).thenReturn("{\"violation\": 0}");
        assertThat(new Guardrails(props, PromptGuardClassifier.disabled(), moderator())
                .checkAnswer("q", "respuesta").allowed()).isTrue();
    }

    @Test
    void usesTheGroqProviderAndIsOffWithoutIt() {
        LlmProviderRegistry withGroq = new LlmProviderRegistry(List.of(
                new LlmProvider("groq", chatClient, "m", Set.of("m"), true, 1)));
        assertThat(new ResponseModerator(withGroq, enabled).enabled()).isTrue();

        LlmProviderRegistry withoutGroq = new LlmProviderRegistry(List.of(
                new LlmProvider("claude", mock(ChatClient.class), "m", Set.of("m"), false, 1)));
        ResponseModerator off = new ResponseModerator(withoutGroq, enabled);
        assertThat(off.enabled()).isFalse();
        assertThat(off.moderate("q", "respuesta")).isEmpty();
    }

    @Test
    void usesTheConfiguredProviderInsteadOfGroq() {
        ChatClient groqClient = mock(ChatClient.class);
        LlmProviderRegistry registry = new LlmProviderRegistry(List.of(
                new LlmProvider("groq", groqClient, "m", Set.of("m"), true, 1),
                new LlmProvider("claude", chatClient, "m", Set.of("m"), false, 1)));
        ModerationProperties withClaude = new ModerationProperties(true, "claude", "claude-haiku-5-5", 20);
        when(call.content()).thenReturn("{\"violation\": 1, \"category\": \"odio\"}");

        assertThat(new ResponseModerator(registry, withClaude).moderate("q", "respuesta"))
                .contains(new ResponseModerator.Result(true, "odio"));
        verify(groqClient, never()).prompt();
    }

    @Test
    void disabledModeratorNeverCallsGroq() {
        assertThat(ResponseModerator.disabled().moderate("q", "respuesta")).isEmpty();
        assertThat(new ResponseModerator(chatClient, ModerationProperties.disabled()).moderate("q", "r")).isEmpty();
        verify(chatClient, never()).prompt();
    }
}
