package com.cvcompass.backend.candidate.dto;

import java.time.LocalDate;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/** Stored experience with the raw comparison inputs; the key is derived by the caller. */
public record ExperienceRow(
        UUID id,
        Long documentId,
        JsonNode data,
        LocalDate startDate,
        String startPrecision,
        LocalDate endDate,
        String endPrecision,
        boolean ongoingAsStated,
        boolean deleted,
        boolean protectedRow,
        boolean hrDeleted) {}
