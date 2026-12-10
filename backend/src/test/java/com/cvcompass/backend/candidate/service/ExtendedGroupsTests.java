package com.cvcompass.backend.candidate.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.cvcompass.backend.candidate.dto.ExperienceGroup;
import com.cvcompass.backend.candidate.dto.ExtendedItem;
import com.cvcompass.backend.candidate.dto.ExtendedRow;
import com.cvcompass.backend.ingestion.candidateapi.CandidateDocuments;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class ExtendedGroupsTests {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final List<CandidateDocuments.Document> DOCUMENTS =
            List.of(
                    new CandidateDocuments.Document(1, "synthetic-old.pdf", "2026-01-01T00:00:00Z"),
                    new CandidateDocuments.Document(2, "synthetic-new.pdf", "2026-01-02T00:00:00Z"),
                    new CandidateDocuments.Document(
                            3, "synthetic-tie.pdf", "2026-01-02T00:00:00Z"));

    @Test
    void newestDocumentRepresentsAndEverySourceIsKept() {
        var rows =
                List.of(
                        row(1, 1L, "UNVERIFIED", "MAPPING", "k"),
                        row(2, 2L, "UNVERIFIED", "MAPPING", "k"));
        var merged = ExtendedGroups.merge(rows, DOCUMENTS);
        assertThat(merged).hasSize(1);
        assertThat(merged.getFirst().id()).isEqualTo(2);
        assertThat(merged.getFirst().sources())
                .extracting(ExtendedItem.Source::id)
                .containsExactly(1L, 2L);
        assertThat(ExtendedGroups.merge(List.of(rows.get(1), rows.get(0)), DOCUMENTS))
                .isEqualTo(merged);
    }

    @Test
    void hrRowBeatsNewerDocumentAndDocumentTieFallsBackToLargerDocumentId() {
        var hr = row(5, 1L, "EDITED", "MAPPING", "k");
        var newer = row(6, 2L, "UNVERIFIED", "MAPPING", "k");
        assertThat(ExtendedGroups.merge(List.of(newer, hr), DOCUMENTS).getFirst().id())
                .isEqualTo(5);
        var manual = row(7, null, "UNVERIFIED", "USER", "k");
        assertThat(ExtendedGroups.merge(List.of(newer, manual), DOCUMENTS).getFirst().id())
                .isEqualTo(7);
        var tie = row(8, 3L, "UNVERIFIED", "MAPPING", "k");
        assertThat(ExtendedGroups.merge(List.of(newer, tie), DOCUMENTS).getFirst().id())
                .isEqualTo(8);
    }

    @Test
    void differentKeysStayApartInStableOrder() {
        var merged =
                ExtendedGroups.merge(
                        List.of(
                                row(2, 1L, "UNVERIFIED", "MAPPING", "b"),
                                row(1, 1L, "UNVERIFIED", "MAPPING", "a")),
                        DOCUMENTS);
        assertThat(merged).extracting(ExtendedItem::id).containsExactly(1L, 2L);
    }

    @Test
    void productsMergeWithinTheSameExperienceGroupOnly() {
        var left = UUID.fromString("00000000-0000-0000-0000-000000000001");
        var right = UUID.fromString("00000000-0000-0000-0000-000000000002");
        var other = UUID.fromString("00000000-0000-0000-0000-000000000003");
        var groups =
                List.of(
                        new ExperienceGroup(
                                right,
                                List.of(
                                        new ExperienceGroup.Source(
                                                left, 1L, "UNVERIFIED", "MAPPING"),
                                        new ExperienceGroup.Source(
                                                right, 2L, "UNVERIFIED", "MAPPING"))),
                        new ExperienceGroup(
                                other,
                                List.of(
                                        new ExperienceGroup.Source(
                                                other, 1L, "UNVERIFIED", "MAPPING"))));
        var rows =
                List.of(
                        product(1, 1L, left, "alpha"),
                        product(2, 2L, right, "alpha"),
                        product(3, 1L, other, "alpha"));
        var merged = ExtendedGroups.products(rows, groups, DOCUMENTS);
        assertThat(merged).extracting(ExtendedItem::id).containsExactly(2L, 3L);
        assertThat(merged.getFirst().sources()).hasSize(2);
        assertThat(merged.getFirst().values()).containsEntry("experienceId", right.toString());
    }

    @Test
    void valuesAreFlattenedIntoTheJsonObject() throws Exception {
        var node =
                JSON.valueToTree(
                        ExtendedGroups.merge(
                                        List.of(row(1, 1L, "UNVERIFIED", "MAPPING", "k")),
                                        DOCUMENTS)
                                .getFirst());
        assertThat(node.path("nameRaw").asString()).isEqualTo("Synthetic");
        assertThat(node.path("sources").get(0).path("documentId").asLong()).isEqualTo(1);
        assertThat(node.has("values")).isFalse();
    }

    private static ExtendedRow row(
            long id, Long document, String state, String origin, String key) {
        return new ExtendedRow(
                id,
                state,
                origin,
                document,
                null,
                JSON.createObjectNode(),
                Map.of("nameRaw", "Synthetic"),
                key,
                null);
    }

    private static ExtendedRow product(long id, Long document, UUID experience, String key) {
        return new ExtendedRow(
                id,
                "UNVERIFIED",
                "MAPPING",
                document,
                null,
                JSON.createObjectNode(),
                Map.of("nameRaw", "Alpha"),
                key,
                experience);
    }
}
