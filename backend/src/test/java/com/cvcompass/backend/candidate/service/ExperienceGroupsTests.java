package com.cvcompass.backend.candidate.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.cvcompass.backend.candidate.dto.Experience;
import com.cvcompass.backend.candidate.dto.ExperienceReadRow;
import com.cvcompass.backend.candidate.dto.ExperienceSummary.SkipReason;
import com.cvcompass.backend.candidate.repository.CandidateProfileRepository;
import com.cvcompass.backend.ingestion.candidateapi.CandidateDocuments;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.ObjectMapper;

class ExperienceGroupsTests {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final List<CandidateDocuments.Document> DOCUMENTS =
            List.of(
                    new CandidateDocuments.Document(1, "synthetic-old.pdf", "2026-01-01T00:00:00Z"),
                    new CandidateDocuments.Document(2, "synthetic-new.pdf", "2026-01-02T00:00:00Z"),
                    new CandidateDocuments.Document(
                            3, "synthetic-tie.pdf", "2026-01-02T00:00:00Z"));

    @Test
    void overlappingDocumentsGroupWithNewestRepresentativeAndRetainEverySource() {
        var first = row(1, 1L, "2020-01-01", "2022-12-31");
        var second = row(2, 2L, "2020-01-01", "2022-12-31");
        var groups = ExperienceGroups.group(List.of(second, first), DOCUMENTS);
        assertThat(groups).hasSize(1);
        assertThat(groups.getFirst().representativeId()).isEqualTo(id(2));
        assertThat(groups.getFirst().sources())
                .extracting(source -> source.experienceId())
                .containsExactly(id(1), id(2));
        assertThat(groups.getFirst().sources())
                .extracting(source -> source.documentId())
                .containsExactly(1L, 2L);
        assertThat(groups).isEqualTo(ExperienceGroups.group(List.of(first, second), DOCUMENTS));
    }

    @Test
    void nonOverlappingSameDocumentAndMissingStartsRemainSeparate() {
        var first = row(1, 1L, "2020-01-01", "2020-12-31");
        assertThat(
                        ExperienceGroups.group(
                                List.of(first, row(2, 2L, "2021-01-01", "2021-12-31")), DOCUMENTS))
                .hasSize(2);
        assertThat(
                        ExperienceGroups.group(
                                List.of(first, row(2, 1L, "2020-01-01", "2020-12-31")), DOCUMENTS))
                .hasSize(2);
        assertThat(
                        ExperienceGroups.group(
                                List.of(first, row(2, 2L, null, "2020-12-31")), DOCUMENTS))
                .hasSize(2);
    }

    @ParameterizedTest
    @CsvSource({"CONFIRMED,MAPPING", "EDITED,MAPPING", "UNVERIFIED,USER"})
    void hrWinsOverNewerDocument(String state, String origin) {
        var first = state(row(1, 1L, "2020-01-01", "2022-12-31"), state, origin);
        assertThat(
                        ExperienceGroups.group(
                                        List.of(first, row(2, 2L, "2020-01-01", "2022-12-31")),
                                        DOCUMENTS)
                                .getFirst()
                                .representativeId())
                .isEqualTo(id(1));
    }

    @Test
    void manualHrRowsGroupWithDocumentRowsAndIdBreaksRemainingTies() {
        var manual = state(row(1, null, "2020-01-01", "2022-12-31"), "EDITED", "USER");
        var newer = row(2, 2L, "2020-01-01", "2022-12-31");
        assertThat(
                        ExperienceGroups.group(List.of(newer, manual), DOCUMENTS)
                                .getFirst()
                                .representativeId())
                .isEqualTo(id(1));
        var other = state(row(3, null, "2020-01-01", "2022-12-31"), "CONFIRMED", "USER");
        assertThat(
                        ExperienceGroups.group(List.of(other, manual), DOCUMENTS)
                                .getFirst()
                                .representativeId())
                .isEqualTo(id(1));
        assertThat(
                        ExperienceGroups.group(
                                        List.of(newer, row(3, 3L, "2020-01-01", "2022-12-31")),
                                        DOCUMENTS)
                                .getFirst()
                                .representativeId())
                .isEqualTo(id(3));
    }

