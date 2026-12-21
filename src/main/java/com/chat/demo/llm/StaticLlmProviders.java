package com.chat.demo.llm;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.chat.demo.model.LlmProviderType;

/**
 * Proveedores definidos en application.properties (app.llm.*), armados al arrancar. Son el
 * fallback: lo que se carga desde el panel los reemplaza o los apaga (ver
 * {@link LlmProviderRefresher}).
 */
public class StaticLlmProviders {

    /** Configuración de properties de un proveedor, esté habilitado o no. */
    public static final class Defaults {
        private final LlmProviderType type;
        private final LlmProperties.Provider config;
        private final Integer chainIndex;

        public Defaults(LlmProviderType type, LlmProperties.Provider config, Integer chainIndex) {
            this.type = type;
            this.config = config;
            this.chainIndex = chainIndex;
        }

        public LlmProviderType getType() {
            return type;
        }

        /** Copia: se puede modificar sin afectar a la original. */
        public LlmProperties.Provider getConfig() {
            return config.copy();
        }

        /** Posición en app.llm.chain, o null si no está en la cadena. */
        public Integer getChainIndex() {
            return chainIndex;
        }
    }

    private final List<LlmProvider> enabled;
    private final Map<String, Defaults> defaults;

    public StaticLlmProviders(List<LlmProvider> enabled, Map<String, Defaults> defaults) {
        this.enabled = List.copyOf(enabled);
        this.defaults = Collections.unmodifiableMap(new LinkedHashMap<>(defaults));
    }

    /** Los habilitados en properties, en el orden de app.llm.chain. */
    public List<LlmProvider> enabled() {
        return enabled;
    }

    public Optional<LlmProvider> enabled(String id) {
        return enabled.stream().filter(p -> p.id().equals(id)).findFirst();
    }

    public Optional<Defaults> defaults(String id) {
        return Optional.ofNullable(defaults.get(id));
    }

    /** Ids configurados en properties (habilitados o no). */
    public Set<String> ids() {
        return defaults.keySet();
    }
}
