package com.chat.demo.dto.platform;

import java.util.List;

import lombok.Builder;
import lombok.Getter;

/** Tamaño de la base y de cada tabla del esquema de la aplicación. */
@Getter
@Builder
public class DatabaseStatsResponse {

    private String database;
    private long databaseBytes;
    private String databaseSize;
    /** true si rows es un count(*) exacto; false si es la estimación de Postgres (n_live_tup). */
    private boolean exactRowCounts;

    private List<Table> tables;

    @Getter
    @Builder
    public static class Table {
        private String name;
        private long rows;
        private long totalBytes;
        private long tableBytes;
        private long indexBytes;
        private String totalSize;
        private Long deadRows;
    }
}
