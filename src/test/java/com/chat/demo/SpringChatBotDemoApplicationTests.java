package com.chat.demo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Levanta el contexto completo de Spring (incluye la validación de las queries derivadas
 * de los repositorios). Necesita Postgres con pgvector y las variables de entorno de la
 * aplicación (SPRING_DATASOURCE_*, JWT_SECRET, GROQ_API_KEY), por eso solo corre cuando
 * SPRING_DATASOURCE_URL está definida; sin base configurada se saltea en vez de fallar.
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "SPRING_DATASOURCE_URL", matches = ".+")
class SpringChatBotDemoApplicationTests {

	@Test
	void contextLoads() {
	}

}
