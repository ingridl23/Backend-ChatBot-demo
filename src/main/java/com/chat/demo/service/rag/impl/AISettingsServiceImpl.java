package com.chat.demo.service.rag.impl;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

import com.chat.demo.dto.AISettingsRequest;
import com.chat.demo.mapper.AISettingsMapper;
import com.chat.demo.model.AISettings;
import com.chat.demo.model.Area;
import com.chat.demo.model.Organization;

import com.chat.demo.repository.AISettingsRepository;
import com.chat.demo.repository.AreaRepository;
import com.chat.demo.repository.OrganizationRepository;
import com.chat.demo.service.rag.AISettingsService;
import lombok.RequiredArgsConstructor;
import com.chat.demo.exception.ResourceNotFoundException;
import com.chat.demo.exception.BadRequestException;
import com.chat.demo.llm.LlmOptionsResolver;
import com.chat.demo.guardrail.Guardrails;

@Service
@RequiredArgsConstructor
public class AISettingsServiceImpl implements AISettingsService{

	private final AISettingsRepository aiSettingsRepository;
	private final AISettingsMapper mapper;
	private final OrganizationRepository organizationRepository;
	private final AreaRepository areaRepository;
	private final LlmOptionsResolver llmOptionsResolver;
	private final Guardrails guardrails;

	private Area resolveArea(Long areaId, Long organizationId) {
		if (areaId == null) {
			return null;
		}
		Area area = areaRepository.findById(areaId)
				.orElseThrow(() -> new ResourceNotFoundException("Area not found"));
		if (!area.getOrganization().getId().equals(organizationId)) {
			throw new BadRequestException("Area does not belong to the specified organization");
		}
		return area;
	}

	// Solo puede haber una config activa por combinación organización+área: si se crea
	// una nueva activa, se desactiva la anterior para esa misma área (o el default de la
	// organización si area == null), así el front puede llamar a save() repetidamente
	// sin generar duplicados que rompan getActiveSettings().
	private void deactivatePreviousActive(Long organizationId, Area area, Long excludeId) {
		Optional<AISettings> previous = area == null
				? aiSettingsRepository.findByOrganizationIdAndAreaIsNullAndActiveTrue(organizationId)
				: aiSettingsRepository.findByOrganizationIdAndAreaIdAndActiveTrue(organizationId, area.getId());

		previous.filter(existing -> !existing.getId().equals(excludeId))
				.ifPresent(existing -> {
					existing.setActive(false);
					aiSettingsRepository.save(existing);
				});
	}

	@Override
	public AISettingsRequest save(AISettingsRequest settings) {
		// Modelo permitido, temperature y maxTokens en rango (400 si no).
		llmOptionsResolver.validate(settings);
		// La personalidad no puede anular las reglas de seguridad de la plataforma (400). En el
		// chat, igual queda debajo de esas reglas (Guardrails.systemPrompt).
		guardrails.validatePersona(settings.getSystemPrompt());
		guardrails.validateInstructions(settings.getAdminInstructions());

		Organization organization = organizationRepository.findById(settings.getOrganizationId())
				.orElseThrow(() -> new ResourceNotFoundException("Organization not found"));
		Area area = resolveArea(settings.getAreaId(), organization.getId());

		if (Boolean.TRUE.equals(settings.getActive())) {
			deactivatePreviousActive(organization.getId(), area, null);
		}

	       AISettings entity =
	                mapper.toEntity(settings);

	        entity.setOrganization(organization);
	        entity.setArea(area);
	        entity.setCreatedAt(LocalDateTime.now());
	        entity.setUpdatedAt(LocalDateTime.now());

	        AISettings saved =
	                aiSettingsRepository.save(entity);

	        return mapper.toResponse(saved);
	}

