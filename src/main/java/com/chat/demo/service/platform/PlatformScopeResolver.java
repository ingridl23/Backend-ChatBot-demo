package com.chat.demo.service.platform;

import com.chat.demo.dto.platform.StatsFilter;
import com.chat.demo.dto.platform.StatsPeriod;

import java.time.LocalDate;
import java.util.Objects;

import org.springframework.stereotype.Component;

import com.chat.demo.dto.platform.StatsQuery;
import com.chat.demo.exception.BadRequestException;
import com.chat.demo.exception.ResourceNotFoundException;
import com.chat.demo.model.Area;
import com.chat.demo.repository.AreaRepository;
import com.chat.demo.repository.OrganizationRepository;
import com.chat.demo.repository.UserRepository;

import lombok.RequiredArgsConstructor;

/**
 * Valida los filtros del panel (la organización, el área y el usuario existen y son coherentes
 * entre sí) y resuelve el período. Un filtro incoherente responde 400 en lugar de devolver
 * estadísticas vacías que parezcan reales.
 */
@Component
@RequiredArgsConstructor
public class PlatformScopeResolver {

    /** Período por defecto de estadísticas y exportaciones. */
    public static final int DEFAULT_DAYS = 30;
    /** Máximo de las estadísticas (serie diaria). */
    public static final int MAX_STATS_DAYS = 366;
    /**
     * Máximo de las exportaciones de conversaciones y mensajes: el mantenimiento borra el archivo
     * de más de un año (app.maintenance.archive-retention-days), así que un rango mayor no trae
     * más filas.
     */
    public static final int MAX_EXPORT_DAYS = 366;
    /**
     * Máximo de la exportación de métricas diarias (unos 10 años): conversation_metrics no se
     * borra nunca y el CSV se escribe fila por fila, así que se pueden bajar varios años.
     */
    public static final int MAX_METRICS_EXPORT_DAYS = 3660;

    private final OrganizationRepository organizationRepository;
    private final AreaRepository areaRepository;
    private final UserRepository userRepository;

    public StatsFilter resolve(StatsQuery query, int maxDays) {
        StatsPeriod period = StatsPeriod.resolve(query.getDays(), query.getFrom(), query.getTo(), LocalDate.now(),
                DEFAULT_DAYS, maxDays);
        return new StatsFilter(query.getOrganizationId(), query.getAreaId(), query.getUserId(), period);
    }

    /** Valida que la organización y el área existan y que el área y el usuario sean de la organización. */
    public void validate(Long organizationId, Long areaId, Long userId) {
        if (organizationId != null && !organizationRepository.existsById(organizationId)) {
            throw new ResourceNotFoundException("Organization not found");
        }
        if (areaId != null) {
            Area area = areaRepository.findById(areaId)
                    .orElseThrow(() -> new ResourceNotFoundException("Area not found"));
            Long areaOrganization = area.getOrganization() != null ? area.getOrganization().getId() : null;
            if (organizationId != null && !Objects.equals(organizationId, areaOrganization)) {
                throw new BadRequestException("The area does not belong to the organization");
            }
        }
        // El usuario no se exige: puede haberse borrado después de archivar sus conversaciones, y
        // su área actual puede no ser la que tenía al preguntar (query_logs guarda la de entonces).
        if (userId != null && organizationId != null) {
            userRepository.findById(userId).ifPresent(user -> {
                Long userOrganization = user.getOrganization() != null ? user.getOrganization().getId() : null;
                if (!Objects.equals(organizationId, userOrganization)) {
                    throw new BadRequestException("The user does not belong to the organization");
                }
            });
        }
    }

    public StatsFilter resolveAndValidate(StatsQuery query, int maxDays) {
        validate(query.getOrganizationId(), query.getAreaId(), query.getUserId());
        return resolve(query, maxDays);
    }
}
