package com.chat.demo.dto;

import jakarta.validation.constraints.NotNull;

/** Habilitar (true) o deshabilitar (false) a un integrante: PATCH /api/users/{id}/enabled. */
public record UserEnabledRequest(@NotNull Boolean enabled) {
}
