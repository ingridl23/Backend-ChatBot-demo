package com.chat.demo.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.chat.demo.model.GuardrailSettings;

public interface GuardrailSettingsRepository extends JpaRepository<GuardrailSettings, Long> {
}
