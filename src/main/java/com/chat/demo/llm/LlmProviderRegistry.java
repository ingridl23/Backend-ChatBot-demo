package com.chat.demo.llm;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Proveedores habilitados, en orden de prioridad (el primero es el principal).
 *
 * {@link #chainFor(String)} devuelve el orden en que se deben intentar los proveedores
 * para una organización: primero el que eligió en AISettings.provider (si existe y está
 * habilitado) y después el resto de la cadena. {@link LlmExecutor} los recorre en ese orden
 * cuando uno falla.
 * <p>
 * Al arrancar tiene los de application.properties; {@link LlmProviderRefresher} los combina
 * con los cargados desde el panel y llama a {@link #replace}. Cada lectura usa una foto
 * inmutable, así que un chat en curso nunca ve un cambio a medias.
 */
public class LlmProviderRegistry {

    private volatile Map<String, LlmProvider> providersInOrder;

    public LlmProviderRegistry(List<LlmProvider> providersInOrder) {
        this.providersInOrder = toMap(providersInOrder);
    }

    /**
     * Reemplaza los proveedores. Si la lista está vacía lanza IllegalStateException y deja
     * los que había: el chat nunca queda sin proveedores por un cambio del panel.
     */
    public void replace(List<LlmProvider> providersInOrder) {
        this.providersInOrder = toMap(providersInOrder);
    }

    private static Map<String, LlmProvider> toMap(List<LlmProvider> providers) {
        if (providers.isEmpty()) {
            throw new IllegalStateException("No LLM provider enabled: check app.llm.chain, app.llm.providers.*.enabled "
                    + "and the providers configured in the panel");
        }
        Map<String, LlmProvider> map = new LinkedHashMap<>();
        providers.forEach(p -> map.put(p.id(), p));
        return Collections.unmodifiableMap(map);
    }

    public static String normalizeId(String id) {
        return id == null ? null : id.trim().toLowerCase(Locale.ROOT);
    }

    public Optional<LlmProvider> find(String id) {
        String key = normalizeId(id);
        return key == null || key.isEmpty() ? Optional.empty() : Optional.ofNullable(providersInOrder.get(key));
    }

    public LlmProvider primary() {
        return providersInOrder.values().iterator().next();
    }

    public Set<String> ids() {
        return providersInOrder.keySet();
    }

    /** Los proveedores actuales, en orden. */
    public List<LlmProvider> providers() {
        return List.copyOf(providersInOrder.values());
    }

    /** Orden de intento para una organización: su proveedor preferido primero (si es válido). */
    public List<LlmProvider> chainFor(String preferredId) {
        Map<String, LlmProvider> snapshot = providersInOrder;
        List<LlmProvider> chain = new ArrayList<>(snapshot.values());
        String key = normalizeId(preferredId);
        LlmProvider preferred = key == null ? null : snapshot.get(key);
        if (preferred != null) {
            chain.remove(preferred);
            chain.add(0, preferred);
        }
        return chain;
    }
}
