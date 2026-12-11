package com.cvcompass.backend.candidate.dto;

import com.fasterxml.jackson.annotation.JsonAnyGetter;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;

/** Merged read view of an extended item; section values are flattened into the JSON object. */
public record ExtendedItem(
        long id,
        String state,
        String origin,
        Long documentId,
        Long resultId,
        JsonNode evidence,
        @JsonAnyGetter Map<String, Object> values,
        List<Source> sources) {
    public record Source(long id, Long documentId, String state, String origin) {}
}
