package com.chat.demo.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Panel de plataforma de Sistemas (/api/platform): habilita @Scheduled para el mantenimiento semanal de
 * la base (MaintenanceServiceImpl) y registra su configuración.
 */
@Configuration
@EnableScheduling
@EnableConfigurationProperties(MaintenanceProperties.class)
public class PlatformConfig {
}
