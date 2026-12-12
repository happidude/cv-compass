package com.cvcompass.backend.candidate.dto;

import java.util.List;
import tools.jackson.databind.JsonNode;

/** before/after stay for compatibility; actionLabel and changes are derived when read. */
public record History(
        long id,
        long version,
        String actor,
        String action,
        JsonNode before,
        JsonNode after,
        String at,
        String actionLabel,
        List<FieldChange> changes) {
    public History(
            long id,
            long version,
            String actor,
            String action,
            JsonNode before,
            JsonNode after,
            String at) {
        this(id, version, actor, action, before, after, at, action, List.of());
    }

    public History withDetail(String label, List<FieldChange> changes) {
        return new History(id, version, actor, action, before, after, at, label, changes);
    }

    /** One display-ready field difference; before/after are short strings, null when absent. */
    public record FieldChange(
            String section, String field, String label, String before, String after) {}
}
