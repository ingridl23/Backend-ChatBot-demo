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
 * Copia de una fila de conversations que el mantenimiento sacó de la tabla activa
 * (MaintenanceService). Mismas columnas y mismo id que el original, sin FKs (el usuario puede
 * borrarse después) y con la organización y el área del usuario al momento de archivar, para
 * poder filtrar las exportaciones aunque el usuario ya no exista. Las filas se insertan y se
 * borran con SQL (JdbcTemplate); la entidad existe para que ddl-auto=update cree la tabla.
 */
@Entity
@Table(name = "conversations_archive")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ConversationArchive {

    // Mismo id que tenía en conversations (no se genera).
    @Id
    private Long id;

    private String title;

    private Boolean status;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    @Column(name = "user_id")
    private Long userId;

    @Column(name = "organization_id")
    private Long organizationId;

    @Column(name = "area_id")
    private Long areaId;

    private LocalDateTime archivedAt;
}
