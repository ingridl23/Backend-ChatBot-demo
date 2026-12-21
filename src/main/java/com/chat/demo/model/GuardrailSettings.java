package com.chat.demo.model;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Proveedor y modelo de los guardrails elegidos desde el panel. Una sola fila, con
 * {@link #SINGLETON_ID}. Un campo null = rige application.properties.
 */
@Entity
@Table(name = "guardrail_settings")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class GuardrailSettings {

    public static final Long SINGLETON_ID = 1L;

    @Id
    private Long id;

    @Column(length = 50)
    private String promptGuardProvider;

    @Column(length = 150)
    private String promptGuardModel;

    @Column(length = 50)
    private String moderationProvider;

    @Column(length = 150)
    private String moderationModel;

    private LocalDateTime updatedAt;
}
