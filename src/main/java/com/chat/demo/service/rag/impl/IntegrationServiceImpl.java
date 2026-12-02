package com.chat.demo.service.rag.impl;

import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.stereotype.Service;

import com.chat.demo.dto.IntegrationRequest;
import com.chat.demo.model.Integration;
import com.chat.demo.model.IntegrationType;
import com.chat.demo.model.Organization;
import com.chat.demo.repository.IntegrationRepository;
import com.chat.demo.repository.IntegrationTypeRepository;
import com.chat.demo.repository.OrganizationRepository;
import com.chat.demo.service.rag.IntegrationService;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class IntegrationServiceImpl implements IntegrationService {

    private final IntegrationRepository integraRepo;
    private final IntegrationTypeRepository typeRepo;
    private final OrganizationRepository organizationRepository;
    private final com.chat.demo.mapper.IntegrationMapper mapper;

    @Override
    public IntegrationRequest save(IntegrationRequest integration) {
        Integration entity = mapper.toEntity(integration);

        // El mapper no asigna organización ni tipo: se resuelven acá. El controller ya
        // fijó organizationId con el del usuario autenticado.
        Organization organization = organizationRepository.findById(integration.getOrganizationId())
                .orElseThrow(() -> new RuntimeException("Organization not found"));
        entity.setOrganization(organization);
        if (integration.getTypeId() != null) {
            IntegrationType type = typeRepo.findById(integration.getTypeId())
                    .orElseThrow(() -> new RuntimeException("Integration type not found"));
            entity.setType(type);
        }

        entity.setCreatedAt(LocalDateTime.now());
        entity.setUpdatedAt(LocalDateTime.now());
        Integration saved = integraRepo.save(entity);
        return mapper.toResponse(saved);
    }

    @Override
    public IntegrationRequest update(Long id, IntegrationRequest integration) {
        Integration existing = integraRepo.findById(id)
                .orElseThrow(() -> new RuntimeException("Integration not found"));

        existing.setName(integration.getName());
        existing.setBaseUrl(integration.getBaseUrl());
        existing.setApiKey(integration.getApyKey());
        existing.setIsActive(integration.getIsActive());
        existing.setUpdatedAt(LocalDateTime.now());

        if (integration.getTypeId() != null) {
            IntegrationType type = typeRepo.findById(integration.getTypeId())
                    .orElseThrow(() -> new RuntimeException("Integration type not found"));
            existing.setType(type);
        }

        return mapper.toResponse(integraRepo.save(existing));
    }

    @Override
    public Optional<IntegrationRequest> findById(Long id) {
        return integraRepo.findById(id).map(mapper::toResponse);
    }

    @Override
    public Optional<IntegrationRequest> findByName(String name, Long organizationId) {
        return integraRepo.findFirstByNameAndOrganizationId(name, organizationId).map(mapper::toResponse);
    }

    @Override
    public Optional<IntegrationRequest> findByOrganization(Long organizationId) {
        return integraRepo.findByOrganizationId(organizationId).stream()
                .findFirst()
                .map(mapper::toResponse);
    }

    @Override
    public boolean belongsToOrganization(Long id, Long organizationId) {
        return integraRepo.existsByIdAndOrganizationId(id, organizationId);
    }

    @Override
    public void deactivate(Long id) {
        Integration integration = integraRepo.findById(id)
                .orElseThrow(() -> new RuntimeException("Integration not found: " + id));
        integration.setIsActive(false);
        integration.setUpdatedAt(LocalDateTime.now());
        integraRepo.save(integration);
    }

    @Override
    public void delete(Long id) {
        integraRepo.deleteById(id);
    }
}
