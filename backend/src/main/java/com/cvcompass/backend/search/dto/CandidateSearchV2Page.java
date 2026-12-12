package com.cvcompass.backend.search.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record CandidateSearchV2Page(List<Result> content, String nextCursor, boolean hasNext) {
    public record Result(
            long id,
            String fullName,
            String group,
            BigDecimal score,
            BestExperience bestExperience,
            List<Match> matches,
            List<String> unknown,
            Province province,
            boolean aiSuggested,
            boolean viaReference,
            List<String> matchedKinds,
            List<String> missingKinds) {
        public Result(
                long id,
                String fullName,
                String group,
                BigDecimal score,
                BestExperience bestExperience,
                List<Match> matches,
                List<String> unknown,
                Province province,
                boolean aiSuggested,
                boolean viaReference) {
            this(
                    id,
                    fullName,
                    group,
                    score,
                    bestExperience,
                    matches,
                    unknown,
                    province,
                    aiSuggested,
                    viaReference,
                    List.of(),
                    List.of());
        }
    }

    public record BestExperience(
            UUID id,
            Long companyId,
            String companyRaw,
            String companyName,
            String parentCompanyName,
            Long titleId,
            String titleRaw,
            String titleName,
            LocalDate startDate,
            LocalDate endDate) {}

    public record Match(
            String criterion, String kind, BigDecimal score, Object value, Evidence evidence) {}

    public record Evidence(UUID experienceId, Long productId, String field, Long documentId) {}

    public record Province(String code, String name, String source) {}
}
