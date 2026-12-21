package com.chat.demo.llm;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import com.chat.demo.model.LlmProviderCredential;
import com.chat.demo.model.LlmProviderType;
import com.chat.demo.repository.LlmProviderCredentialRepository;

import jakarta.annotation.PostConstruct;

/**
 * Combina los proveedores de application.properties con los cargados desde el panel
 * (tabla llm_provider_credentials) y actualiza {@link LlmProviderRegistry}.
 * <p>
 * Regla: el panel siempre gana.
 * <ul>
 *   <li>Sin fila para un proveedor de properties: queda como dice properties.</li>
 *   <li>Fila deshabilitada: ese proveedor se apaga, aunque esté habilitado en properties.</li>
 *   <li>Fila habilitada con el id de un proveedor de properties: lo reemplaza; los campos
 *       vacíos de la fila se heredan de properties (p. ej. solo una API key nueva).</li>
 *   <li>Fila con un id nuevo: proveedor nuevo; necesita tipo, API key y modelo.</li>
 * </ul>
 * Si una fila no se puede usar (falta un dato, la key no se puede descifrar) se registra
 * el error y, si el proveedor existe en properties, se sigue usando el de properties.
 * <p>
 * Corre al arrancar y cada vez que el panel cambia un proveedor ({@link #refresh()}). Es en
 * memoria: con varias instancias de la aplicación, cada una tiene que refrescar la suya.
 */
@Component
public class LlmProviderRefresher {

    private static final Logger log = LoggerFactory.getLogger(LlmProviderRefresher.class);

    /** Prioridad de un proveedor nuevo del panel sin prioridad: al final de la cadena. */
    static final int DEFAULT_NEW_PROVIDER_PRIORITY = 1000;

    private final StaticLlmProviders staticProviders;
    private final LlmProviderCredentialRepository repository;
    private final CredentialCipher cipher;
    private final DynamicChatClientFactory factory;
    private final LlmProviderRegistry registry;
    private final LlmCircuitBreaker circuitBreaker;
    private final ApplicationEventPublisher events;

    // Huella de la conexión (tipo + key + URL) de cada proveedor en el último refresh, para
    // saber cuándo cambiaron sus credenciales. Guarda un hash, nunca la key.
    private Map<String, String> lastConnections = new HashMap<>();
    // Clientes ya armados por huella de conexión + modelo: no se recrean si no cambió nada.
    private Map<String, ChatClient> clientCache = new HashMap<>();
    // Por qué no se pudo usar la fila de cada proveedor en el último refresh (para el panel).
    private volatile Map<String, String> lastErrors = Map.of();

    public LlmProviderRefresher(StaticLlmProviders staticProviders, LlmProviderCredentialRepository repository,
                                CredentialCipher cipher, DynamicChatClientFactory factory,
                                LlmProviderRegistry registry, LlmCircuitBreaker circuitBreaker,
                                ApplicationEventPublisher events) {
        this.staticProviders = staticProviders;
        this.repository = repository;
        this.cipher = cipher;
        this.factory = factory;
        this.registry = registry;
        this.circuitBreaker = circuitBreaker;
        this.events = events;
    }

    // Antes de que el chat reciba requests (los repositorios ya están listos: Hibernate creó el esquema).
    @PostConstruct
    void loadOnStartup() {
        try {
            refresh();
        } catch (RuntimeException e) {
            log.error("No se pudieron cargar los proveedores del panel ({}): se usan los de application.properties",
                    e.getMessage());
        }
    }