	@Override
	public AISettingsRequest update(Long id, AISettingsRequest settings) {
		llmOptionsResolver.validate(settings);
		guardrails.validatePersona(settings.getSystemPrompt());
		guardrails.validateInstructions(settings.getAdminInstructions());

		AISettings entity = aiSettingsRepository.findById(id)
		        .orElseThrow(() ->
		                new ResourceNotFoundException("AI settings not found"));

		entity.setModelName(AISettingsMapper.blankToNull(settings.getModelName()));
		entity.setProvider(AISettingsMapper.blankToNull(settings.getProvider()));
		entity.setTemperature(settings.getTemperature());
		entity.setSystemPrompt(settings.getSystemPrompt());
		entity.setAdminInstructions(AISettingsMapper.blankToNull(settings.getAdminInstructions()));
		entity.setMaxTokens(settings.getMaxTokens());
		entity.setArea(resolveArea(settings.getAreaId(), entity.getOrganization().getId()));

		if (Boolean.TRUE.equals(settings.getActive())) {
			deactivatePreviousActive(entity.getOrganization().getId(), entity.getArea(), entity.getId());
		}
		entity.setActive(settings.getActive());
		entity.setUpdatedAt(LocalDateTime.now());

		   AISettings saved =
	                aiSettingsRepository.save(entity);

	        return mapper.toResponse(saved);
	}

	@Override
	public Optional<AISettingsRequest> findById(Long id) {
		
		
		   return aiSettingsRepository.findById(id)
		            .map(mapper::toResponse);
	}

	@Override
	public Optional<AISettingsRequest> findByOrganizationId(Long organizationId) {
	    List<AISettings> settings =
	            aiSettingsRepository.findByOrganizationId(organizationId);

	    return settings.stream()
	            .findFirst()
	            .map(mapper::toResponse);
	}

	@Override
	public AISettingsRequest getActiveSettings(Long organizationId) {
		return getActiveSettings(organizationId, null);
	}

	@Override
	public AISettingsRequest getActiveSettings(Long organizationId, Long areaId) {
		Optional<AISettings> entity = Optional.empty();

		if (areaId != null) {
			entity = aiSettingsRepository.findByOrganizationIdAndAreaIdAndActiveTrue(organizationId, areaId);
		}
		if (entity.isEmpty()) {
			entity = aiSettingsRepository.findByOrganizationIdAndAreaIsNullAndActiveTrue(organizationId);
		}

		return entity.map(mapper::toResponse)
				.orElseThrow(() -> new ResourceNotFoundException("Active AI settings not found"));
	}
	
	@Override
	public AISettingsRequest getChatSettings(Long organizationId, Long areaId) {
		Optional<AISettings> organizationLevel =
				aiSettingsRepository.findByOrganizationIdAndAreaIsNullAndActiveTrue(organizationId);
		Optional<AISettings> areaLevel = areaId == null
				? Optional.empty()
				: aiSettingsRepository.findByOrganizationIdAndAreaIdAndActiveTrue(organizationId, areaId);

		AISettings base = areaLevel.or(() -> organizationLevel)
				.orElseThrow(() -> new ResourceNotFoundException("Active AI settings not found"));
		AISettingsRequest result = mapper.toResponse(base);
		if (areaLevel.isPresent()) {
			result.setAdminInstructions(joinInstructions(
					organizationLevel.map(AISettings::getAdminInstructions).orElse(null),
					areaLevel.get().getAdminInstructions()));
		}
		return result;
	}

	// Instrucciones de la organización primero y las del área debajo; cualquiera puede faltar.
	static String joinInstructions(String organization, String area) {
		boolean hasOrganization = organization != null && !organization.isBlank();
		boolean hasArea = area != null && !area.isBlank();
		if (hasOrganization && hasArea) {
			return organization.strip() + "\n\nPropias del área:\n" + area.strip();
		}
		return hasOrganization ? organization.strip() : hasArea ? area.strip() : null;
	}

	@Override
	public void deactivateAllByOrganization(Long organizationId) {
		   List<AISettings> settingsList =
	                aiSettingsRepository.findByOrganizationId(organizationId);

	        settingsList.forEach(setting -> setting.setActive(false));

	        aiSettingsRepository.saveAll(settingsList);
		
	}

	@Override
	public void delete(Long id) {
		 aiSettingsRepository.deleteById(id);
		
	}

	@Override
	public List<AISettingsRequest> getActiveSettingsAll() {
		return aiSettingsRepository.findAllByActiveTrue()
		        .stream()
		        .map(mapper::toResponse)
		        .toList();
	}

	@Override
	public Optional<AISettingsRequest> findByModelName(String modelName) {
		return aiSettingsRepository.findByModelName(modelName)
		        .map(mapper::toResponse);
	}

}
