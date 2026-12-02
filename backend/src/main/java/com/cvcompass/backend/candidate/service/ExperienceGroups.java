package com.cvcompass.backend.candidate.service;

import com.cvcompass.backend.candidate.dto.ExperienceGroup;
import com.cvcompass.backend.candidate.dto.ExperienceReadRow;
import com.cvcompass.backend.ingestion.candidateapi.CandidateDocuments;
import com.cvcompass.backend.text.Fold;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Pure read projection for active experiences belonging to one candidate. */
public final class ExperienceGroups {
    private ExperienceGroups() {}

    public static List<ExperienceGroup> group(
            List<ExperienceReadRow> rows, List<CandidateDocuments.Document> documents) {
        var ordered =
                rows.stream()
                        .sorted(Comparator.comparing(row -> row.experience().id().toString()))
                        .toList();
        var imported =
                documents.stream()
                        .collect(
                                Collectors.toMap(
                                        CandidateDocuments.Document::id,
                                        doc -> Instant.parse(doc.importedAt())));
        var priority =
                Comparator.<ExperienceReadRow, Boolean>comparing(ExperienceGroups::hr)
                        .reversed()
                        .thenComparing(
                                row -> imported.get(row.experience().documentId()),
                                Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(
                                row -> row.experience().documentId(),
                                Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(row -> row.experience().id().toString());
        var parents = new int[ordered.size()];
        var documentIds = new ArrayList<Set<Long>>();
        for (int index = 0; index < ordered.size(); index++) {
            parents[index] = index;
            var ids = new HashSet<Long>();
            var documentId = ordered.get(index).experience().documentId();
            if (documentId != null) ids.add(documentId);
            documentIds.add(ids);
        }
        // Stable edge order also makes conflicting same-document bridges deterministic.
        for (int left = 0; left < ordered.size(); left++) {
            for (int right = left + 1; right < ordered.size(); right++) {
                var a = ordered.get(left);
                var b = ordered.get(right);
                if (!matches(a, b)) continue;
                int first = root(parents, left);
                int second = root(parents, right);
                if (first == second
                        || !Collections.disjoint(documentIds.get(first), documentIds.get(second)))
                    continue;
                parents[second] = first;
                documentIds.get(first).addAll(documentIds.get(second));
            }
        }
        var components = new LinkedHashMap<Integer, List<ExperienceReadRow>>();
        for (int index = 0; index < ordered.size(); index++) {
            components
                    .computeIfAbsent(root(parents, index), key -> new ArrayList<>())
                    .add(ordered.get(index));
        }
        return components.values().stream()
                .map(
                        component -> {
                            var representative = component.stream().min(priority).orElseThrow();
                            var sources =
                                    component.stream()
                                            .map(
                                                    row ->
                                                            new ExperienceGroup.Source(
                                                                    row.experience().id(),
                                                                    row.experience().documentId(),
                                                                    row.experience().state(),
                                                                    row.experience().origin()))
                                            .toList();
                            return new ExperienceGroup(representative.experience().id(), sources);
                        })
                .toList();
    }

    static List<ExperienceReadRow> representatives(
            List<ExperienceReadRow> rows, List<ExperienceGroup> groups) {
        Map<UUID, ExperienceReadRow> byId = new LinkedHashMap<>();
        for (var row : rows) byId.put(row.experience().id(), row);
        return groups.stream().map(group -> byId.get(group.representativeId())).toList();
    }

    private static int root(int[] parents, int index) {
        while (parents[index] != index) {
            parents[index] = parents[parents[index]];
            index = parents[index];
        }
        return index;
    }

    private static boolean hr(ExperienceReadRow row) {
        var experience = row.experience();
        return "CONFIRMED".equals(experience.state())
                || "EDITED".equals(experience.state())
                || "USER".equals(experience.origin());
    }

    private static boolean matches(ExperienceReadRow a, ExperienceReadRow b) {
        if (a.startDate() == null || b.startDate() == null) return false;
        var doc = a.experience().documentId();
        var otherDoc = b.experience().documentId();
        // Two manual (null-document) rows are distinct HR entries; only same-document rows or
        // two manual rows are never merged directly.
        if (doc == null ? otherDoc == null : doc.equals(otherDoc)) return false;
        var startA = ExperienceTotals.earliest(a.startDate(), a.startPrecision());
        var startB = ExperienceTotals.earliest(b.startDate(), b.startPrecision());
        var endA = end(a);
        var endB = end(b);
        return same(a.companyId(), b.companyId(), raw(a, "company"), raw(b, "company"))
                && same(a.titleId(), b.titleId(), raw(a, "title"), raw(b, "title"))
                && !startA.isAfter(endA)
                && !startB.isAfter(endB)
                && !startA.isAfter(endB)
                && !startB.isAfter(endA);
    }

    private static String raw(ExperienceReadRow row, String field) {
        return Fold.fold(row.experience().data().path(field).path("raw").asString(""));
    }

    private static boolean same(Long a, Long b, String first, String second) {
        // Two resolved catalog ids are authoritative; names are only a fallback for unresolved
        // rows.
        if (a != null && b != null) return a.equals(b);
        return !first.isEmpty() && first.equals(second);
    }

    private static LocalDate end(ExperienceReadRow row) {
        if (row.ongoingAsStated()) return LocalDate.MAX;
        return row.endDate() == null
                ? ExperienceTotals.latest(row.startDate(), row.startPrecision())
                : ExperienceTotals.latest(row.endDate(), row.endPrecision());
    }
}
