package com.chat.demo.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.chat.demo.model.ConversationArchive;

// Las filas se copian y se borran con SQL (MaintenanceRepository); acá queda lo simple, como count().
public interface ConversationArchiveRepository extends JpaRepository<ConversationArchive, Long> {
}
