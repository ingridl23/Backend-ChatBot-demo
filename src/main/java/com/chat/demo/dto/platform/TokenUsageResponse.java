package com.chat.demo.dto.platform;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import lombok.Builder;
import lombok.Getter;

/**
 * Tokens por proveedor y modelo (query_logs). Solo hay datos desde que el chat registra las
 * consultas (trackedSince); una consulta sin tokens es una cuyo proveedor no los informó.
 */
@Getter
@Builder
public class TokenUsageResponse {

    private LocalDate from;
    private LocalDate to;
    private LocalDateTime trackedSince;

    private long queries;
    private long promptTokens;
    private long completionTokens;
    private long totalTokens;

    private List<Provider> providers;
    private List<Day> daily;

    @Getter
    @Builder
    public static class Provider {
        private String provider;
        private String model;
        private long queries;
        private long queriesWithUsage;
        private long promptTokens;
        private long completionTokens;
        private long totalTokens;
        private Double avgResponseMs;
    }

    @Getter
    @Builder
    public static class Day {
        private LocalDate date;
        private String provider;
        private long queries;
        private long promptTokens;
        private long completionTokens;
    }
}
