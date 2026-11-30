package com.cvcompass.backend.candidate.mapping;

import com.cvcompass.backend.candidate.mapper.CandidateValueMapper;
import com.cvcompass.backend.text.Fold;
import java.time.LocalDate;
import tools.jackson.databind.JsonNode;

public record ExperienceKey(
        String company,
        String title,
        LocalDate start,
        String startPrecision,
        LocalDate end,
        String endPrecision,
        boolean ongoingAsStated) {
    public static ExperienceKey of(JsonNode data) {
        var fields = new CandidateValueMapper().experience(data);
        return of(
                data,
                fields.startDate(),
                fields.startPrecision(),
                fields.endDate(),
                fields.endPrecision(),
                fields.ongoingAsStated());
    }

    public static ExperienceKey of(
            JsonNode data,
            LocalDate start,
            String startPrecision,
            LocalDate end,
            String endPrecision,
            boolean ongoingAsStated) {
        return new ExperienceKey(
                Fold.fold(raw(data.path("company"))),
                Fold.fold(raw(data.path("title"))),
                start,
                startPrecision,
                end,
                endPrecision,
                ongoingAsStated);
    }

    private static String raw(JsonNode value) {
        return value.path("raw").isString() ? value.path("raw").asString() : null;
    }
}