    /**
     * Relee el panel y reemplaza los proveedores del registry.
     *
     * @throws IllegalStateException si el resultado no tiene ningún proveedor habilitado;
     *                               en ese caso el registry queda como estaba.
     */
    public synchronized void refresh() {
        try {
            List<LlmProviderCredential> rows = repository.findAll();
            Map<String, ChatClient> newCache = new HashMap<>();
            Map<String, String> connections = new HashMap<>();
            Map<String, String> errors = new HashMap<>();
            List<Entry> entries = new ArrayList<>();

            Map<String, LlmProviderCredential> rowsById = new LinkedHashMap<>();
            rows.forEach(row -> rowsById.put(LlmProviderRegistry.normalizeId(row.getProviderId()), row));
            Set<String> ids = new LinkedHashSet<>(staticProviders.ids());
            ids.addAll(rowsById.keySet());

            for (String id : ids) {
                LlmProviderCredential row = rowsById.get(id);
                StaticLlmProviders.Defaults defaults = staticProviders.defaults(id).orElse(null);
                if (row == null) {
                    staticProviders.enabled(id).ifPresent(p -> {
                        entries.add(new Entry(p, staticOrder(defaults)));
                        connections.put(id, staticConnection(defaults));
                    });
                } else if (!Boolean.TRUE.equals(row.getEnabled())) {
                    log.info("LLM provider '{}' deshabilitado desde el panel", id);
                } else {
                    try {
                        Built built = build(id, row, defaults, newCache);
                        entries.add(new Entry(built.provider, order(row, defaults)));
                        connections.put(id, built.connection);
                    } catch (RuntimeException e) {
                        log.error("LLM provider '{}' del panel no se puede usar: {}", id, e.getMessage());
                        errors.put(id, e.getMessage());
                        staticProviders.enabled(id).ifPresent(p -> {
                            log.warn("LLM provider '{}': se sigue usando la configuración de application.properties", id);
                            entries.add(new Entry(p, staticOrder(defaults)));
                            connections.put(id, staticConnection(defaults));
                        });
                    }
                }
            }

            entries.sort(Comparator.comparingInt((Entry e) -> e.order).thenComparing(e -> e.provider.id()));
            List<LlmProvider> providers = entries.stream().map(e -> e.provider).toList();
            registry.replace(providers);

            // Credenciales nuevas: se olvidan las fallas de las anteriores.
            connections.forEach((id, connection) -> {
                String previous = lastConnections.get(id);
                if (previous != null && !previous.equals(connection)) {
                    circuitBreaker.reset(id);
                }
            });
            lastConnections = connections;
            clientCache = newCache;
            lastErrors = Map.copyOf(errors);
            log.info("LLM providers: {}", providers.stream().map(LlmProvider::id).toList());
        } finally {
            events.publishEvent(new LlmProvidersRefreshedEvent());
        }
    }

    /**
     * Error por el que la fila del proveedor no se pudo usar en el último refresh (se usa el
     * de properties o queda afuera), o null si se usó bien o no tiene fila.
     */
    public String lastError(String providerId) {
        return lastErrors.get(LlmProviderRegistry.normalizeId(providerId));
    }

    /**
     * Arma el proveedor que resultaría de {@code row} (combinada con properties, como en
     * {@link #refresh()}) sin tocar el registry ni la caché: para probarlo antes de activarlo.
     *
     * @throws RuntimeException si faltan datos o la key no se puede descifrar.
     */
    public LlmProvider preview(LlmProviderCredential row) {
        return preview(row, null);
    }

    /**
     * Igual que {@link #preview(LlmProviderCredential)}, pero con una API key en claro que
     * todavía no se guardó (tiene prioridad sobre la de la fila): así se puede probar una key
     * sin necesitar la clave maestra.
     */
    public LlmProvider preview(LlmProviderCredential row, String plainApiKey) {
        String id = LlmProviderRegistry.normalizeId(row.getProviderId());
        return build(id, row, staticProviders.defaults(id).orElse(null), null, plainApiKey).provider;
    }

    private Built build(String id, LlmProviderCredential row, StaticLlmProviders.Defaults defaults,
                        Map<String, ChatClient> newCache) {
        return build(id, row, defaults, newCache, null);
    }