    @Test
    void catalogIdsOrNonemptyFoldedRawNamesIdentifyThePosition() {
        var first =
                names(row(1, 1L, "2020-01-01", "2022-12-31"), "Công ty Đỏ", "Kỹ SƯ", null, null);
        var second =
                names(row(2, 2L, "2020-01-01", "2022-12-31"), " CONG  TY DO ", "ky su", null, null);
        assertThat(ExperienceGroups.group(List.of(first, second), DOCUMENTS)).hasSize(1);
        first = names(first, "Synthetic A", "Synthetic X", 10L, 20L);
        second = names(second, "Synthetic B", "Synthetic Y", 10L, 20L);
        assertThat(ExperienceGroups.group(List.of(first, second), DOCUMENTS)).hasSize(1);
        assertThat(
                        ExperienceGroups.group(
                                List.of(
                                        first,
                                        names(second, "Synthetic B", "Synthetic Y", 11L, 20L)),
                                DOCUMENTS))
                .hasSize(2);
        assertThat(
                        ExperienceGroups.group(
                                List.of(
                                        names(first, "", "", null, null),
                                        names(second, " ", " ", null, null)),
                                DOCUMENTS))
                .hasSize(2);
        // Different catalog IDs never merge, even with equal raw text.
        assertThat(
                        ExperienceGroups.group(
                                List.of(
                                        first,
                                        names(second, "Synthetic A", "Synthetic X", 11L, 21L)),
                                DOCUMENTS))
                .hasSize(2);
    }

    @Test
    void rawNameFallbackNeedsAnUnresolvedSideAndManualRowsStaySeparate() {
        var resolved =
                names(
                        row(1, 1L, "2020-01-01", "2022-12-31"),
                        "Synthetic A",
                        "Synthetic X",
                        10L,
                        20L);
        var unresolved =
                names(
                        row(2, 2L, "2020-01-01", "2022-12-31"),
                        "Synthetic A",
                        "Synthetic X",
                        null,
                        null);
        assertThat(ExperienceGroups.group(List.of(resolved, unresolved), DOCUMENTS)).hasSize(1);
        var manualA = row(3, null, "2020-01-01", "2022-12-31");
        var manualB = row(4, null, "2020-01-01", "2022-12-31");
        assertThat(ExperienceGroups.group(List.of(manualA, manualB), DOCUMENTS)).hasSize(2);
        assertThat(
                        ExperienceGroups.group(
                                List.of(manualA, row(5, 1L, "2020-01-01", "2022-12-31")),
                                DOCUMENTS))
                .hasSize(1);
    }

    @Test
    void groupingIsTransitiveAndStableAcrossInputPermutations() {
        var first = row(1, 1L, "2020-01-01", "2020-06-30");
        var bridge = row(2, 2L, "2020-06-01", "2021-01-31");
        var last = row(3, 3L, "2021-01-01", "2021-12-31");
        var groups = ExperienceGroups.group(List.of(first, bridge, last), DOCUMENTS);
        assertThat(groups).hasSize(1);
        assertThat(groups.getFirst().sources()).hasSize(3);
        assertThat(groups)
                .isEqualTo(ExperienceGroups.group(List.of(last, first, bridge), DOCUMENTS));
    }

    @Test
    void yearMonthDayPrecisionMissingEndsAndOngoingUseInclusiveOverlap() {
        var year = precision(row(1, 1L, "2020-07-12", null), "YEAR", null, false);
        var december = row(2, 2L, "2020-12-31", "2021-01-01");
        assertThat(ExperienceGroups.group(List.of(year, december), DOCUMENTS)).hasSize(1);
        var yearEnd = precision(row(1, 1L, "2019-01-01", "2020-01-01"), "DAY", "YEAR", false);
        assertThat(ExperienceGroups.group(List.of(yearEnd, december), DOCUMENTS)).hasSize(1);
        var monthEnd = precision(row(1, 1L, "2020-01-01", "2020-02-01"), "DAY", "MONTH", false);
        assertThat(
                        ExperienceGroups.group(
                                List.of(monthEnd, row(2, 2L, "2020-02-29", null)), DOCUMENTS))
                .hasSize(1);
        var month = precision(row(1, 1L, "2020-02-15", null), "MONTH", null, false);
        assertThat(
                        ExperienceGroups.group(
                                List.of(month, row(2, 2L, "2020-02-29", null)), DOCUMENTS))
                .hasSize(1);
        assertThat(
                        ExperienceGroups.group(
                                List.of(month, row(2, 2L, "2020-03-01", null)), DOCUMENTS))
                .hasSize(2);
        var ongoing = precision(row(1, 1L, "2020-01-01", null), "DAY", null, true);
        assertThat(
                        ExperienceGroups.group(
                                List.of(ongoing, row(2, 2L, "2090-01-01", null)), DOCUMENTS))
                .hasSize(1);
        assertThat(
                        ExperienceGroups.group(
                                List.of(
                                        row(1, 1L, "2020-01-01", "2020-02-01"),
                                        row(2, 2L, "2020-02-01", "2020-03-01")),
                                DOCUMENTS))
                .hasSize(1);
    }

