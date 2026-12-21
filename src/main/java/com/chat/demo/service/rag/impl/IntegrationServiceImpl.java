package com.chat.demo.service.rag.impl;

import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.stereotype.Service;

import com.chat.demo.dto.IntegrationRequest;
import com.chat.demo.model.Integration;
import com.chat.demo.model.IntegrationType;
import com.chat.demo.repository.IntegrationRepository;
import com.chat.demo.repository.IntegrationTypeRepository;
import com.chat.demo.security.CurrentUserProvider;
import com.chat.demo.service.rag.IntegrationService;
import lombok.RequiredArgsConstructor;
import com.chat.demo.exception.ResourceNotFoundException;

/**
 * Las integraciones (con sus API keys) quedan acotadas a la organización del usuario
 * autenticado; el organizationId del body se ignora.
 */
@Service
@RequiredArgsConstructor
public class IntegrationServiceImpl implements IntegrationService {

    private final IntegrationRepository integraRepo;
    private final IntegrationTypeRepository typeRepo;
    private final com.chat.demo.mapper.IntegrationMapper mapper;
    private final CurrentUserProvider currentUserProvider;

    private Integration loadOwned(Long id) {
        return integraRepo.findByIdAndOrganizationId(id, currentUserProvider.organizationId())
                .orElseThrow(() -> new ResourceNotFoundException("Integration not found: " + id));
    }

    private IntegrationType resolveType(Long typeId) {
        return typeRepo.findById(typeId)
                .orElseThrow(() -> new ResourceNotFoundException("Integration type not found"));
    }

    @Override
    public IntegrationRequest save(IntegrationRequest integration) {
        Integration entity = mapper.toEntity(integration);
        entity.setOrganization(currentUserProvider.requireUser().getOrganization());
        if (integration.getTypeId() != null) {
            entity.setType(resolveType(integration.getTypeId()));
        }
        entity.setCreatedAt(LocalDateTime.now());
        entity.setUpdatedAt(LocalDateTime.now());
        Integration saved = integraRepo.save(entity);
        return mapper.toResponse(saved);
    }

    @Override
    public IntegrationRequest update(Long id, IntegrationRequest integration) {
        Integration existing = loadOwned(id);

        existing.setName(integration.getName());
        existing.setBaseUrl(integration.getBaseUrl());
        existing.setApiKey(integration.getApyKey());
        existing.setIsActive(integration.getIsActive());
        existing.setUpdatedAt(LocalDateTime.now());

        if (integration.getTypeId() != null) {
            existing.setType(resolveType(integration.getTypeId()));
        }

        return mapper.toResponse(integraRepo.save(existing));
    }

    @Override
    public Optional<IntegrationRequest> findById(Long id) {
        return integraRepo.findByIdAndOrganizationId(id, currentUserProvider.organizationId())
                .map(mapper::toResponse);
    }

    @Override
    public Optional<IntegrationRequest> findByName(String name) {
        return integraRepo.findFirstByNameAndOrganizationId(name, currentUserProvider.organizationId())
                .map(mapper::toResponse);
    }

    @Override
    public Optional<IntegrationRequest> findByOrganization(Long organizationId) {
        currentUserProvider.assertSameOrganization(organizationId);
        return integraRepo.findByOrganizationId(organizationId).stream()
                .findFirst()
                .map(mapper::toResponse);
    }

    @Override
    public void deactivate(Long id) {
        Integration integration = loadOwned(id);
        integration.setIsActive(false);
        integration.setUpdatedAt(LocalDateTime.now());
        integraRepo.save(integration);
    }

    @Override
    public void delete(Long id) {
        integraRepo.delete(loadOwned(id));
    }
}
