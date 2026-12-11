package com.cvcompass.backend.candidate.dto;

import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/** One stored row of an extended section; {@code key} is the read-merge key. */
public record ExtendedRow(
        long id,
        String state,
        String origin,
        Long documentId,
        Long resultId,
        JsonNode evidence,
        Map<String, Object> values,
        String key,
        UUID experienceId) {
    public ExtendedRow withKey(String newKey) {
        return new ExtendedRow(
                id, state, origin, documentId, resultId, evidence, values, newKey, experienceId);
    }
}
