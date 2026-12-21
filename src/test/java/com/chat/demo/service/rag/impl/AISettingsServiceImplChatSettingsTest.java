package com.chat.demo.service.rag.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.chat.demo.dto.AISettingsRequest;
import com.chat.demo.exception.ResourceNotFoundException;
import com.chat.demo.guardrail.Guardrails;
import com.chat.demo.llm.LlmOptionsResolver;
import com.chat.demo.mapper.AISettingsMapper;
import com.chat.demo.model.AISettings;
import com.chat.demo.repository.AISettingsRepository;
import com.chat.demo.repository.AreaRepository;
import com.chat.demo.repository.OrganizationRepository;

/**
 * Configuración que usa el chat: la del área reemplaza a la de la organización, pero las
 * instrucciones del administrador de la organización se mantienen y las del área se suman.
 */
class AISettingsServiceImplChatSettingsTest {

	private static final Long ORG = 1L;
	private static final Long AREA = 3L;

	private final AISettingsRepository repository = mock(AISettingsRepository.class);
	private final AISettingsServiceImpl service = new AISettingsServiceImpl(repository, new AISettingsMapper(),
			mock(OrganizationRepository.class), mock(AreaRepository.class), mock(LlmOptionsResolver.class),
			mock(Guardrails.class));

	private static AISettings settings(String persona, String instructions) {
		return AISettings.builder().systemPrompt(persona).adminInstructions(instructions).active(true).build();
	}

	private void organizationLevel(AISettings s) {
		when(repository.findByOrganizationIdAndAreaIsNullAndActiveTrue(ORG)).thenReturn(Optional.ofNullable(s));
	}

	private void areaLevel(AISettings s) {
		when(repository.findByOrganizationIdAndAreaIdAndActiveTrue(ORG, AREA)).thenReturn(Optional.ofNullable(s));
	}

	@Test
	void areaWithoutInstructionsInheritsTheOrganizationOnes() {
		organizationLevel(settings("org", "Horario: 7 a 13."));
		areaLevel(settings("area", null));

		AISettingsRequest result = service.getChatSettings(ORG, AREA);

		assertThat(result.getSystemPrompt()).isEqualTo("area");
		assertThat(result.getAdminInstructions()).isEqualTo("Horario: 7 a 13.");
	}

	@Test
	void areaInstructionsAreAddedBelowTheOrganizationOnes() {
		organizationLevel(settings("org", "Horario: 7 a 13."));
		areaLevel(settings("area", "Derivar a Tránsito."));

		String instructions = service.getChatSettings(ORG, AREA).getAdminInstructions();

		assertThat(instructions).startsWith("Horario: 7 a 13.");
		assertThat(instructions).endsWith("Derivar a Tránsito.");
		assertThat(instructions.indexOf("Horario")).isLessThan(instructions.indexOf("Derivar"));
	}

	@Test
	void withoutAreaSettingsUsesTheOrganizationOnes() {
		organizationLevel(settings("org", "Horario: 7 a 13."));
		areaLevel(null);

		AISettingsRequest result = service.getChatSettings(ORG, AREA);

		assertThat(result.getSystemPrompt()).isEqualTo("org");
		assertThat(result.getAdminInstructions()).isEqualTo("Horario: 7 a 13.");
	}

	@Test
	void areaSettingsWithoutOrganizationSettingsKeepTheirOwnInstructions() {
		organizationLevel(null);
		areaLevel(settings("area", "Derivar a Tránsito."));

		assertThat(service.getChatSettings(ORG, AREA).getAdminInstructions()).isEqualTo("Derivar a Tránsito.");
	}

	@Test
	void noActiveSettingsIsNotFound() {
		organizationLevel(null);
		areaLevel(null);

		assertThatThrownBy(() -> service.getChatSettings(ORG, AREA)).isInstanceOf(ResourceNotFoundException.class);
	}
}