    // newCache null = no se usa la caché (vista previa).
    private Built build(String id, LlmProviderCredential row, StaticLlmProviders.Defaults defaults,
                        Map<String, ChatClient> newCache, String plainApiKey) {
        LlmProviderType type = row.getProviderType() != null ? row.getProviderType()
                : defaults != null ? defaults.getType() : null;
        if (type == null) {
            throw new IllegalArgumentException("falta el tipo de proveedor");
        }
        // Se hereda de properties solo si es el mismo tipo de proveedor.
        boolean inherits = defaults != null && defaults.getType() == type;
        LlmProperties.Provider config = inherits ? defaults.getConfig() : template(type);

        if (plainApiKey != null && !plainApiKey.isBlank()) {
            config.setApiKey(plainApiKey.trim());
        } else if (row.getApiKeyEncrypted() != null && !row.getApiKeyEncrypted().isBlank()) {
            config.setApiKey(cipher.decrypt(row.getApiKeyEncrypted()));
        }
        if (row.getBaseUrl() != null && !row.getBaseUrl().isBlank()) {
            config.setBaseUrl(row.getBaseUrl().trim());
        }
        if (row.getDefaultModel() != null && !row.getDefaultModel().isBlank()) {
            config.setDefaultModel(row.getDefaultModel().trim());
        }
        if (row.getAllowedModels() != null) {
            config.setAllowedModels(splitModels(row.getAllowedModels()));
        }
        if (row.getSupportsTemperature() != null) {
            config.setSupportsTemperature(row.getSupportsTemperature());
        }
        if (row.getMaxTokensFloor() != null) {
            config.setMaxTokensFloor(row.getMaxTokensFloor());
        }
        if (config.getDefaultModel() == null || config.getDefaultModel().isBlank()) {
            throw new IllegalArgumentException("falta el modelo por defecto");
        }

        String connection = connection(type, config);
        ChatClient chatClient;
        LlmProvider staticProvider = inherits ? staticProviders.enabled(id).orElse(null) : null;
        if (staticProvider != null && connection.equals(staticConnection(defaults))
                && config.getDefaultModel().trim().equals(staticProvider.defaultModel())) {
            // Misma conexión y modelo que properties (p. ej. solo cambió la prioridad).
            chatClient = staticProvider.chatClient();
        } else if (newCache == null) {
            chatClient = ChatClient.create(factory.create(id, type, config));
        } else {
            String cacheKey = connection + "|" + config.getDefaultModel().trim();
            chatClient = clientCache.get(cacheKey);
            if (chatClient == null) {
                chatClient = ChatClient.create(factory.create(id, type, config));
            }
            newCache.put(cacheKey, chatClient);
        }

        Set<String> allowed = new LinkedHashSet<>();
        allowed.add(config.getDefaultModel().trim());
        config.getAllowedModels().stream().map(String::trim).filter(m -> !m.isEmpty()).forEach(allowed::add);
        LlmProvider provider = new LlmProvider(id, chatClient, config.getDefaultModel().trim(), Set.copyOf(allowed),
                config.isSupportsTemperature(), Math.max(1, config.getMaxTokensFloor()));
        return new Built(provider, connection);
    }

    // Valores de partida de un proveedor nuevo del panel, según su tipo.
    private LlmProperties.Provider template(LlmProviderType type) {
        if (type == LlmProviderType.ANTHROPIC) {
            // Si hay un Claude en properties se toman sus ajustes (thinking, timeouts), sin su key.
            LlmProperties.Provider config = staticProviders.defaults("claude")
                    .filter(d -> d.getType() == LlmProviderType.ANTHROPIC)
                    .map(StaticLlmProviders.Defaults::getConfig)
                    .orElseGet(() -> {
                        LlmProperties.Provider fresh = new LlmProperties.Provider();
                        fresh.setSupportsTemperature(false);
                        fresh.setMaxTokensFloor(4096);
                        fresh.setEffort("low");
                        return fresh;
                    });
            config.setApiKey(null);
            config.setBaseUrl(null);
            config.setDefaultModel(null);
            config.setAllowedModels(new ArrayList<>());
            return config;
        }
        return new LlmProperties.Provider();
    }

    private static int order(LlmProviderCredential row, StaticLlmProviders.Defaults defaults) {
        if (row.getPriority() != null) {
            return row.getPriority();
        }
        return defaults != null && defaults.getChainIndex() != null ? staticOrder(defaults) : DEFAULT_NEW_PROVIDER_PRIORITY;
    }

    // Los de properties ocupan 10, 20, 30... en el orden de app.llm.chain.
    private static int staticOrder(StaticLlmProviders.Defaults defaults) {
        return defaults != null && defaults.getChainIndex() != null
                ? (defaults.getChainIndex() + 1) * 10
                : DEFAULT_NEW_PROVIDER_PRIORITY;
    }

    private static String staticConnection(StaticLlmProviders.Defaults defaults) {
        return defaults == null ? "static" : connection(defaults.getType(), defaults.getConfig());
    }

    private static String connection(LlmProviderType type, LlmProperties.Provider config) {
        String raw = type + "|" + nullToEmpty(config.getApiKey()) + "|" + nullToEmpty(config.getBaseUrl());
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static List<String> splitModels(String models) {
        return Arrays.stream(models.split(","))
                .map(String::trim)
                .filter(m -> !m.isEmpty())
                .collect(Collectors.toCollection(ArrayList::new));
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    private static final class Entry {
        private final LlmProvider provider;
        private final int order;

        private Entry(LlmProvider provider, int order) {
            this.provider = provider;
            this.order = order;
        }
    }

    private static final class Built {
        private final LlmProvider provider;
        private final String connection;

        private Built(LlmProvider provider, String connection) {
            this.provider = provider;
            this.connection = connection;
        }
    }
}
