package com.chat.demo.service.rag;
import java.util.List;
import java.util.Optional;

import com.chat.demo.model.QueryLog;
import com.chat.demo.model.QueryOutcome;

public interface QueryLogService {

    QueryLog save(QueryLog queryLog);

    Optional<QueryLog> findById(Long id);

    List<QueryLog> findByUser(Long userId);

    List<QueryLog> findByOrganization(Long organizationId);

    List<QueryLog> findFailedQueries();

    void delete(Long id);

    /**
     * Registra una consulta al chat. Nunca lanza excepción: si falla la escritura queda un
     * warning en el log y la respuesta al usuario sigue igual.
     */
    void record(Entry entry);

    /** Datos de una consulta al chat; ids sueltos (organización, área y usuario del token). */
    record Entry(Long organizationId, Long areaId, Long userId, Long conversationId, String question,
                 QueryOutcome outcome, String provider, String model, Integer promptTokens,
                 Integer completionTokens, int chunksFound, long responseTimeMs) {
    }

}
