package com.chat.demo.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import com.chat.demo.guardrail.GuardrailProperties;
import com.chat.demo.guardrail.ModerationProperties;

/**
 * Registra app.rag.* (retrieval), app.guardrails.* (capa de seguridad del chat) y
 * app.guardrails.moderation.* (moderación de respuestas).
 */
@Configuration
@EnableConfigurationProperties({ RagProperties.class, GuardrailProperties.class, ModerationProperties.class })
public class RagConfig {
}
