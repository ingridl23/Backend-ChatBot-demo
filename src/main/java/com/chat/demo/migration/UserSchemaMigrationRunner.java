package com.chat.demo.migration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;

/**
 * Ajustes de la tabla users que ddl-auto=update no hace (solo agrega columnas y tablas;
 * nunca quita NOT NULL ni constraints). Equivale a la parte de la V2 de Municipalidad
 * (login con Google, 2FA, recuperación de contraseña) que Hibernate no cubre:
 * <ul>
 *   <li>password pasa a ser opcional: quien entra con Google no tiene contraseña local.</li>
 *   <li>enabled NULL se trataba como deshabilitado (Boolean.TRUE.equals): se deja en false.</li>
 *   <li>Se borra el UNIQUE sobre last_name que venía del código original (dos personas pueden
 *       tener el mismo apellido).</li>
 * </ul>
 * Las columnas nuevas (account_non_locked, auth_provider, two_factor_enabled...) las agrega
 * Hibernate con su DEFAULT (@ColumnDefault en User), así que no fallan con usuarios cargados.
 * Idempotente; corre en todos los perfiles (no hay Flyway/Liquibase en el proyecto) y antes
 * que el resto de los runners.
 */
@Component
@Order(0)
@RequiredArgsConstructor
public class UserSchemaMigrationRunner implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(UserSchemaMigrationRunner.class);

    // Nombre que Hibernate le dio al UNIQUE de users.last_name.
    static final String LAST_NAME_UNIQUE_CONSTRAINT = "ukpj3y4igathwftoye797s340dn";

    private final JdbcTemplate jdbcTemplate;

    @Override
    public void run(String... args) {
        jdbcTemplate.execute("ALTER TABLE users ALTER COLUMN password DROP NOT NULL");

        int disabled = jdbcTemplate.update("UPDATE users SET enabled = false WHERE enabled IS NULL");
        if (disabled > 0) {
            log.info("users: {} usuario(s) con enabled NULL quedaron deshabilitados (false)", disabled);
        }

        jdbcTemplate.execute("ALTER TABLE users DROP CONSTRAINT IF EXISTS " + LAST_NAME_UNIQUE_CONSTRAINT);
    }
}
