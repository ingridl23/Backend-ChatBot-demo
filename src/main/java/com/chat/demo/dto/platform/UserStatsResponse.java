package com.chat.demo.dto.platform;

import java.time.LocalDateTime;

import lombok.Builder;
import lombok.Getter;

/** Uso de un usuario en el período (incluye a los que no usaron el chat, con 0). */
@Getter
@Builder
public class UserStatsResponse {

    private Long userId;
    private String userName;
    private String lastName;
    private String email;
    private Boolean enabled;
    private Long organizationId;
    private String organizationName;
    private Long areaId;
    private String areaName;

    private long conversations;
    private long userMessages;
    private long queries;
    private long unanswered;
    private long promptTokens;
    private long completionTokens;
    private Double avgResponseMs;
    private LocalDateTime lastActivityAt;
}
