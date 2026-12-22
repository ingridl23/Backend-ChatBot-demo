package com.chat.demo.repository;

import com.chat.demo.dto.platform.StatsFilter;
import com.chat.demo.dto.platform.StatsPeriod;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

/**
 * Arma el WHERE de las consultas del panel con parámetros nombrados: solo agrega las condiciones
 * cuyo valor no es null. Las columnas son siempre literales del código, nunca datos del usuario.
 */
public final class SqlWhere {

    private final List<String> conditions = new ArrayList<>();
    private final MapSqlParameterSource params;

    public SqlWhere(MapSqlParameterSource params) {
        this.params = params;
    }

    public SqlWhere eq(String column, String param, Object value) {
        if (value != null) {
            conditions.add(column + " = :" + param);
            params.addValue(param, value);
        }
        return this;
    }

    /** column >= :fromTime AND column < :toTime (el mismo par de parámetros en todo el SQL). */
    public SqlWhere between(String column, LocalDateTime from, LocalDateTime toExclusive) {
        conditions.add(column + " >= :fromTime");
        conditions.add(column + " < :toTime");
        params.addValue("fromTime", from);
        params.addValue("toTime", toExclusive);
        return this;
    }

    public SqlWhere period(String column, StatsPeriod period) {
        return between(column, period.fromTime(), period.toTimeExclusive());
    }

    /** Organización, área y usuario del filtro sobre las columnas indicadas (null = no se filtra). */
    public SqlWhere scope(StatsFilter filter, String organizationColumn, String areaColumn, String userColumn) {
        eq(organizationColumn, "organizationId", filter.organizationId());
        eq(areaColumn, "areaId", filter.areaId());
        if (userColumn != null) {
            eq(userColumn, "userId", filter.userId());
        }
        return this;
    }

    public SqlWhere raw(String condition) {
        conditions.add(condition);
        return this;
    }

    public MapSqlParameterSource params() {
        return params;
    }

    /** " WHERE a AND b" o "" si no hay condiciones. */
    public String sql() {
        return conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions);
    }
}
