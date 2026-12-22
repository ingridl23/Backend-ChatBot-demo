package com.chat.demo.model;

/** Estado de una corrida de mantenimiento (maintenance_runs.status). */
public enum MaintenanceStatus {
    RUNNING,
    /** Todos los pasos terminaron bien. */
    SUCCESS,
    /** Métricas, archivo y limpieza bien; falló el VACUUM ANALYZE. */
    PARTIAL,
    FAILED
}
