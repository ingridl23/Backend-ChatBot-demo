package com.chat.demo.controller.rag;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.chat.demo.dto.GuardrailSettingsRequest;
import com.chat.demo.dto.GuardrailSettingsResponse;
import com.chat.demo.dto.LlmProviderRequest;
import com.chat.demo.dto.LlmProviderResponse;
import com.chat.demo.dto.LlmProviderTestResponse;
import com.chat.demo.dto.LlmProvidersOverviewResponse;
import com.chat.demo.service.rag.LlmProviderAdminService;

import lombok.RequiredArgsConstructor;

/**
 * Proveedores de LLM y guardrails administrados desde el panel. Solo SUPER_ADMIN.
 * Globales (no dependen de la organización). Los cambios se aplican en el momento.
 */
@RestController
@RequestMapping("/api/llm-providers")
@RequiredArgsConstructor
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class LlmProviderController {

    private final LlmProviderAdminService service;

    // Cadena activa, filas del panel y si el servidor puede guardar keys.
    @GetMapping
    public LlmProvidersOverviewResponse overview() {
        return service.overview();
    }

    @GetMapping("/{id}")
    public LlmProviderResponse findById(@PathVariable Long id) {
        return service.findById(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public LlmProviderResponse create(@RequestBody LlmProviderRequest request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    public LlmProviderResponse update(@PathVariable Long id, @RequestBody LlmProviderRequest request) {
        return service.update(id, request);
    }

    // Borrar la fila vuelve a dejar el proveedor como dice application.properties.
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        service.delete(id);
    }

    // Prueba una configuración sin guardarla (para validar una key antes de activarla).
    @PostMapping("/test")
    public LlmProviderTestResponse test(@RequestBody LlmProviderRequest request) {
        return service.test(request);
    }

    // Prueba lo que está guardado en una fila del panel.
    @PostMapping("/{id}/test")
    public LlmProviderTestResponse testSaved(@PathVariable Long id) {
        return service.test(id);
    }

    @GetMapping("/guardrails")
    public GuardrailSettingsResponse getGuardrails() {
        return service.getGuardrails();
    }

    @PutMapping("/guardrails")
    public GuardrailSettingsResponse updateGuardrails(@RequestBody GuardrailSettingsRequest request) {
        return service.updateGuardrails(request);
    }
}
