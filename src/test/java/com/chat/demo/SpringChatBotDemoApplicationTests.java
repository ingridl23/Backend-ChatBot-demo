package com.chat.demo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Levanta el contexto completo de Spring: valida el wiring de beans, las queries derivadas de
 * los repositorios y las migraciones de Flyway contra una base real. Por eso solo corre si está
 * definida SPRING_DATASOURCE_URL (además necesita las demás variables de entorno requeridas,
 * como JWT_SECRET y GROQ_API_KEY); sin base se saltea en lugar de fallar.
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "SPRING_DATASOURCE_URL", matches = ".+")
class SpringChatBotDemoApplicationTests {

	@Test
	void contextLoads() {
	}

}
