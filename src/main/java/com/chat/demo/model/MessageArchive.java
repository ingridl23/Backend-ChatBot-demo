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
 * Copia de una fila de messages archivada junto con su conversación (ver ConversationArchive).
 * Guarda también el nombre del tipo de emisor (user/assistant) para no depender de sender_types.
 */
@Entity
@Table(name = "messages_archive")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class MessageArchive {

    // Mismo id que tenía en messages (no se genera).
    @Id
    private Long id;

    @Column(name = "conversation_id")
    private Long conversationId;

    @Column(name = "user_id")
    private Long userId;

    private String title;

    private Boolean status;

    @Column(columnDefinition = "TEXT")
    private String content;

    @Column(columnDefinition = "TEXT")
    private String metadata;

    @Column(name = "sender_type_id")
    private Long senderTypeId;

    @Column(length = 50)
    private String senderType;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    private LocalDateTime archivedAt;
}
