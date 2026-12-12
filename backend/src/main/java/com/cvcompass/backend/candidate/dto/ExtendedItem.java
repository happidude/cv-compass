package com.cvcompass.backend.candidate.dto;

import com.fasterxml.jackson.annotation.JsonAnyGetter;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;

/** Merged read view of an extended item; section values are flattened into the JSON object. */
public record ExtendedItem(
        long id,
        String state,
        String origin,
        Long documentId,
        Long resultId,
        JsonNode evidence,
        @JsonAnyGetter Map<String, Object> values,
        List<Source> sources,
        // Not "source": link items already flatten a "source" value into the same object.
        String documentSource) {
    public ExtendedItem(
            long id,
            String state,
            String origin,
            Long documentId,
            Long resultId,
            JsonNode evidence,
            Map<String, Object> values,
            List<Source> sources) {
        this(id, state, origin, documentId, resultId, evidence, values, sources, null);
    }

    /** Imported without a human decision: every linked document is IMPORT, still UNVERIFIED. */
    @com.fasterxml.jackson.annotation.JsonProperty("autoApproved")
    public boolean autoApproved() {
        if (!"UNVERIFIED".equals(state) || "USER".equals(origin)) return false;
        var linked = sources.stream().filter(s -> s.documentId() != null).toList();
        return linked.isEmpty()
                ? "IMPORT".equals(documentSource)
                : linked.stream().allMatch(s -> "IMPORT".equals(s.documentSource()));
    }

    public ExtendedItem withDocumentSources(Map<Long, String> byDocument) {
        return new ExtendedItem(
                id,
                state,
                origin,
                documentId,
                resultId,
                evidence,
                values,
                sources.stream().map(s -> s.withDocumentSource(byDocument)).toList(),
                documentId == null ? null : byDocument.get(documentId));
    }

    public record Source(
            long id, Long documentId, String state, String origin, String documentSource) {
        public Source(long id, Long documentId, String state, String origin) {
            this(id, documentId, state, origin, null);
        }

        Source withDocumentSource(Map<Long, String> byDocument) {
            return new Source(
                    id,
                    documentId,
                    state,
                    origin,
                    documentId == null ? null : byDocument.get(documentId));
        }
    }
}
