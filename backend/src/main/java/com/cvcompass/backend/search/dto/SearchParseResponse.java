package com.cvcompass.backend.search.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

public record SearchParseResponse(List<Chip> chips, boolean truncated) {
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Chip(
            String type,
            String kind,
            Long id,
            String code,
            String label,
            String text,
            List<Option> options,
            List<Option> candidates) {
        public static Chip exact(Option option) {
            return new Chip(
                    option.kind(),
                    option.kind(),
                    option.id(),
                    option.code(),
                    option.label(),
                    null,
                    null,
                    null);
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Option(String kind, Long id, String code, String label) {}
}
