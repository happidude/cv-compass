package com.cvcompass.backend.ingestion.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Optional;

/** Read-only, fixed extraction identity. No latest-result lookup or ingestion writes. */
public interface OcrExtractionReader {
    int MAX_QUERY_PAGE_SIZE = 10000;

    Optional<Extraction> find(long extractionId);

    List<Long> scanAfter(long afterId, long upperId, int limit);

    long upperId();

    record Extraction(
            long id,
            long documentId,
            String schemaVersion,
            String status,
            boolean legacy,
            List<Page> pages,
            String profileRevision,
            List<String> warnings) {
        public Extraction {
            pages = List.copyOf(pages);
            warnings = List.copyOf(warnings);
        }

        public Extraction(
                long id,
                long documentId,
                String schemaVersion,
                String status,
                boolean legacy,
                List<Page> pages) {
            this(id, documentId, schemaVersion, status, legacy, pages, null, List.of());
        }
    }

    /** Hyperlink annotation as stored by OCR 2.1; text is null when the annotation box is empty. */
    record Link(String uri, String text) {}

    // NON_EMPTY keeps the fingerprint of pages without links byte-identical to before OCR 2.1.
    record Page(
            int number,
            String status,
            String rawText,
            List<String> warnings,
            @JsonInclude(JsonInclude.Include.NON_EMPTY) List<Link> links) {
        public Page {
            warnings = List.copyOf(warnings);
            links = List.copyOf(links);
        }

        public Page(int number, String status, String rawText, List<String> warnings) {
            this(number, status, rawText, warnings, List.of());
        }

        public Page(int number, String status, String rawText) {
            this(number, status, rawText, List.of(), List.of());
        }
    }
}