    @Test
    void sameDocumentRowsStaySeparateEvenWhenAnotherDocumentBridgesThem() {
        var first = row(1, 1L, "2020-01-01", "2020-12-31");
        var bridge = row(2, 2L, "2020-01-01", "2020-12-31");
        var last = row(3, 1L, "2020-01-01", "2020-12-31");
        var groups = ExperienceGroups.group(List.of(first, bridge, last), DOCUMENTS);
        assertThat(groups).hasSize(2);
        assertThat(groups.getFirst().sources())
                .extracting(source -> source.experienceId())
                .containsExactly(id(1), id(2));
        assertThat(groups.getLast().sources())
                .extracting(source -> source.experienceId())
                .containsExactly(id(3));
        assertThat(groups)
                .isEqualTo(ExperienceGroups.group(List.of(last, first, bridge), DOCUMENTS));
    }

    @Test
    void importInstantWinsBeforeDocumentIdAndEmptyInputStaysEmpty() {
        var first = row(1, 1L, "2020-01-01", "2020-12-31");
        var second = row(2, 2L, "2020-01-01", "2020-12-31");
        var documents =
                List.of(
                        new CandidateDocuments.Document(
                                1, "synthetic-later.pdf", "2026-01-01T00:00:00.002Z"),
                        new CandidateDocuments.Document(
                                2, "synthetic-earlier.pdf", "2026-01-01T00:00:00.001Z"));
        assertThat(
                        ExperienceGroups.group(List.of(first, second), documents)
                                .getFirst()
                                .representativeId())
                .isEqualTo(id(1));
        assertThat(ExperienceGroups.group(List.of(), List.of())).isEmpty();
    }

    @Test
    void totalsRespectOnlyTheRepresentativeIncludingHrExclusion() {
        var first = state(row(1, 1L, "2020-01-01", "2020-12-31"), "CONFIRMED", "MAPPING");
        var second = row(2, 2L, "2020-01-01", "2020-12-31");
        var totals =
                new CandidateExperienceTotals(
                        mock(CandidateProfileRepository.class), mock(CandidateDocuments.class));
        var summary = totals.summarize(List.of(first, second), DOCUMENTS);
        assertThat(summary.totalMonths()).isEqualTo(12);
        assertThat(summary.countedIds()).containsExactly(id(1));
        assertThat(summary.skipped()).isEmpty();
        ((tools.jackson.databind.node.ObjectNode) first.experience().data())
                .put("countInTotal", false);
        summary = totals.summarize(List.of(first, second), DOCUMENTS);
        assertThat(summary.totalMonths()).isZero();
        assertThat(summary.countedIds()).isEmpty();
        assertThat(summary.skipped()).hasSize(1);
        assertThat(summary.skipped().getFirst().id()).isEqualTo(id(1));
        assertThat(summary.skipped().getFirst().reason()).isEqualTo(SkipReason.EXCLUDED_BY_USER);
    }

    private static ExperienceReadRow row(int id, Long doc, String start, String end) {
        var data = JSON.createObjectNode();
        data.putObject("company").put("raw", "Synthetic company");
        data.putObject("title").put("raw", "Synthetic title");
        return new ExperienceReadRow(
                new Experience(id(id), "UNVERIFIED", "MAPPING", doc, null, data),
                start == null ? null : LocalDate.parse(start),
                "DAY",
                end == null ? null : LocalDate.parse(end),
                "DAY",
                false,
                null,
                null);
    }

    private static ExperienceReadRow state(ExperienceReadRow row, String state, String origin) {
        var e = row.experience();
        return new ExperienceReadRow(
                new Experience(e.id(), state, origin, e.documentId(), e.resultId(), e.data()),
                row.startDate(),
                row.startPrecision(),
                row.endDate(),
                row.endPrecision(),
                row.ongoingAsStated(),
                row.companyId(),
                row.titleId());
    }

    private static ExperienceReadRow names(
            ExperienceReadRow row, String company, String title, Long companyId, Long titleId) {
        var data = ((tools.jackson.databind.node.ObjectNode) row.experience().data()).deepCopy();
        data.putObject("company").put("raw", company);
        data.putObject("title").put("raw", title);
        var e = row.experience();
        return new ExperienceReadRow(
                new Experience(e.id(), e.state(), e.origin(), e.documentId(), e.resultId(), data),
                row.startDate(),
                row.startPrecision(),
                row.endDate(),
                row.endPrecision(),
                row.ongoingAsStated(),
                companyId,
                titleId);
    }

    private static ExperienceReadRow precision(
            ExperienceReadRow row, String start, String end, boolean ongoing) {
        return new ExperienceReadRow(
                row.experience(),
                row.startDate(),
                start,
                row.endDate(),
                end,
                ongoing,
                row.companyId(),
                row.titleId());
    }

    private static UUID id(int value) {
        return new UUID(0, value);
    }
}
