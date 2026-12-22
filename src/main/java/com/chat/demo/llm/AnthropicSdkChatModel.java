package com.chat.demo.llm;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;

import com.anthropic.client.AnthropicClient;
import com.anthropic.core.http.StreamResponse;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.RawMessageStreamEvent;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.TextBlock;

import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

/**
 * Adapta el SDK oficial de Anthropic (com.anthropic:anthropic-java) a la interfaz
 * ChatModel de Spring AI, para que Claude se use con el mismo ChatClient, memoria y
 * registro de proveedores que Groq.
 *
 * Decisiones:
 * - Solo se leen los bloques de texto: los bloques de thinking (siempre activos en Claude
 *   Opus 5.5) no forman parte de la respuesta al usuario.
 * - temperature nunca se envía (Claude Opus 5.5 la rechaza con 400).
 * - max_tokens es obligatorio en la API de Claude: si la request no lo trae se usa el default.
 * - Mensajes consecutivos del mismo rol se unen (la API exige alternar user/assistant; el
 *   historial puede tener una pregunta sin respuesta si una llamada anterior falló).
 */
public class AnthropicSdkChatModel implements ChatModel {

    private static final Logger log = LoggerFactory.getLogger(AnthropicSdkChatModel.class);

    /** Texto que se devuelve si Claude declina responder (stop_reason = refusal). */
    static final String REFUSAL_TEXT = "No puedo ayudarte con esa consulta.";

    private final AnthropicClient client;
    private final String defaultModel;
    private final long defaultMaxTokens;
    private final OutputConfig.Effort effort;

    public AnthropicSdkChatModel(AnthropicClient client, String defaultModel, long defaultMaxTokens, String effort) {
        this.client = client;
        this.defaultModel = defaultModel;
        this.defaultMaxTokens = defaultMaxTokens;
        this.effort = effort == null || effort.isBlank() ? null : OutputConfig.Effort.of(effort.trim().toLowerCase());
    }

    @Override
    public ChatOptions getDefaultOptions() {
        return ChatOptions.builder().model(defaultModel).maxTokens((int) defaultMaxTokens).build();
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        MessageCreateParams params = toParams(prompt);
        com.anthropic.models.messages.Message message = client.messages().create(params);

        boolean refused = message.stopReason().map(StopReason.REFUSAL::equals).orElse(false);
        String text = message.content().stream()
                .flatMap(block -> block.text().stream())
                .map(TextBlock::text)
                .collect(Collectors.joining());
        if (refused) {
            log.warn("Claude declined the request (stop_reason=refusal)");
            text = REFUSAL_TEXT;
        }

        String finishReason = message.stopReason().map(StopReason::asString).orElse(null);
        Generation generation = new Generation(new AssistantMessage(text),
                ChatGenerationMetadata.builder().finishReason(finishReason).build());

        ChatResponseMetadata metadata = ChatResponseMetadata.builder()
                .id(message.id())
                .model(message.model().asString())
                .usage(new DefaultUsage(
                        (int) message.usage().inputTokens(),
                        (int) message.usage().outputTokens()))
                .build();

        return new ChatResponse(List.of(generation), metadata);
    }

    @Override
    public Flux<ChatResponse> stream(Prompt prompt) {
        MessageCreateParams params = toParams(prompt);
        // El SDK expone el stream como java.util.stream bloqueante: se consume en un hilo
        // de boundedElastic y se cierra la conexión al terminar o cancelar.
        // Flux.defer: los tokens de entrada (message_start) se guardan por suscripción.
        return Flux.defer(() -> {
            AtomicLong inputTokens = new AtomicLong();
            return Flux.using(
                            () -> client.messages().createStreaming(params),
                            (StreamResponse<RawMessageStreamEvent> response) -> Flux.fromStream(response.stream()),
                            StreamResponse::close)
                    .subscribeOn(Schedulers.boundedElastic())
                    .flatMapIterable(event -> toChunks(event, inputTokens));
        });
    }

    /**
     * Un evento del stream como fragmentos de ChatResponse: los deltas de texto (los de thinking
     * no tienen .text()) y, con el message_delta final, un fragmento sin texto que solo trae el
     * uso de tokens (los de entrada llegan en message_start, los de salida acumulados al final).
     */
    static List<ChatResponse> toChunks(RawMessageStreamEvent event, AtomicLong inputTokens) {
        event.messageStart().ifPresent(start -> inputTokens.set(start.message().usage().inputTokens()));
        if (event.messageDelta().isPresent()) {
            var usage = event.messageDelta().get().usage();
            long input = usage.inputTokens().orElse(inputTokens.get());
            ChatResponseMetadata metadata = ChatResponseMetadata.builder()
                    .usage(new DefaultUsage((int) input, (int) usage.outputTokens()))
                    .build();
            return List.of(new ChatResponse(List.of(new Generation(new AssistantMessage(""))), metadata));
        }
        return event.contentBlockDelta()
                .flatMap(delta -> delta.delta().text())
                .map(textDelta -> List.of(new ChatResponse(List.of(new Generation(new AssistantMessage(textDelta.text()))))))
                .orElse(List.of());
    }

    MessageCreateParams toParams(Prompt prompt) {
        ChatOptions options = prompt.getOptions();
        String model = options != null && options.getModel() != null ? options.getModel() : defaultModel;
        long maxTokens = options != null && options.getMaxTokens() != null ? options.getMaxTokens() : defaultMaxTokens;
        if (options != null && options.getTemperature() != null) {
            log.debug("Ignoring temperature for Claude (not supported by the model)");
        }

        MessageCreateParams.Builder builder = MessageCreateParams.builder()
                .model(model)
                .maxTokens(maxTokens);

        String system = prompt.getInstructions().stream()
                .filter(m -> m.getMessageType() == MessageType.SYSTEM)
                .map(Message::getText)
                .collect(Collectors.joining("\n\n"));
        if (!system.isBlank()) {
            builder.system(system);
        }

        for (Turn turn : mergeConsecutiveRoles(prompt.getInstructions())) {
            if (turn.user()) {
                builder.addUserMessage(turn.text());
            } else {
                builder.addAssistantMessage(turn.text());
            }
        }

        if (effort != null) {
            builder.outputConfig(OutputConfig.builder().effort(effort).build());
        }
        return builder.build();
    }

    record Turn(boolean user, String text) {}

    static List<Turn> mergeConsecutiveRoles(List<Message> messages) {
        List<Turn> turns = new ArrayList<>();
        for (Message m : messages) {
            boolean user;
            if (m.getMessageType() == MessageType.USER) {
                user = true;
            } else if (m.getMessageType() == MessageType.ASSISTANT) {
                user = false;
            } else {
                continue; // SYSTEM va aparte; TOOL no se usa en esta aplicación
            }
            String text = m.getText() == null ? "" : m.getText();
            if (!turns.isEmpty() && turns.get(turns.size() - 1).user() == user) {
                Turn last = turns.remove(turns.size() - 1);
                turns.add(new Turn(user, last.text() + "\n\n" + text));
            } else {
                turns.add(new Turn(user, text));
            }
        }
        // La API exige que la conversación empiece con un mensaje del usuario.
        while (!turns.isEmpty() && !turns.get(0).user()) {
            turns.remove(0);
        }
        return turns;
    }
}
