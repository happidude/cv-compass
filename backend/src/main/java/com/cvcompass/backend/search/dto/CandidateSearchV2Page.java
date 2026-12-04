package com.cvcompass.backend.search.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record CandidateSearchV2Page(List<Result> content, boolean hasNext) {
    public record Result(
            long id,
            String fullName,
            String group,
            BigDecimal score,
            UUID groupId,
            String matchedTitle,
            String companyMatch,
            BestExperience bestExperience) {}

    public record BestExperience(
            UUID id, Long companyId, String companyRaw, Long titleId, String titleRaw) {}
}
