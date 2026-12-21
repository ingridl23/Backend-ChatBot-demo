package com.chat.demo.mapper;

import org.springframework.stereotype.Component;
import com.chat.demo.dto.AISettingsRequest;
import com.chat.demo.model.AISettings;



@Component
public class AISettingsMapper {

    public AISettings toEntity(AISettingsRequest dto) {

        return AISettings.builder()
                .modelName(blankToNull(dto.getModelName()))
                .temperature(dto.getTemperature())
                .systemPrompt(dto.getSystemPrompt())
                .adminInstructions(blankToNull(dto.getAdminInstructions()))
                .maxTokens(dto.getMaxTokens())
                .provider(blankToNull(dto.getProvider()))
                .active(dto.getActive())
                .build();
    }

    // Proveedor/modelo vacíos se guardan como null: "usar la cadena y el modelo por defecto".
    public static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    public AISettingsRequest toResponse(AISettings entity) {

        AISettingsRequest dto = new AISettingsRequest();

        dto.setModelName(entity.getModelName());
        dto.setTemperature(entity.getTemperature());
        dto.setSystemPrompt(entity.getSystemPrompt());
        dto.setAdminInstructions(entity.getAdminInstructions());
        dto.setMaxTokens(entity.getMaxTokens());
        dto.setProvider(entity.getProvider());
        dto.setActive(entity.getActive());

        if (entity.getOrganization() != null) {
            dto.setOrganizationId(entity.getOrganization().getId());
        }
        if (entity.getArea() != null) {
            dto.setAreaId(entity.getArea().getId());
        }

        return dto;
    }
}
