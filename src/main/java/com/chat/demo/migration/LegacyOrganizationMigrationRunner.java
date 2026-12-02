package com.chat.demo.migration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;

/**
 * Hasta el commit 1f14143, FaqServiceImpl.save() e IntegrationServiceImpl.save() no
 * asignaban organización, así que esas filas quedaron con organization_id NULL y, con el
 * aislamiento por organización, nadie puede accederlas. No hay forma de deducir a qué
 * organización pertenecían: se asignan a la organización 1 (la del seed inicial).
 * Idempotente: solo toca filas con organization_id NULL y no hace nada si la
 * organización 1 no existe.
 */
@Component
@RequiredArgsConstructor
public class LegacyOrganizationMigrationRunner implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(LegacyOrganizationMigrationRunner.class);

    static final long DEFAULT_ORGANIZATION_ID = 1L;

    private final JdbcTemplate jdbcTemplate;

    @Override
    public void run(String... args) {
        Boolean organizationExists = jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM organizations WHERE id = ?)", Boolean.class,
                DEFAULT_ORGANIZATION_ID);
        if (!Boolean.TRUE.equals(organizationExists)) {
            return;
        }

        int faqs = assignOrphans("faqs");
        int integrations = assignOrphans("integrations");

        if (faqs > 0 || integrations > 0) {
            log.info("Datos sin organización asignados a la organización {}: {} FAQ(s), {} integración(es)",
                    DEFAULT_ORGANIZATION_ID, faqs, integrations);
        }
    }

    private int assignOrphans(String table) {
        Boolean tableExists = jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM information_schema.tables WHERE table_name = ?)",
                Boolean.class, table);
        if (!Boolean.TRUE.equals(tableExists)) {
            return 0;
        }
        return jdbcTemplate.update(
                "UPDATE " + table + " SET organization_id = ? WHERE organization_id IS NULL",
                DEFAULT_ORGANIZATION_ID);
    }
}
