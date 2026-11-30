package com.cvcompass.backend.candidate.mapping;

import com.cvcompass.backend.candidate.dto.ExperienceRow;
import com.cvcompass.backend.candidate.mapper.CandidateValueMapper;
import com.cvcompass.backend.text.Fold;
import java.time.LocalDate;
import java.util.Objects;
import tools.jackson.databind.JsonNode;

/** Normalized comparison key of an experience (a class, as records belong to the dto layer). */
public final class ExperienceKey {
    private final String company;
    private final String title;
    private final LocalDate start;
    private final String startPrecision;
    private final LocalDate end;
    private final String endPrecision;
    private final boolean ongoingAsStated;

    private ExperienceKey(
            String company,
            String title,
            LocalDate start,
            String startPrecision,
            LocalDate end,
            String endPrecision,
            boolean ongoingAsStated) {
        this.company = company;
        this.title = title;
        this.start = start;
        this.startPrecision = startPrecision;
        this.end = end;
        this.endPrecision = endPrecision;
        this.ongoingAsStated = ongoingAsStated;
    }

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

    public static ExperienceKey of(ExperienceRow row) {
        return of(
                row.data(),
                row.startDate(),
                row.startPrecision(),
                row.endDate(),
                row.endPrecision(),
                row.ongoingAsStated());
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

    public String company() {
        return company;
    }

    public String title() {
        return title;
    }

    public LocalDate start() {
        return start;
    }

    public String startPrecision() {
        return startPrecision;
    }

    public LocalDate end() {
        return end;
    }

    public String endPrecision() {
        return endPrecision;
    }

    public boolean ongoingAsStated() {
        return ongoingAsStated;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ExperienceKey key
                && ongoingAsStated == key.ongoingAsStated
                && Objects.equals(company, key.company)
                && Objects.equals(title, key.title)
                && Objects.equals(start, key.start)
                && Objects.equals(startPrecision, key.startPrecision)
                && Objects.equals(end, key.end)
                && Objects.equals(endPrecision, key.endPrecision);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                company, title, start, startPrecision, end, endPrecision, ongoingAsStated);
    }

    @Override
    public String toString() {
        // Never print content: the fields hold CV text.
        return "ExperienceKey";
    }

    private static String raw(JsonNode value) {
        return value.path("raw").isString() ? value.path("raw").asString() : null;
    }
}
