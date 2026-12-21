package com.chat.demo.model;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "ai_settings")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AISettings {

	@Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    
    private String modelName;
    
    @ManyToOne
    @JoinColumn(name = "organization_id")
    private Organization organization;

    // Nulo = configuración por defecto de toda la organización.
    // Si se especifica, esta configuración solo aplica a esa área (tono/saludo distinto por área).
    @ManyToOne
    @JoinColumn(name = "area_id")
    private Area area;

    private Double temperature;
    
    @Column(columnDefinition = "TEXT")
    private String systemPrompt;

    // Información y criterios de la organización para responder. Opcional.
    @Column(columnDefinition = "TEXT")
    private String adminInstructions;

    private Integer maxTokens;
    
    private String provider;
    
    private Boolean active;
    
    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
    
    
}
