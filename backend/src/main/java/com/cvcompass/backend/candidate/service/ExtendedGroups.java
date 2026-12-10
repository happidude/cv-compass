package com.cvcompass.backend.candidate.service;

import com.cvcompass.backend.candidate.dto.ExperienceGroup;
import com.cvcompass.backend.candidate.dto.ExtendedItem;
import com.cvcompass.backend.candidate.dto.ExtendedRow;
import com.cvcompass.backend.ingestion.candidateapi.CandidateDocuments;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** Pure read-time merge of extended rows sharing a normalized key (p-v3 U3). */
public final class ExtendedGroups {
    private ExtendedGroups() {}

    /** Products merge by name within the same experience group, so keys include the group. */
    public static List<ExtendedItem> products(
            List<ExtendedRow> rows,
            List<ExperienceGroup> experienceGroups,
            List<CandidateDocuments.Document> documents) {
        var groupOf = new HashMap<UUID, UUID>();
        for (var group : experienceGroups) {
            for (var source : group.sources())
                groupOf.put(source.experienceId(), group.representativeId());
        }
        return merge(
                rows.stream()
                        .map(
                                row ->
                                        row.withKey(
                                                groupOf.getOrDefault(
                                                                row.experienceId(),
                                                                row.experienceId())
                                                        + "|"
                                                        + row.key()))
                        .toList(),
                documents);
    }

    public static List<ExtendedItem> merge(
            List<ExtendedRow> rows, List<CandidateDocuments.Document> documents) {
        var imported =
                documents.stream()
                        .collect(
                                Collectors.toMap(
                                        CandidateDocuments.Document::id,
                                        doc -> Instant.parse(doc.importedAt())));
        var priority =
                Comparator.<ExtendedRow, Boolean>comparing(ExtendedGroups::hr)
                        .reversed()
                        .thenComparing(
                                row -> imported.get(row.documentId()),
                                Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(
                                ExtendedRow::documentId,
                                Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparingLong(ExtendedRow::id);
        var groups = new LinkedHashMap<String, List<ExtendedRow>>();
        rows.stream()
                .sorted(Comparator.comparingLong(ExtendedRow::id))
                .forEach(
                        row ->
                                groups.computeIfAbsent(row.key(), k -> new java.util.ArrayList<>())
                                        .add(row));
        return groups.values().stream()
                .map(
                        group -> {
                            var rep = group.stream().min(priority).orElseThrow();
                            return new ExtendedItem(
                                    rep.id(),
                                    rep.state(),
                                    rep.origin(),
                                    rep.documentId(),
                                    rep.resultId(),
                                    rep.evidence(),
                                    withExperience(rep),
                                    group.stream()
                                            .map(
                                                    row ->
                                                            new ExtendedItem.Source(
                                                                    row.id(),
                                                                    row.documentId(),
                                                                    row.state(),
                                                                    row.origin()))
                                            .toList());
                        })
                .toList();
    }

    private static Map<String, Object> withExperience(ExtendedRow row) {
        if (row.experienceId() == null) return row.values();
        var values = new LinkedHashMap<String, Object>();
        values.put("experienceId", row.experienceId().toString());
        values.putAll(row.values());
        return values;
    }

    private static boolean hr(ExtendedRow row) {
        return "CONFIRMED".equals(row.state())
                || "EDITED".equals(row.state())
                || "USER".equals(row.origin());
    }
}
