package com.cvcompass.backend.candidate.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import tools.jackson.databind.JsonNode;

public record ExtendedEdit(
        @NotNull @PositiveOrZero Long version,
        Long itemId,
        JsonNode data,
        @NotNull @Pattern(regexp = "SAVE|CONFIRM|DELETE") String operation) {}
