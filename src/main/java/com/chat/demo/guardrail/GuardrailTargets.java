package com.chat.demo.guardrail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.chat.demo.llm.LlmProviderRegistry;
import com.chat.demo.llm.LlmProvidersRefreshedEvent;
import com.chat.demo.model.GuardrailSettings;
import com.chat.demo.repository.GuardrailSettingsRepository;

import jakarta.annotation.PostConstruct;

/**
 * Decide con qué proveedor y modelo corren Prompt Guard y la moderación de respuestas.
 * <p>
 * Lo elegido en el panel (tabla guardrail_settings) gana; lo que no se eligió sale de
 * app.guardrails.prompt-guard.* y app.guardrails.moderation.*. El ChatClient se busca en
 * {@link LlmProviderRegistry} en cada llamada, así que un cambio de credenciales desde el
 * panel se aplica sin reiniciar.
 */
@Component
public class GuardrailTargets {

    private static final Logger log = LoggerFactory.getLogger(GuardrailTargets.class);

    /** Cliente y modelo con los que se llama a un guardrail. */
    public static final class Target {
        private final ChatClient chatClient;
        private final String providerId;
        private final String model;

        public Target(ChatClient chatClient, String providerId, String model) {
            this.chatClient = chatClient;
            this.providerId = providerId;
            this.model = model;
        }

        public ChatClient getChatClient() {
            return chatClient;
        }

        public String getProviderId() {
            return providerId;
        }

        public String getModel() {
            return model;
        }
    }

    private final LlmProviderRegistry registry;
    private final GuardrailProperties guardrailProperties;
    private final ModerationProperties moderationProperties;
    private final GuardrailSettingsRepository repository;

    // Lo elegido en el panel (null = rige properties).
    private volatile String promptGuardProvider;
    private volatile String promptGuardModel;
    private volatile String moderationProvider;
    private volatile String moderationModel;

    /** @param repository null = sin panel (tests): solo rige properties. */
    @Autowired
    public GuardrailTargets(LlmProviderRegistry registry, GuardrailProperties guardrailProperties,
                            ModerationProperties moderationProperties, GuardrailSettingsRepository repository) {
        this.registry = registry;
        this.guardrailProperties = guardrailProperties;
        this.moderationProperties = moderationProperties;
        this.repository = repository;
    }

    /** Destino de Prompt Guard, o null si su proveedor no está habilitado. */
    public Target promptGuard() {
        return resolve(promptGuardProviderId(), promptGuardModel());
    }

    /** Destino de la moderación de respuestas, o null si su proveedor no está habilitado. */
    public Target moderation() {
        return resolve(moderationProviderId(), moderationModel());
    }

    // Lo que rige (panel o properties), esté disponible o no.

    public String promptGuardProviderId() {
        return firstNonBlank(promptGuardProvider, guardrailProperties.promptGuard().provider());
    }

    public String promptGuardModel() {
        return firstNonBlank(promptGuardModel, guardrailProperties.promptGuard().model());
    }

    public boolean promptGuardEnabled() {
        return guardrailProperties.promptGuard().enabled();
    }

    public String moderationProviderId() {
        return firstNonBlank(moderationProvider, moderationProperties.provider());
    }

    public String moderationModel() {
        return firstNonBlank(moderationModel, moderationProperties.model());
    }

    public boolean moderationEnabled() {
        return moderationProperties.enabled();
    }

    // Al arrancar: el evento que publica LlmProviderRefresher en su @PostConstruct no llega a
    // los @EventListener (Spring los registra después de crear todos los beans).
    @PostConstruct
    void loadOnStartup() {
        loadSettings();
    }

    // Con la aplicación lista (registry ya combinado con el panel) se avisa si falta un proveedor.
    @EventListener(ApplicationReadyEvent.class)
    public void warnOnStartup() {
        warnIfUnavailable();
    }

    /** Relee lo elegido en el panel. Se llama cada vez que cambian los proveedores. */
    @EventListener(LlmProvidersRefreshedEvent.class)
    public void reload() {
        loadSettings();
        warnIfUnavailable();
    }

    private void loadSettings() {
        if (repository != null) {
            try {
                GuardrailSettings settings = repository.findById(GuardrailSettings.SINGLETON_ID).orElse(null);
                promptGuardProvider = settings == null ? null : settings.getPromptGuardProvider();
                promptGuardModel = settings == null ? null : settings.getPromptGuardModel();
                moderationProvider = settings == null ? null : settings.getModerationProvider();
                moderationModel = settings == null ? null : settings.getModerationModel();
            } catch (RuntimeException e) {
                log.error("No se pudo leer guardrail_settings ({}): los guardrails usan application.properties",
                        e.getMessage());
            }
        }
    }

    private void warnIfUnavailable() {
        if (promptGuardEnabled() && promptGuard() == null) {
            log.warn("Prompt Guard está habilitado pero el proveedor '{}' no está disponible: queda apagado",
                    promptGuardProviderId());
        }
        if (moderationEnabled() && moderation() == null) {
            log.warn("La moderación de respuestas está habilitada pero el proveedor '{}' no está disponible: "
                    + "queda apagada", moderationProviderId());
        }
    }

    private Target resolve(String providerId, String model) {
        return registry.find(providerId)
                .map(p -> new Target(p.chatClient(), p.id(), model))
                .orElse(null);
    }

    private static String firstNonBlank(String preferred, String fallback) {
        return preferred != null && !preferred.isBlank() ? preferred.trim() : fallback;
    }
}
