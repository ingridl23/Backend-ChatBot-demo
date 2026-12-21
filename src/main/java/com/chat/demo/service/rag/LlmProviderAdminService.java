package com.chat.demo.service.rag;

import com.chat.demo.dto.GuardrailSettingsRequest;
import com.chat.demo.dto.GuardrailSettingsResponse;
import com.chat.demo.dto.LlmProviderRequest;
import com.chat.demo.dto.LlmProviderResponse;
import com.chat.demo.dto.LlmProviderTestResponse;
import com.chat.demo.dto.LlmProvidersOverviewResponse;

/**
 * Administración de proveedores de LLM y de los guardrails desde el panel (SUPER_ADMIN).
 * Cada cambio se aplica en el momento, sin reiniciar (ver LlmProviderRefresher).
 */
public interface LlmProviderAdminService {

    LlmProvidersOverviewResponse overview();

    LlmProviderResponse findById(Long id);

    LlmProviderResponse create(LlmProviderRequest request);

    LlmProviderResponse update(Long id, LlmProviderRequest request);

    void delete(Long id);

    /** Prueba una configuración sin guardarla (combinada con la fila existente y properties). */
    LlmProviderTestResponse test(LlmProviderRequest request);

    /** Prueba lo guardado en una fila del panel. */
    LlmProviderTestResponse test(Long id);

    GuardrailSettingsResponse getGuardrails();

    GuardrailSettingsResponse updateGuardrails(GuardrailSettingsRequest request);
}
