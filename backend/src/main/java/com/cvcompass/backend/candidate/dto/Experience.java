package com.cvcompass.backend.candidate.dto;

import java.util.UUID;
import tools.jackson.databind.JsonNode;

/** documentSource: IMPORT or UPLOAD of the linked document, null when there is none. */
public record Experience(
        UUID id,
        String state,
        String origin,
        Long documentId,
        Long resultId,
        JsonNode data,
        String documentSource) {
    public Experience(
            UUID id, String state, String origin, Long documentId, Long resultId, JsonNode data) {
        this(id, state, origin, documentId, resultId, data, null);
    }

    /** Imported without a human decision: IMPORT document, still UNVERIFIED and not a user edit. */
    @com.fasterxml.jackson.annotation.JsonProperty("autoApproved")
    public boolean autoApproved() {
        return "IMPORT".equals(documentSource)
                && "UNVERIFIED".equals(state)
                && !"USER".equals(origin);
    }

    public Experience withDocumentSource(String source) {
        return new Experience(id, state, origin, documentId, resultId, data, source);
    }
}
